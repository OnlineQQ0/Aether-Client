package dev.aether.modules;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.aether.AetherClient;
import dev.aether.mixin.DisconnectedScreenAccessor;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.module.ModuleManager;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.ui.AetherTitleScreen;
import dev.aether.ui.L;
import dev.aether.util.BanNotice;
import dev.aether.util.Journal;
import dev.aether.util.SafeFile;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Adds "Reconnect" to the disconnected screen and counts down to doing it by itself, as many times as it takes: it is
 * meant to keep the player on the server unattended, overnight included. Two kicks stop it, because going back can't
 * help: a ban, and the account joining from somewhere else (two clients would keep kicking each other).
 * <p>
 * It also survives the game itself: while the player is on a server (or on the way back to one) a small file says
 * where, and the game started again after a crash — by the launcher's guard or by hand within a few minutes — goes
 * straight back there. Leaving for the menus, quitting, or the launcher's Stop button removes the file.
 */
public class AutoReconnect extends Module {
	private static final Pattern ELSEWHERE = Pattern.compile("другого места|другого устройства|другом месте|уже (?:в игре|на сервере|онлайн|играет|подключ)|logged in from another location|already (?:connected|logged in|online|playing)", Pattern.UNICODE_CHARACTER_CLASS);
	private static final Pattern NEEDS_PACK = Pattern.compile("resource ?pack|ресурс-?пак|текстур-?пак|пакет ресурсов|набор ресурсов", Pattern.UNICODE_CHARACTER_CLASS);

	/** A few quick tries, then the pause doubles up to this: a server that is down for minutes needn't be knocked on every 5 s. */
	private static final long MAX_PAUSE = 30_000;
	private static final int QUICK_TRIES = 3;
	/** A visit this long counts as having got in: the next drop starts from the short pause again. */
	private static final long REAL_VISIT = 60_000;

	private static final Path SESSION = FabricLoader.getInstance().getConfigDir().resolve("aether").resolve("session.json");
	/** Older than this, the file is from a game that was left long ago (the computer turned off), not a crash just now. */
	private static final long SESSION_FRESH = 5 * 60_000;
	private static final long SESSION_EVERY = 30_000;

	private enum Kick {
		OTHER("kick"), BAN("ban"), ELSEWHERE("elsewhere"), NEEDS_PACK("pack");

		/** The journal's name for it. */
		final String id;

		Kick(String id) {
			this.id = id;
		}
	}

	private final NumberSetting delay = number("delay", "Reconnect after", 5, 1, 60, 1, "s");
	private final BoolSetting route = bool("route", "Then follow the last shortcut", true);
	private final BoolSetting afterCrash = bool("after_crash", "Back after a game crash", true);

	private ServerData last;
	private long joinedAt;
	private int failures;

	/** Where the previous run of the game was when it ended without quitting; read once at start. */
	private JsonObject resume = readSession();
	private int menuTicks;
	private boolean onServer;
	private long sessionWritten;

	/** The connection of the current stay on a server, as the journal tells it: a proxy moves the player between its servers over the same one. */
	private Connection stay;
	private long staySince;
	/** The server is handing the player over to another address: a new connection, the same stay. */
	private boolean transferred;
	/** When the last stay was cut off (0 once back, or given up), and the tries to get back since. */
	private long cutOffAt;
	private int returns;

