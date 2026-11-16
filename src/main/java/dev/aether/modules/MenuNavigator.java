package dev.aether.modules;

import dev.aether.input.Bind;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.*;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Walks a server's item menu for you: selects the trigger item, right-clicks it, clicks up to five
 * slots in the menu that opens, closes the menu and switches back. Typical use: the hub compass that opens
 * a server selector.
 * <p>
 * Pages take as long as the server takes, so a step isn't clicked on a timer alone: after each click it waits
 * for the menu to change, then for it to stay still for that step's delay, and only clicks a slot with something in it.
 * <p>
 * It only works in the hub: the hub's item has a name of its own, an ordinary compass on the server doesn't count.
 * Having finished, it leaves things alone for a while; being moved to another world (kicked back to the hub)
 * lets it start again as soon as the hub's item is there.
 */
public class MenuNavigator extends Module {
	private static final int STEPS = 5;
	/** A click that changed nothing was probably dropped by the server; it's tried again this often. */
	private static final long RETRY_AFTER = 1500;
	private static final int MAX_RETRIES = 2;
	/** The world has just changed: the inventory and the hub's plugins need a moment. */
	private static final long SETTLE_AFTER_WORLD = 2000;
	private static final long REFUSAL_WINDOW = 5000;
	private static final java.util.regex.Pattern REFUSAL = java.util.regex.Pattern.compile("не удалось подключиться|переполнен|заполнен|сервер полон|нет мест|на сервер заходит|server is full|could not connect|couldn't connect|unable to connect|failed to connect");
	/** The hub asking us to slow down ("wait a few seconds before reconnecting"). */
	private static final java.util.regex.Pattern SLOW_DOWN = java.util.regex.Pattern.compile("подождите|повторн|повторым|please wait|wait a|too fast|too many|too quickly");
	private static final long MAX_BACKOFF = 10_000;

	private final ModeSetting trigger = mode("trigger", "Start", "Item appears", "Item appears", "On bind");
	private final BindSetting startKey = add(new BindSetting("start_key", "Start key", Bind.NONE)).visibleWhen(() -> trigger.is("On bind"));
	private final StringSetting item = add(new StringSetting("item", "Trigger item id", "minecraft:compass", 64, "minecraft:compass"));
	private final BoolSetting hubOnly = bool("hub_only", "Only the hub's item (one with its own name)", true).visibleWhen(() -> trigger.is("Item appears"));
	private final StringSetting itemName = add(new StringSetting("item_name", "Item name contains", "", 64, "any name")).visibleWhen(() -> trigger.is("Item appears") && hubOnly.get());
	private final NumberSetting afterRun = number("after_run", "Wait after finishing", 15, 3, 120, 1, "s");
	private final NumberSetting retryDelay = number("retry_delay", "Try again if the server is full after", 1, 0.2, 30, 0.1, "s");
	private final NumberSetting useDelay = number("use_delay", "Delay before use", 50, 0, 2000, 10, "ms");
	private final List<NumberSetting> slots = new ArrayList<>();
	private final List<NumberSetting> delays = new ArrayList<>();
	private final NumberSetting closeDelay = number("close_delay", "Close menu after", 500, 0, 5000, 50, "ms");
	private final BoolSetting closeMenu = bool("close_menu", "Close menu at the end", true);
	private final NumberSetting cooldown = number("cooldown", "Repeat cooldown", 3, 0, 60, 1, "s");
	private final NumberSetting timeout = number("timeout", "Give up after", 4, 1, 20, 1, "s");
	private final StringSetting abortTitle = add(new StringSetting("abort_title", "Stop if menu title is", "", 64, "exact title"));

	private enum Stage { IDLE, USE, WAIT_MENU, CLICK, CLOSE }

	private Stage stage = Stage.IDLE;
	private int step;
	private long stageSince;
	private long lastRun;
	private int originalSlot = -1;
	private boolean manualRequest;
	/** No new run before this, unless the world changes. */
	private long pausedUntil;
	private Object lastLevel;
	/** When the route's last click went out; a refusal right after it is about that click. */
	private long routeClickAt;
	private int refusals;
	private boolean refused;
	/** Added to the retry delay while the hub keeps asking us to slow down; worn off by plain refusals. */
	private long backoff;
	private String lastView;
	private long lastChange, lastFailNotice, clickedAt;
	/** Waiting for the menu to show the result of this click. */
	private boolean awaitingChange;
	private String clickedView, clickedItem;
	private int clickedSlot, retries;

	public MenuNavigator() {
		super("menu_navigator", "Menu Navigator", "Clicks through a server menu for you", Category.CHAT, "compass");
		for (int i = 0; i < STEPS; i++) {
			int n = i + 1;
			slots.add(number("slot_" + n, "Step " + n + " slot", n == 1 ? 21 : -1, -1, 89, 1, ""));
			delays.add(number("delay_" + n, "Step " + n + " delay", 500, 0, 5000, 50, "ms").visibleWhen(() -> slots.get(n - 1).intValue() >= 0));
		}
	}

