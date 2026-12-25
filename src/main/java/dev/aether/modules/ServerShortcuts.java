package dev.aether.modules;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.aether.AetherClient;
import dev.aether.config.ConfigManager;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.ui.L;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerStatusPinger;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.network.EventLoopGroupHolder;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * One-click ways onto a server and a place inside it. A shortcut is recorded by doing the route once in the hub:
 * the item that opens the menu and the entries clicked. Using one connects, waits for that item, and clicks the
 * same way, finding each entry by its name. Kept outside the configs, so a shared config never brings clicks with it.
 */
public class ServerShortcuts extends Module {
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("aether").resolve("shortcuts.json");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	/** How long after a route's last click a refusal still counts, and other clicking modules keep out. */
	private static final long AFTER_ROUTE = 6_000;
	private static final long STATUS_EVERY = 30_000, STATUS_GIVE_UP = 6_000, MENU_WAIT = 5_000, ENTRY_WAIT = 3_000;

	public record Step(int slot, String name) {
	}

	public static final class Shortcut {
		/** triggerName is the menu item's own name, to tell the hub's compass from any other; empty in old shortcuts. */
		public String name, ip, trigger, triggerName = "", icon;
		public final List<Step> steps = new ArrayList<>();
		/** Take the server's resource pack when joining by this shortcut; answered for you, so a route never stops on the question. */
		public boolean serverPack = true;

		public void applyTo(ServerData data) {
			data.setResourcePackStatus(serverPack ? ServerData.ServerPackStatus.ENABLED : ServerData.ServerPackStatus.DISABLED);
		}

		public ItemStack iconStack() {
			return new ItemStack(item(icon));
		}
	}

	private enum Stage {IDLE, WAIT_ITEM, USE, WAIT_MENU, CLICK, DONE}

	private final BoolSetting panel = bool("panel", "Show in the main menu", true);
	private final NumberSetting clickDelay = number("click_delay", "Delay between clicks", 250, 50, 3000, 50, "ms");
	private final NumberSetting retryDelay = number("retry_delay", "Try again if the server is full after", 1, 0.2, 30, 0.1, "s");
	private final NumberSetting itemWait = number("item_wait", "Wait for the hub item", 60, 10, 300, 5, "s");
	private final BoolSetting comeBack = bool("come_back", "Go back if sent to the hub", false);

	public final List<Shortcut> shortcuts = new ArrayList<>();
	/** Menu Navigator's route, recorded the same way and kept in the same file. */
	public Shortcut navigatorRoute;

	private Shortcut running;
	private Stage stage = Stage.IDLE;
	private boolean started;
	private long since;
	private int step, originalSlot = -1;

	private boolean recording, recordingForNavigator;
	private long recordSince, lastMenu;
	private final List<Step> recorded = new ArrayList<>();
	private String recordTrigger, recordTriggerName, recordIcon;

	/** The route just finished: a refusal right after it means going again. */
	private Shortcut finished;
	private long finishedAt;
	private Object finishedLevel;
	private int refusals;
	private long backoff, retryAt;
	/** A retry: the hub is already settled, no need for the long wait before using the item. */
	private boolean quickStart;

	/**
	 * The last route that got somewhere on a server, kept across disconnects: Auto Reconnect follows it after joining
	 * again, and "go back" follows it when the server drops the player back into its hub.
	 */
	private Shortcut lastRoute;
	private Object arrivedLevel;
	private long hubSince, arrivedAt;
	/** For the journal: a finished route that hasn't been seen to lead anywhere yet, and whether the last one got in. */
	private Shortcut unconfirmed;
	private long movedAt;
	private boolean queued, gotIn;
	/** What the new world puts into the hotbar comes a moment after the world. */
	private static final long INVENTORY_WAIT = 2_000;
	/**
	 * Still in the hub's world this long after a route, with the hub's item in hand: the mode didn't let us in, and the
	 * hub said so in words not recognised as a refusal (a restart, an update). Going again beats standing there.
	 */
	private static final long STILL_IN_HUB = 20_000;

	public ServerShortcuts() {
		super("server_shortcuts", "Server Shortcuts", "One click onto a server and the right place in it", Category.CHAT, "chevrons-right");
		enabledByDefault = true;
		loadFile();
	}

	private static Item item(String id) {
		Identifier parsed = id == null ? null : Identifier.tryParse(id);
		return parsed == null ? Items.AIR : BuiltInRegistries.ITEM.getValue(parsed);
	}

	public boolean panelShown() {
		return isEnabled() && panel.get();
	}