	public AutoReconnect() {
		super("auto_reconnect", "Auto Reconnect", "Rejoins after a kick or a lost connection", Category.CHAT, "refresh-cw");
		ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
			if (screen instanceof DisconnectedScreen) decorate(screen);
		});
		// modules tick only in a world, and the menus are where all of this happens
		ClientTickEvents.END_CLIENT_TICK.register(this::tickSession);
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> forgetSession());
	}

	/** Called on every join: remember the server, and count it as a real visit once it lasts a while. */
	public void onJoin() {
		ServerData data = mc.getCurrentServer();
		if (data == null || mc.isLocalServer()) {
			onServer = false;
			forgetSession();
			return;
		}
		last = new ServerData(data.name, data.ip, ServerData.Type.OTHER);
		// the answer to the server's resource pack carries over, or reconnecting would stop on the question
		last.setResourcePackStatus(data.getResourcePackStatus());
		joinedAt = System.currentTimeMillis();
		onServer = true;
		writeSession();
		tellArrival(data);
	}

	private void tellArrival(ServerData data) {
		Connection connection = mc.getConnection().getConnection();
		boolean same = stay == connection || stay != null && transferred;
		if (stay != null && !same) Journal.add("left");
		stay = connection;
		transferred = false;
		if (same) return;
		staySince = System.currentTimeMillis();
		if (cutOffAt != 0) Journal.add("back", "seconds", Math.round((staySince - cutOffAt) / 1000.0), "tries", returns);
		else Journal.add("join", "server", data.ip, "name", data.name);
		cutOffAt = 0;
	}

	/** The server the player is on or on the way back to; null in the menus. */
	public ServerData server() {
		return onServer ? last : null;
	}

	/** When the stay on this server began, 0 when there is none. */
	public long since() {
		return stay == null ? 0 : staySince;
	}

	private void reconnect() {
		reconnect(null);
	}

	private void reconnect(Kick kick) {
		if (last == null) return;
		ServerShortcuts shortcuts = ModuleManager.SERVER_SHORTCUTS;
		// back to the place in the server too: the shortcut that last got somewhere here waits for the hub's item
		var shortcut = route.get() ? shortcuts.routeFor(last.ip) : null;
		if (shortcut != null && shortcuts.isEnabled()) {
			shortcuts.prepare(shortcut);
			shortcut.applyTo(last);
		}
		// the server would only kick again for the same refusal
		if (kick == Kick.NEEDS_PACK) last.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
		returns++;
		onServer = true;
		writeSession();
		ConnectScreen.startConnecting(new JoinMultiplayerScreen(new TitleScreen()), mc, ServerAddress.parseString(last.ip), last, false, null);
	}

	private static Component reason(Screen screen) {
		return ((DisconnectedScreenAccessor) screen).aether$details().reason();
	}

	private static Kick kindOf(Screen screen) {
		Component reason = reason(screen);
		if (reason.getContents() instanceof TranslatableContents translatable) {
			String key = translatable.getKey();
			if (key.startsWith("multiplayer.disconnect.banned")) return Kick.BAN;
			if (key.equals("multiplayer.disconnect.duplicate_login")) return Kick.ELSEWHERE;
			if (key.equals("multiplayer.requiredTexturePrompt.disconnect")) return Kick.NEEDS_PACK;
		}
		if (BanNotice.isBan(reason.getString())) return Kick.BAN;
		String text = reason.getString().toLowerCase(Locale.ROOT);
		if (ELSEWHERE.matcher(text).find()) return Kick.ELSEWHERE;
		if (NEEDS_PACK.matcher(text).find()) return Kick.NEEDS_PACK;
		return Kick.OTHER;
	}

	private long pause() {
		long base = delay.intValue() * 1000L;
		if (failures <= QUICK_TRIES) return base;
		int doublings = Math.min(failures - QUICK_TRIES, 10);
		return Math.min(base << doublings, Math.max(base, MAX_PAUSE));
	}

	private Component label() {
		return Component.literal(L.tr("aether.auto_reconnect.now", "Reconnect to %s", last.name));
	}

	/** One disconnect: the screen is set up again when resources reload (the server's pack goes away), and that is not another try. */
	private static final class Countdown {
		final Screen screen;
		final Kick kick;
		final long at;
		boolean stopped;
		/** Added again when the screen is set up again, which keeps what is there. */
		Button now, cancel;

		Countdown(Screen screen, Kick kick, long at, boolean stopped) {
			this.screen = screen;
			this.kick = kick;
			this.at = at;
			this.stopped = stopped;
		}
	}

	private Countdown countdown;

	private void decorate(Screen screen) {
		if (last == null) return;
		// the server sends the player to another address: this screen is gone before it is seen
		if (reason(screen).getContents() instanceof TranslatableContents why && why.getKey().equals("disconnect.transfer")) {
			transferred = true;
			return;
		}
		if (countdown == null || countdown.screen != screen) countdown = start(screen);
		Countdown current = countdown;
		Screens.getButtons(screen).remove(current.now);
		Screens.getButtons(screen).remove(current.cancel);
		int bottom = 0;
		for (AbstractWidget widget : Screens.getButtons(screen)) bottom = Math.max(bottom, widget.getY() + widget.getHeight());
		int x = screen.width / 2 - 100, y = Math.max(bottom + 6, screen.height / 2);
		Button now = Button.builder(label(), b -> reconnect(current.kick)).bounds(x, y, 200, 20).build();
		Button cancel = Button.builder(Component.literal(L.tr("aether.auto_reconnect.cancel", "Stay here")), b -> {
			current.stopped = true;
			b.visible = false;
			onServer = false;
			forgetSession();
		}).bounds(x, y + 24, 200, 20).build();
		cancel.visible = !current.stopped;
		current.now = now;
		current.cancel = cancel;
		Screens.getButtons(screen).add(now);
		Screens.getButtons(screen).add(cancel);
		ScreenEvents.afterTick(screen).register(s -> {
			if (current.stopped) {
				now.setMessage(label());
				return;
			}
			long left = current.at - System.currentTimeMillis();
			if (left <= 0) {
				current.stopped = true;
				reconnect(current.kick);
				return;
			}
			now.setMessage(Component.literal(L.tr("aether.auto_reconnect.in", "Reconnecting in %d s...", (int) Math.ceil(left / 1000.0))));
		});
	}

	private Countdown start(Screen screen) {
		Kick kick = kindOf(screen);
		long now = System.currentTimeMillis();
		if (joinedAt > 0 && now - joinedAt > REAL_VISIT) failures = 0;
		joinedAt = 0;
		failures++;
		boolean refused = kick == Kick.BAN || kick == Kick.ELSEWHERE;
		boolean auto = isEnabled() && !refused;
		tellKick(screen, kick, refused, auto);
		if (refused) {
			AetherClient.LOG.info("Auto Reconnect: not going back to {}, {}", last.ip, kick == Kick.BAN ? "banned" : "joined from elsewhere");
			onServer = false;
			forgetSession();
		}
		long pause = pause();
		if (auto) AetherClient.LOG.info("Auto Reconnect: {} to {} in {} s (try {})", kick == Kick.NEEDS_PACK ? "with the server pack" : "going back", last.ip, pause / 1000, failures);
		return new Countdown(screen, kick, now + pause, !auto);
	}

	/** A stay that was cut off, or the way back closed for good. A try that only failed is followed by the next one and not worth a line. */
	private void tellKick(Screen screen, Kick kick, boolean refused, boolean again) {
		boolean cutOff = stay != null;
		if (!cutOff && !(refused && onServer)) return;
		Journal.add("kick", "reason", Journal.plain(reason(screen).getString()), "kind", kick.id, "again", again);
		stay = null;
		transferred = false;
		if (!cutOff) return;
		cutOffAt = System.currentTimeMillis();
		returns = 0;
	}

	// ------------------------------------------------------------------ after a crash

	private void tickSession(Minecraft client) {
		boolean menu = client.screen instanceof TitleScreen || client.screen instanceof AetherTitleScreen || client.screen instanceof JoinMultiplayerScreen;
		if (resume != null) {
			if (!(client.screen instanceof TitleScreen || client.screen instanceof AetherTitleScreen) || client.getOverlay() != null) {
				menuTicks = 0;
				return;
			}
			// the menu has to be up and settled, the same as the launcher's quick world waits for it
			if (++menuTicks < 20) return;
			JsonObject session = resume;
			resume = null;
			if (isEnabled() && afterCrash.get()) rejoin(session);
			return;
		}
		if (menu && client.level == null) {
			if (stay != null) Journal.add("left");
			stay = null;
			cutOffAt = 0;
		}
		if (menu && client.level == null && onServer) {
			// back in the menus by choice: the pause menu's Disconnect, or a connection given up on
			onServer = false;
			forgetSession();
			return;
		}
		if (onServer && System.currentTimeMillis() - sessionWritten > SESSION_EVERY) writeSession();
	}

	private void rejoin(JsonObject session) {
		String ip = session.get("ip").getAsString();
		last = new ServerData(session.get("name").getAsString(), ip, ServerData.Type.OTHER);
		last.setResourcePackStatus(ServerData.ServerPackStatus.valueOf(session.get("pack").getAsString()));
		ServerShortcuts shortcuts = ModuleManager.SERVER_SHORTCUTS;
		ServerShortcuts.Shortcut shortcut = null;
		if (session.has("route")) {
			String name = session.get("route").getAsString();
			if (session.has("navigator")) shortcut = shortcuts.navigatorRoute;
			else for (ServerShortcuts.Shortcut s : shortcuts.shortcuts)
				if (s.name.equals(name) && s.ip.equals(ip)) shortcut = s;
		}
		AetherClient.LOG.info("Auto Reconnect: the game ended while on {}, going back{}", ip, shortcut == null ? "" : " by " + shortcut.name);
		failures = 0;
		if (route.get() && shortcut != null && shortcuts.isEnabled()) {
			shortcuts.prepare(shortcut);
			shortcut.applyTo(last);
		}
		onServer = true;
		writeSession();
		ConnectScreen.startConnecting(new JoinMultiplayerScreen(new TitleScreen()), mc, ServerAddress.parseString(ip), last, false, null);
	}

	private void writeSession() {
		if (last == null) return;
		sessionWritten = System.currentTimeMillis();
		JsonObject session = new JsonObject();
		session.addProperty("name", last.name);
		session.addProperty("ip", last.ip);
		session.addProperty("pack", last.getResourcePackStatus().name());
		var shortcut = ModuleManager.SERVER_SHORTCUTS.routeFor(last.ip);
		if (shortcut != null) {
			session.addProperty("route", shortcut.name);
			if (shortcut == ModuleManager.SERVER_SHORTCUTS.navigatorRoute) session.addProperty("navigator", true);
		}
		session.addProperty("at", sessionWritten);
		SafeFile.later(SESSION, session::toString);
	}

	private static void forgetSession() {
		SafeFile.delete(SESSION);
	}

	private static JsonObject readSession() {
		if (!Files.exists(SESSION)) return null;
		try {
			JsonObject session = JsonParser.parseString(Files.readString(SESSION, StandardCharsets.UTF_8)).getAsJsonObject();
			if (!session.has("ip") || !session.has("at")) return null;
			if (System.currentTimeMillis() - session.get("at").getAsLong() > SESSION_FRESH) return null;
			return session;
		} catch (IOException | JsonParseException | IllegalStateException e) {
			AetherClient.LOG.warn("Auto Reconnect: unreadable {}: {}", SESSION, e.toString());
			return null;
		}
	}
}