	private Item triggerItem() {
		Identifier id = Identifier.tryParse(item.get().trim().toLowerCase(Locale.ROOT));
		return id == null ? Items.AIR : BuiltInRegistries.ITEM.getValue(id);
	}

	private int findTrigger() {
		Item target = triggerItem();
		if (target == Items.AIR) return -1;
		for (int i = 0; i < 9; i++) {
			ItemStack stack = mc.player.getInventory().getItem(i);
			if (stack.is(target) && isHubItem(stack)) return i;
		}
		return -1;
	}

	/** The hub hands out items named by the server; the same item on the server itself is plain. */
	private boolean isHubItem(ItemStack stack) {
		if (!trigger.is("Item appears") || !hubOnly.get()) return true;
		String name = stack.getHoverName().getString();
		if (name.equals(stack.getItem().getDefaultInstance().getHoverName().getString())) return false;
		String wanted = itemName.get().trim().toLowerCase(Locale.ROOT);
		return wanted.isEmpty() || name.toLowerCase(Locale.ROOT).contains(wanted);
	}

	@Override
	public boolean onBindPressed(int bind) {
		if (trigger.is("On bind") && bind == startKey.get()) {
			manualRequest = true;
			return true;
		}
		return false;
	}

	@Override
	public void onTick() {
		if (dev.aether.module.ModuleManager.SERVER_SHORTCUTS.running()) return;
		long now = System.currentTimeMillis();

		if (mc.level != lastLevel) {
			// moved somewhere else: onto the server, or kicked back. Whatever was going on is over
			lastLevel = mc.level;
			if (stage != Stage.IDLE) finish();
			pausedUntil = now + SETTLE_AFTER_WORLD;
			lastRun = 0;
			routeClickAt = 0;
			refusals = 0;
			backoff = 0;
		}

		if (mc.screen instanceof AbstractContainerScreen<?> screen && !abortTitle.get().isBlank()
			&& screen.getTitle().getString().trim().equalsIgnoreCase(abortTitle.get().trim())) {
			mc.player.closeContainer();
			finish();
			return;
		}

		switch (stage) {
			case IDLE -> {
				boolean wanted = trigger.is("On bind") ? manualRequest : now >= pausedUntil && now - lastRun >= cooldown.get() * 1000;
				manualRequest = false;
				if (!wanted || mc.screen != null) return;
				int slot = findTrigger();
				if (slot < 0) return;
				originalSlot = mc.player.getInventory().getSelectedSlot();
				mc.player.getInventory().setSelectedSlot(slot);
				enter(Stage.USE, now);
			}
			case USE -> {
				if (now - stageSince < useDelay.get()) return;
				if (mc.player.getMainHandItem().is(triggerItem())) mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
				step = 0;
				enter(Stage.WAIT_MENU, now);
			}
			case WAIT_MENU -> {
				if (mc.screen instanceof AbstractContainerScreen<?>) {
					lastView = null;
					awaitingChange = false;
					retries = 0;
					enter(Stage.CLICK, now);
				} else if (now - stageSince > timeout.get() * 1000) {
					fail("aether.menu_navigator.no_menu", "Menu Navigator: the menu didn't open");
				}
			}
			case CLICK -> {
				while (step < STEPS && slots.get(step).intValue() < 0) step++;
				if (step >= STEPS) {
					enter(Stage.CLOSE, now);
					return;
				}
				if (!(mc.screen instanceof AbstractContainerScreen<?> screen)) {
					// the menu changed page and hasn't reopened yet; wait for it like at the start
					if (now - stageSince > timeout.get() * 1000) fail("aether.menu_navigator.closed", "Menu Navigator: the menu closed before step %d", step + 1);
					return;
				}
				var menu = screen.getMenu();
				String view = view(menu, -1);
				if (!view.equals(lastView)) {
					lastView = view;
					lastChange = now;
				}
				if (awaitingChange) {
					if (changedSinceClick(menu)) {
						awaitingChange = false;
						retries = 0;
						stageSince = now;
					} else if (now - clickedAt > RETRY_AFTER) {
						if (retries >= MAX_RETRIES) {
							fail("aether.menu_navigator.no_change", "Menu Navigator: step %d changed nothing", step);
							return;
						}
						retries++;
						click(menu, clickedSlot, now);
					}
					return;
				}
				// the page has to settle first: items often arrive just after the menu opens
				boolean settled = now - lastChange >= delays.get(step).get();
				boolean late = now - stageSince > timeout.get() * 1000;
				if (!settled && !late) return;
				int slot = slots.get(step).intValue();
				if (slot >= menu.slots.size() || !menu.slots.get(slot).hasItem()) {
					if (late) fail("aether.menu_navigator.empty", "Menu Navigator: step %d, slot %d is empty", step + 1, slot);
					return;
				}
				clickedView = view(menu, slot);
				clickedItem = name(menu.slots.get(slot).getItem());
				click(menu, slot, now);
				step++;
				stageSince = now;
				awaitingChange = hasNextStep();
				if (!awaitingChange) {
					routeClickAt = now;
					refused = false;
				}
			}
			case CLOSE -> {
				if (now - stageSince < closeDelay.get()) return;
				if (closeMenu.get() && mc.screen instanceof AbstractContainerScreen<?>) mc.player.closeContainer();
				finish();
				// the transfer can take a while; don't start clicking again while it does
				if (refusals == 0 || now >= pausedUntil) pausedUntil = now + afterRun.intValue() * 1000L;
			}
		}
	}