	/** Menu Navigator stands aside while a shortcut clicks. */
	public boolean running() {
		return stage != Stage.IDLE || retryAt != 0 || finished != null && System.currentTimeMillis() - finishedAt < AFTER_ROUTE && mc.level == finishedLevel;
	}

	/** A server message: if the place is full, follow the route again until it lets you in. */
	public void onMessage(String text) {
		if (!isEnabled() || finished == null || mc.level != finishedLevel || System.currentTimeMillis() - finishedAt > AFTER_ROUTE) return;
		if (!MenuNavigator.isRefusal(text)) return;
		if (retryAt != 0) return;
		if (mc.screen instanceof AbstractContainerScreen<?> && !(mc.screen instanceof InventoryScreen)) mc.player.closeContainer();
		Shortcut again = finished;
		stop();
		finished = again;
		refusals++;
		backoff = MenuNavigator.nextBackoff(backoff, text);
		long delay = Math.round(retryDelay.get() * 1000) + backoff;
		retryAt = System.currentTimeMillis() + delay;
		mc.gui.setOverlayMessage(net.minecraft.network.chat.Component.literal(L.tr("aether.server_shortcuts.retrying", "%s: the server is full, try %d in %s s", again.name, refusals + 1, String.format(java.util.Locale.ROOT, "%.1f", delay / 1000.0))), false);
	}

	public boolean recording() {
		return recording;
	}

	// ------------------------------------------------------------------ recording

	public void startRecording() {
		startRecording(false);
	}

