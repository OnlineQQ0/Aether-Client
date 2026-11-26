package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.NumberSetting;
import dev.aether.ui.L;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;

/**
 * Adds "Reconnect" to the disconnected screen and counts down to doing it by itself. A limited number of
 * tries in a row, so a server that keeps kicking you (or a ban) doesn't turn into a loop.
 */
public class AutoReconnect extends Module {
	private final NumberSetting delay = number("delay", "Reconnect after", 5, 1, 60, 1, "s");
	/** 0 means keep trying. */
	private final NumberSetting tries = number("tries", "Tries in a row (0 = no limit)", 10, 0, 100, 1, "");
	private final dev.aether.setting.BoolSetting route = bool("route", "Then follow the last shortcut", true);

	private ServerData last;
	private long joinedAt;
	private int attempts;

	public AutoReconnect() {
		super("auto_reconnect", "Auto Reconnect", "Rejoins after a kick or a lost connection", Category.CHAT, "refresh-cw");
		ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
			if (screen instanceof DisconnectedScreen) decorate(screen);
		});
	}

	/** Called on every join: remember the server, and count it as a real visit once it lasts a while. */
	public void onJoin() {
		ServerData data = mc.getCurrentServer();
		if (data != null && !mc.isLocalServer()) last = new ServerData(data.name, data.ip, ServerData.Type.OTHER);
		joinedAt = System.currentTimeMillis();
	}

	private void reconnect() {
		if (last == null) return;
		attempts++;
		// back to the place in the server too: the shortcut that last got somewhere here waits for the hub's item
		var shortcut = route.get() ? dev.aether.module.ModuleManager.SERVER_SHORTCUTS.routeFor(last.ip) : null;
		if (shortcut != null && dev.aether.module.ModuleManager.SERVER_SHORTCUTS.isEnabled()) dev.aether.module.ModuleManager.SERVER_SHORTCUTS.prepare(shortcut);
		ConnectScreen.startConnecting(new JoinMultiplayerScreen(new TitleScreen()), mc, ServerAddress.parseString(last.ip), last, false, null);
	}

	private Component label() {
		return Component.literal(L.tr("aether.auto_reconnect.now", "Reconnect to %s", last.name));
	}

	private void decorate(Screen screen) {
		if (last == null) return;
		// a session that lasted is a fresh start; quick kicks right after joining count toward the limit
		if (System.currentTimeMillis() - joinedAt > 30_000) attempts = 0;
		boolean auto = isEnabled() && (tries.intValue() == 0 || attempts < tries.intValue());
		long at = System.currentTimeMillis() + delay.intValue() * 1000L;
		int bottom = 0;
		for (AbstractWidget widget : Screens.getButtons(screen)) bottom = Math.max(bottom, widget.getY() + widget.getHeight());
		int x = screen.width / 2 - 100, y = Math.max(bottom + 6, screen.height / 2);
		boolean[] stopped = {!auto};
		Button now = Button.builder(label(), b -> reconnect()).bounds(x, y, 200, 20).build();
		Button cancel = Button.builder(Component.literal(L.tr("aether.auto_reconnect.cancel", "Stay here")), b -> {
			stopped[0] = true;
			b.visible = false;
		}).bounds(x, y + 24, 200, 20).build();
		cancel.visible = auto;
		Screens.getButtons(screen).add(now);
		Screens.getButtons(screen).add(cancel);
		ScreenEvents.afterTick(screen).register(s -> {
			if (stopped[0]) {
				now.setMessage(label());
				return;
			}
			long left = at - System.currentTimeMillis();
			if (left <= 0) {
				stopped[0] = true;
				reconnect();
				return;
			}
			now.setMessage(Component.literal(L.tr("aether.auto_reconnect.in", "Reconnecting in %d s...", (int) Math.ceil(left / 1000.0))));
		});
	}
}
