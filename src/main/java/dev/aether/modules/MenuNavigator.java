package dev.aether.modules;

import dev.aether.input.Bind;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.module.ModuleManager;
import dev.aether.setting.BindSetting;
import dev.aether.setting.ModeSetting;
import dev.aether.setting.NumberSetting;

import java.util.Locale;

/**
 * Walks a server's item menu for you, the way a server shortcut does: the route is recorded once by doing it by hand
 * (the hub item that opens the menu and the entries clicked), and each entry is found again by its name, so a menu
 * that moves its items around doesn't break it. The walking itself is Server Shortcuts' (see ServerShortcuts), which
 * also tries again when the place is full.
 * <p>
 * It starts by itself when the hub's item shows up in the hotbar, or on a key. Having finished, it leaves things alone
 * for a while; being moved to another world (kicked back to the hub) lets it start again once the hub has settled.
 */
public class MenuNavigator extends Module {
	/** The world has just changed: the inventory and the hub's plugins need a moment. */
	private static final long SETTLE_AFTER_WORLD = 2000;
	private static final java.util.regex.Pattern REFUSAL = java.util.regex.Pattern.compile("не удалось подключиться|переполнен|заполнен|сервер полон|нет мест|на сервер заходит|перезагру|перезапуск|рестарт|недоступен|выключен|server is full|could not connect|couldn't connect|unable to connect|failed to connect|restart|unavailable|offline");
	/** The hub asking us to slow down ("wait a few seconds before reconnecting"). */
	private static final java.util.regex.Pattern SLOW_DOWN = java.util.regex.Pattern.compile("подождите|повторн|повторым|please wait|wait a|too fast|too many|too quickly");
	private static final long MAX_BACKOFF = 10_000;

	private final ModeSetting trigger = mode("trigger", "Start", "Item appears", "Item appears", "On bind");
	private final BindSetting startKey = add(new BindSetting("start_key", "Start key", Bind.NONE)).visibleWhen(() -> trigger.is("On bind"));
	private final NumberSetting afterRun = number("after_run", "Wait after finishing", 15, 3, 120, 1, "s");

	private Object lastLevel;
	private long levelSince, pausedUntil;
	private boolean requested;

	public MenuNavigator() {
		super("menu_navigator", "Menu Navigator", "Clicks through a server menu for you", Category.CHAT, "compass");
	}

	public ServerShortcuts.Shortcut route() {
		return ModuleManager.SERVER_SHORTCUTS.navigatorRoute;
	}

	@Override
	public boolean onBindPressed(int bind) {
		if (!trigger.is("On bind") || bind != startKey.get()) return false;
		requested = true;
		return true;
	}

	@Override
	public void onTick() {
		long now = System.currentTimeMillis();
		if (mc.level != lastLevel) {
			// moved somewhere else: onto the server, or kicked back to the hub
			lastLevel = mc.level;
			levelSince = now;
			pausedUntil = 0;
		}
		ServerShortcuts shortcuts = ModuleManager.SERVER_SHORTCUTS;
		ServerShortcuts.Shortcut route = route();
		boolean asked = requested;
		requested = false;
		if (route == null || shortcuts.running() || shortcuts.recording() || mc.screen != null) return;
		if (!asked) {
			if (!trigger.is("Item appears") || now < pausedUntil || now - levelSince < SETTLE_AFTER_WORLD) return;
			if (!shortcuts.triggerInHotbar(route)) return;
			shortcuts.thrownBack();
		}
		// the route is walked by Server Shortcuts, so it has to be on, as it is out of the box
		if (!shortcuts.isEnabled()) shortcuts.setEnabled(true);
		shortcuts.runHere(route);
		pausedUntil = now + afterRun.intValue() * 1000L;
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
}