	/** forNavigator: the route becomes Menu Navigator's instead of a new shortcut. */
	public void startRecording(boolean forNavigator) {
		recordingForNavigator = forNavigator;
		recording = true;
		recorded.clear();
		recordTrigger = null;
		recordSince = System.currentTimeMillis();
		dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.SERVER, L.tr("aether.server_shortcuts.record", "Recording: open the menu with its item and click your way to the place"));
	}

	public void cancelRecording() {
		recording = false;
		dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.SERVER, L.tr("aether.server_shortcuts.cancelled", "Recording cancelled"));
	}

	/** A slot clicked in any screen; only a server's own menu counts. */
	public void onClick(int slotIndex) {
		if (!recording || !(mc.screen instanceof AbstractContainerScreen<?> screen) || screen instanceof InventoryScreen || screen instanceof CreativeModeInventoryScreen) return;
		var slots = screen.getMenu().slots;
		if (slotIndex < 0 || slotIndex >= slots.size()) return;
		Slot slot = slots.get(slotIndex);
		if (slot.container instanceof Inventory || !slot.hasItem()) return;
		if (recorded.isEmpty()) {
			ItemStack hand = mc.player.getMainHandItem();
			recordTrigger = hand.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(hand.getItem()).toString();
			recordTriggerName = hand.isEmpty() ? "" : hand.getHoverName().getString();
		}
		recordIcon = BuiltInRegistries.ITEM.getKey(slot.getItem().getItem()).toString();
		recorded.add(new Step(slotIndex, slot.getItem().getHoverName().getString()));
	}

	private void tickRecording(long now) {
		if (mc.screen instanceof AbstractContainerScreen<?>) lastMenu = now;
		if (recorded.isEmpty()) {
			if (now - recordSince > 120_000) cancelRecording();
			return;
		}
		// menus close and reopen between pages; a moment without one means the route is over
		if (now - lastMenu < 1500) return;
		recording = false;
		if (recordTrigger == null) {
			dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.SERVER, L.tr("aether.server_shortcuts.no_item", "Not saved: the menu has to be opened with an item from the hotbar"));
			return;
		}
		Shortcut s = new Shortcut();
		String name = recorded.get(recorded.size() - 1).name().trim();
		s.name = name.length() > 28 ? name.substring(0, 27) + "…" : name;
		var server = mc.getCurrentServer();
		s.ip = server == null ? "" : server.ip;
		s.trigger = recordTrigger;
		s.triggerName = recordTriggerName;
		s.icon = recordIcon;
		s.steps.addAll(recorded);
		gotIn = true;
		if (recordingForNavigator) {
			navigatorRoute = s;
			saveFile();
			dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.SERVER, L.tr("aether.menu_navigator.saved", "Menu Navigator route saved: %s", s.name));
			return;
		}
		shortcuts.add(s);
		saveFile();
		arrived(s);
		dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.SERVER, L.tr("aether.server_shortcuts.saved", "Shortcut saved: %s", s.name));
	}

	// ------------------------------------------------------------------ using one

	/** Follows the route after connecting; the caller starts the connection. */
	public void prepare(Shortcut s) {
		stop();
		finished = null;
		retryAt = 0;
		quickStart = false;
		unconfirmed = null;
		running = s;
		stage = Stage.WAIT_ITEM;
		started = false;
	}

	/** Follows the route on the server you're already on. */
	public void runHere(Shortcut s) {
		prepare(s);
		started = true;
		since = System.currentTimeMillis();
	}

	private void stop() {
		if (originalSlot >= 0 && mc.player != null) mc.player.getInventory().setSelectedSlot(originalSlot);
		originalSlot = -1;
		running = null;
		stage = Stage.IDLE;
		step = 0;
	}

	/** The route to follow again after reconnecting to this server, if one got somewhere here. */
	public Shortcut routeFor(String ip) {
		return lastRoute != null && ConfigManager.serverKey(lastRoute.ip).equals(ConfigManager.serverKey(ip)) ? lastRoute : null;
	}

	/**
	 * A full mode leaves the player in the hub, and a proxy can move them to another hub: a route has got in when the hub's
	 * item is gone from the hotbar. In the hub itself that is looked at once, since a player waiting in its queue can lose
	 * the item for other reasons; from then on only another world counts.
	 */
	private void confirmArrival(long now) {
		boolean moved = mc.level != finishedLevel;
		if (moved && movedAt == 0) movedAt = now;
		if (!moved && queued || now < (moved ? movedAt + INVENTORY_WAIT : finishedAt + AFTER_ROUTE)) return;
		if (triggerInHotbar(unconfirmed)) {
			if (moved) unconfirmed = null;
			else queued = true;
			return;
		}
		dev.aether.util.Journal.addOnline("mode", "route", unconfirmed.name);
		unconfirmed = null;
		gotIn = true;
	}

	/** The hub's item is in hand again after a route had got in, and the route is about to be walked once more. */
	void thrownBack() {
		if (!gotIn) return;
		gotIn = false;
		dev.aether.util.Journal.addOnline("hub");
	}

	private void arrived(Shortcut s) {
		lastRoute = s;
		arrivedLevel = mc.level;
		arrivedAt = System.currentTimeMillis();
		hubSince = 0;
	}

	/** Whether the item that opens this route's menu is in the hotbar. */
	public boolean triggerInHotbar(Shortcut s) {
		if (mc.player == null || item(s.trigger) == Items.AIR) return false;
		for (int i = 0; i < 9; i++) if (isTrigger(mc.player.getInventory().getItem(i), s)) return true;
		return false;
	}

	public void forgetNavigatorRoute() {
		navigatorRoute = null;
		saveFile();
	}

	private boolean isTrigger(ItemStack stack, Shortcut s) {
		if (!stack.is(item(s.trigger))) return false;
		return s.triggerName.isEmpty() || stack.getHoverName().getString().equals(s.triggerName);
	}

	/**
	 * Sent back to the hub without a disconnect (kicked from the mode, the mode restarting): the world changed since
	 * arriving and the hub's menu item sits in the hotbar for a few seconds. No limit: the point is to keep going back
	 * while nobody is at the computer.
	 */
	private void watchForHub(long now) {
		if (!comeBack.get() || lastRoute == null || stage != Stage.IDLE || recording || retryAt != 0 || mc.player == null) return;
		var server = mc.getCurrentServer();
		if (server == null || !ConfigManager.serverKey(server.ip).equals(ConfigManager.serverKey(lastRoute.ip))) return;
		boolean inHub = (mc.level != arrivedLevel || now - arrivedAt > STILL_IN_HUB) && mc.screen == null;
		if (inHub) {
			inHub = false;
			for (int i = 0; i < 9 && !inHub; i++) inHub = isTrigger(mc.player.getInventory().getItem(i), lastRoute);
		}
		if (!inHub) {
			hubSince = 0;
			return;
		}
		if (hubSince == 0) hubSince = now;
		if (now - hubSince < 4_000) return;
		hubSince = 0;
		AetherClient.LOG.info("Shortcut {}: back in the hub, going again", lastRoute.name);
		thrownBack();
		runHere(lastRoute);
	}

	public void onDisconnect() {
		stop();
		finished = null;
		refusals = 0;
		backoff = 0;
		retryAt = 0;
		recording = false;
		unconfirmed = null;
		gotIn = false;
	}

	private void fail(String key, String fallback) {
		String name = running.name;
		stop();
		dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.SERVER, L.tr(key, fallback, name));
	}

	private static String withoutDigits(String s) {
		return s.replaceAll("\\d+", "").trim();
	}

	/** The entry in the open menu: by its exact name anywhere, else where it was, if only numbers in its name changed. */
	private static int find(AbstractContainerMenu menu, Step wanted) {
		for (int i = 0; i < menu.slots.size(); i++) {
			Slot s = menu.slots.get(i);
			if (!(s.container instanceof Inventory) && s.hasItem() && s.getItem().getHoverName().getString().equals(wanted.name())) return i;
		}
		if (wanted.slot() < menu.slots.size()) {
			Slot s = menu.slots.get(wanted.slot());
			if (!(s.container instanceof Inventory) && s.hasItem() && withoutDigits(s.getItem().getHoverName().getString()).equals(withoutDigits(wanted.name()))) return wanted.slot();
		}
		return -1;
	}

	@Override
	public void onTick() {
		long now = System.currentTimeMillis();
		if (recording) tickRecording(now);
		if (unconfirmed != null) confirmArrival(now);
		watchForHub(now);
		if (retryAt != 0) {
			if (finished == null || mc.level != finishedLevel) {
				// moved: it let us in, or somewhere else entirely
				retryAt = 0;
				backoff = 0;
			} else if (now >= retryAt) {
				Shortcut again = finished;
				runHere(again);
				quickStart = true;
			}
		}
		if (stage == Stage.IDLE) return;
		if (!started) {
			// the connection ended up somewhere else: this route isn't for here
			var server = mc.getCurrentServer();
			if (server == null || !ConfigManager.serverKey(server.ip).equals(ConfigManager.serverKey(running.ip))) {
				stop();
				return;
			}
			started = true;
			since = now;
		}
		switch (stage) {
			case WAIT_ITEM -> {
				if (now - since > itemWait.get() * 1000) {
					fail("aether.server_shortcuts.no_hub_item", "%s: the menu item never appeared");
					return;
				}
				// /login and the like come first; don't touch anything while a screen is open
				if (mc.screen != null) return;
				if (item(running.trigger) == Items.AIR) return;
				for (int i = 0; i < 9; i++) {
					if (isTrigger(mc.player.getInventory().getItem(i), running)) {
						originalSlot = mc.player.getInventory().getSelectedSlot();
						mc.player.getInventory().setSelectedSlot(i);
						stage = Stage.USE;
						since = now;
						return;
					}
				}
			}
			case USE -> {
				// a moment for the server to settle after the login
				if (now - since < (quickStart ? 50 : clickDelay.get() * 2)) return;
				mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
				step = 0;
				stage = Stage.WAIT_MENU;
				since = now;
			}
			case WAIT_MENU -> {
				if (mc.screen instanceof AbstractContainerScreen<?> && !(mc.screen instanceof InventoryScreen)) {
					stage = Stage.CLICK;
					since = now;
				} else if (now - since > MENU_WAIT) {
					fail("aether.server_shortcuts.no_menu", "%s: the menu didn't open");
				}
			}
			case CLICK -> {
				if (!(mc.screen instanceof AbstractContainerScreen<?> screen) || mc.screen instanceof InventoryScreen) {
					if (now - since > MENU_WAIT) fail("aether.server_shortcuts.no_menu", "%s: the menu didn't open");
					return;
				}
				if (now - since < clickDelay.get()) return;
				Step wanted = running.steps.get(step);
				int slot = find(screen.getMenu(), wanted);
				if (slot < 0) {
					// the menu's items can come a moment after the menu; after that, it's yours to pick by hand
					if (now - since > clickDelay.get() + ENTRY_WAIT) fail("aether.server_shortcuts.no_entry", "%s: the entry isn't in the menu any more");
					return;
				}
				AetherClient.LOG.info("Shortcut {}: step {} slot {}", running.name, step, slot);
				mc.gameMode.handleInventoryMouseClick(screen.getMenu().containerId, slot, 0, ClickType.PICKUP, mc.player);
				step++;
				since = now;
				if (step >= running.steps.size()) {
					// the hub can answer before the menu is even closed
					finished = running;
					finishedAt = now;
					finishedLevel = mc.level;
					unconfirmed = running;
					movedAt = 0;
					queued = false;
					arrived(running);
				}
				if (step >= running.steps.size()) stage = Stage.DONE;
			}
			case DONE -> {
				if (now - since < 800) return;
				if (mc.screen instanceof AbstractContainerScreen<?> && !(mc.screen instanceof InventoryScreen)) mc.player.closeContainer();
				stop();
			}
			default -> {
			}
		}
	}

	@Override
	public void onDisable() {
		stop();
		recording = false;
	}

	public void setServerPack(Shortcut s, boolean take) {
		s.serverPack = take;
		saveFile();
	}

	public void remove(Shortcut s) {
		shortcuts.remove(s);
		saveFile();
	}

	// ------------------------------------------------------------------ server status for the menu

	/** The same status request the server list makes, in the background. */
	public static final class Status {
		final ServerData data;
		long askedAt;

		Status(String ip) {
			data = new ServerData(ip, ip, ServerData.Type.OTHER);
		}

		/** Players online, or -1. */
		public int online() {
			return data.players == null ? -1 : data.players.online();
		}

		public long ping() {
			return data.ping;
		}

		public boolean offline() {
			return data.players == null && System.currentTimeMillis() - askedAt > STATUS_GIVE_UP;
		}
	}

	private final Map<String, Status> statuses = new HashMap<>();
	private final ServerStatusPinger pinger = new ServerStatusPinger();
	private ExecutorService pool;

	public Status status(String ip) {
		Status status = statuses.computeIfAbsent(ip, Status::new);
		long now = System.currentTimeMillis();
		if (now - status.askedAt >= STATUS_EVERY) {
			status.askedAt = now;
			if (pool == null) pool = Executors.newSingleThreadExecutor(r -> {
				Thread t = new Thread(r, "Aether server status");
				t.setDaemon(true);
				return t;
			});
			pool.submit(() -> {
				try {
					status.data.protocol = SharedConstants.getCurrentVersion().protocolVersion();
					pinger.pingServer(status.data, () -> {
					}, () -> {
					}, EventLoopGroupHolder.remote(mc.options.useNativeTransport()));
				} catch (Exception e) {
					status.data.players = null;
				}
			});
		}
		return status;
	}

	public void tickStatus() {
		pinger.tick();
	}

	public void stopStatus() {
		pinger.removeAll();
		statuses.clear();
	}

	// ------------------------------------------------------------------ file

	private void loadFile() {
		if (!Files.exists(FILE)) return;
		try {
			JsonObject root = JsonParser.parseString(Files.readString(FILE, StandardCharsets.UTF_8)).getAsJsonObject();
			for (JsonElement e : root.getAsJsonArray("shortcuts")) {
				Shortcut s = read(e.getAsJsonObject());
				if (!s.steps.isEmpty()) shortcuts.add(s);
			}
			if (root.has("navigator")) navigatorRoute = read(root.getAsJsonObject("navigator"));
		} catch (IOException | RuntimeException e) {
			AetherClient.LOG.error("Could not read shortcuts", e);
		}
	}

	private static Shortcut read(JsonObject o) {
		Shortcut s = new Shortcut();
		s.name = o.get("name").getAsString();
		s.ip = o.get("ip").getAsString();
		s.trigger = o.get("trigger").getAsString();
		s.icon = o.has("icon") ? o.get("icon").getAsString() : s.trigger;
		s.triggerName = o.has("trigger_name") ? o.get("trigger_name").getAsString() : "";
		s.serverPack = !o.has("server_pack") || o.get("server_pack").getAsBoolean();
		for (JsonElement step : o.getAsJsonArray("steps")) {
			JsonObject j = step.getAsJsonObject();
			s.steps.add(new Step(j.get("slot").getAsInt(), j.get("name").getAsString()));
		}
		return s;
	}

	private static JsonObject write(Shortcut s) {
		JsonObject o = new JsonObject();
		o.addProperty("name", s.name);
		o.addProperty("ip", s.ip);
		o.addProperty("trigger", s.trigger);
		o.addProperty("icon", s.icon);
		o.addProperty("trigger_name", s.triggerName);
		o.addProperty("server_pack", s.serverPack);
		JsonArray steps = new JsonArray();
		for (Step step : s.steps) {
			JsonObject j = new JsonObject();
			j.addProperty("slot", step.slot());
			j.addProperty("name", step.name());
			steps.add(j);
		}
		o.add("steps", steps);
		return o;
	}

	private void saveFile() {
		JsonArray list = new JsonArray();
		for (Shortcut s : shortcuts) list.add(write(s));
		JsonObject root = new JsonObject();
		root.add("shortcuts", list);
		if (navigatorRoute != null) root.add("navigator", write(navigatorRoute));
		dev.aether.util.SafeFile.later(FILE, () -> GSON.toJson(root));
	}
}