	/** The hub's answer when a transfer doesn't happen: the place is full or can't be reached. */
	public static boolean isRefusal(String text) {
		String lower = text.toLowerCase(Locale.ROOT);
		return REFUSAL.matcher(lower).find() || SLOW_DOWN.matcher(lower).find();
	}

	/** The next pause extra for a refusal: longer when asked to slow down, shrinking again otherwise. */
	public static long nextBackoff(long backoff, String text) {
		if (SLOW_DOWN.matcher(text.toLowerCase(Locale.ROOT)).find()) return Math.min(MAX_BACKOFF, backoff + backoff / 2 + 1000);
		return Math.max(0, backoff - 250);
	}

	/** A server message: if it refuses the transfer we just asked for, try again soon instead of after the long wait. */
	public void onMessage(String text) {
		long now = System.currentTimeMillis();
		if (!isEnabled() || now - routeClickAt > REFUSAL_WINDOW || refused || !isRefusal(text)) return;
		refused = true;
		refusals++;
		backoff = nextBackoff(backoff, text);
		// the answer is in, so there's no need to hold the menu open or sit out the usual waits
		if (stage != Stage.IDLE) {
			if (mc.screen instanceof AbstractContainerScreen<?>) mc.player.closeContainer();
			finish();
		}
		long delay = Math.round(retryDelay.get() * 1000) + backoff;
		pausedUntil = now + delay;
		lastRun = 0;
		mc.gui.setOverlayMessage(net.minecraft.network.chat.Component.literal(dev.aether.ui.L.tr("aether.menu_navigator.retrying", "Menu Navigator: the server is full, try %d in %s s", refusals + 1, String.format(Locale.ROOT, "%.1f", delay / 1000.0))), false);
	}

	private void click(net.minecraft.world.inventory.AbstractContainerMenu menu, int slot, long now) {
		dev.aether.AetherClient.LOG.info("Menu Navigator: step {} slot {} ({}){}", step + (awaitingChange ? 0 : 1), slot, clickedItem, mc.getWindow().isMinimized() ? " [minimized]" : "");
		clickedSlot = slot;
		clickedAt = now;
		mc.gameMode.handleInventoryMouseClick(menu.containerId, slot, 0, ClickType.PICKUP, mc.player);
	}

	private boolean hasNextStep() {
		for (int i = step; i < STEPS; i++) if (slots.get(i).intValue() >= 0) return true;
		return false;
	}

	private static String name(ItemStack stack) {
		return stack.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(stack.getItem()) + "|" + stack.getHoverName().getString();
	}

	/** What the menu shows, without the player's own inventory and one slot to leave out (-1 for none). */
	private static String view(net.minecraft.world.inventory.AbstractContainerMenu menu, int skip) {
		StringBuilder out = new StringBuilder().append(menu.containerId).append(';');
		for (int i = 0; i < menu.slots.size(); i++) {
			Slot slot = menu.slots.get(i);
			if (i != skip && !(slot.container instanceof Inventory)) out.append(name(slot.getItem())).append(';');
		}
		return out.toString();
	}

	/**
	 * Whether the click did something. The clicked slot looks empty right after clicking (the game shows the item
	 * as picked up until the server answers), so that slot only counts once it holds something else.
	 */
	private boolean changedSinceClick(net.minecraft.world.inventory.AbstractContainerMenu menu) {
		if (!view(menu, clickedSlot).equals(clickedView)) return true;
		String now = clickedSlot < menu.slots.size() ? name(menu.slots.get(clickedSlot).getItem()) : "";
		return !now.isEmpty() && !now.equals(clickedItem);
	}

	/** Gives up on this run and says why, without repeating itself every retry. */
	private void fail(String key, String fallback, Object... args) {
		long now = System.currentTimeMillis();
		if (now - lastFailNotice > 30_000) {
			lastFailNotice = now;
			dev.aether.util.Chat.info(dev.aether.ui.L.tr(key, fallback, args));
		}
		finish();
		pausedUntil = now + afterRun.intValue() * 1000L;
	}

	private void enter(Stage next, long now) {
		stage = next;
		stageSince = now;
	}

	private void finish() {
		if (originalSlot >= 0 && mc.player != null) mc.player.getInventory().setSelectedSlot(originalSlot);
		originalSlot = -1;
		stage = Stage.IDLE;
		step = 0;
		awaitingChange = false;
		lastRun = System.currentTimeMillis();
	}

	@Override
	public void onDisable() {
		if (stage != Stage.IDLE) finish();
	}
}
