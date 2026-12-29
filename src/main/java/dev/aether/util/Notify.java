package dev.aether.util;

import dev.aether.config.ConfigManager;
import dev.aether.module.ModuleManager;
import dev.aether.modules.ItemHud;
import dev.aether.ui.Draw;
import dev.aether.ui.L;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * The client's own messages: a small panel at the edge of the screen (an element of the HUD, moved like the others),
 * the chat, both or neither, chosen per kind in the Notifications module. Without that module, or with the HUD off,
 * everything goes to the chat as before.
 */
public final class Notify {
	public enum Kind {
		FRIENDS("friends", "users", Chime.FRIEND), TOTEMS("totems", "shield", Chime.TOTEM), EVENTS("events", "clock", Chime.EVENT), CAPTURE("capture", "camera", Chime.CAPTURE),
		SERVER("server", "chevrons-right", Chime.MESSAGE), CLIENT("client", "info", Chime.MESSAGE);

		public final String id, icon;
		final Chime chime;

		Kind(String id, String icon, Chime chime) {
			this.id = id;
			this.icon = icon;
			this.chime = chime;
		}
	}

	private record Toast(Kind kind, String text, long at) {
	}

	private static final int WIDTH = 170, MAX = 4, IN = 220, OUT = 300;
	private static final Deque<Toast> TOASTS = new ArrayDeque<>();

	private Notify() {
	}

	public static void show(Kind kind, String text) {
		show(kind, Component.literal(text));
	}

	/** Must be called on the game thread. */
	public static void show(Kind kind, Component text) {
		var notifications = ModuleManager.NOTIFICATIONS;
		show(kind, text, notifications != null && notifications.isEnabled() ? kind.chime : null);
	}

	/** With another sound than the kind's own, or with none. */
	public static void show(Kind kind, Component text, Chime chime) {
		var notifications = ModuleManager.NOTIFICATIONS;
		boolean side = true, chat = false;
		if (notifications == null || !notifications.isEnabled() || !ModuleManager.ITEM_HUD.isEnabled()) {
			side = false;
			chat = true;
		} else {
			String where = notifications.where(kind);
			side = where.equals("Side") || where.equals("Both");
			chat = where.equals("Chat") || where.equals("Both");
		}
		if ((chat || side) && chime != null) chime.play();
		if (chat) Chat.info(text);
		if (!side) return;
		TOASTS.addLast(new Toast(kind, text.getString(), Util.getMillis()));
		while (TOASTS.size() > MAX) TOASTS.removeFirst();
	}

	private static long life() {
		return ModuleManager.NOTIFICATIONS == null ? 5000 : ModuleManager.NOTIFICATIONS.seconds() * 1000L;
	}

	private static List<Toast> shown(boolean editing) {
		long now = Util.getMillis();
		TOASTS.removeIf(t -> now - t.at > life());
		if (!TOASTS.isEmpty() || !editing) return new ArrayList<>(TOASTS);
		// placing it in the editor needs something to see
		return List.of(new Toast(Kind.SERVER, L.ui("hud.notifications_sample", "Shortcut saved: Grief #1"), now - IN),
				new Toast(Kind.CAPTURE, L.ui("hud.notifications_sample2", "Replay saved"), now - IN));
	}

	private static int toastHeight(Minecraft mc, Toast t) {
		return Math.max(20, 8 + mc.font.split(Component.literal(t.text), WIDTH - 26).size() * 10);
	}

	/** Each message's height, worked out once a tick with the layout and not again on every frame. */
	private static int[] heights(Minecraft mc, List<Toast> toasts) {
		int[] heights = new int[toasts.size()];
		for (int i = 0; i < heights.length; i++) heights[i] = toastHeight(mc, toasts.get(i));
		return heights;
	}

	/** The HUD element: toasts stacked, the newest nearest the screen edge the element sits by. */
	public static ItemHud.Custom element(boolean editing) {
		Minecraft mc = Minecraft.getInstance();
		List<Toast> toasts = shown(editing);
		if (toasts.isEmpty()) return null;
		int[] heights = heights(mc, toasts);
		int total = 0;
		for (int h : heights) total += h + 3;
		int full = total - 3;
		return new ItemHud.Custom() {
			@Override
			public int width() {
				return WIDTH;
			}

			@Override
			public int height() {
				return full;
			}

			@Override
			public void draw(GuiGraphics g, int x, int y, boolean background) {
				long now = Util.getMillis(), life = editing ? Long.MAX_VALUE : life();
				boolean right = x + WIDTH / 2 > g.guiWidth() / 2;
				int ty = y;
				for (int i = 0; i < heights.length; i++) {
					Toast t = toasts.get(i);
					int h = heights[i];
					long age = now - t.at;
					float in = Math.min(1, age / (float) IN), out = editing ? 1 : Math.min(1, (life - age) / (float) OUT);
					float shown = Math.max(0, Math.min(in, out));
					float eased = 1 - (1 - shown) * (1 - shown);
					// slides in from the side of the screen it sits on
					int dx = Math.round((1 - eased) * 10) * (right ? 1 : -1);
					float before = Draw.fade;
					Draw.fade = before * eased;
					Draw.menuPanel(g, x + dx, ty, x + dx + WIDTH, ty + h);
					Draw.icon(g, t.kind.icon, x + dx + 7, ty + (h - 10) / 2, 10, ConfigManager.THEME.accent());
					Draw.wrapped(g, t.text, x + dx + 22, ty + 6, WIDTH - 26, ConfigManager.THEME.light() ? 0xFF161827 : 0xFFFFFFFF);
					Draw.fade = before;
					ty += h + 3;
				}
			}
		};
	}
}
