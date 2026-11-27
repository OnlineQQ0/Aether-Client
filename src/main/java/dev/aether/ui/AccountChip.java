package dev.aether.ui;

import dev.aether.AetherClient;
import dev.aether.config.ConfigManager;
import dev.aether.config.Theme;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;

/**
 * The account on the multiplayer screen, a chip in the corner like the one in the main menu. It replaces the account
 * switcher's line of text, which sat in the game font right over the screen title. With the switcher installed the
 * chip opens its account list.
 */
public final class AccountChip {
	private static final String FONT = "inter_semibold.ttf";
	private static final float EM = 6.6f;
	private static final int HEIGHT = 18, MARGIN = 6;
	private static final boolean SWITCHER = FabricLoader.getInstance().isModLoaded("ias");

	private AccountChip() {
	}

	public static void register() {
		ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
			if (!(screen instanceof JoinMultiplayerScreen)) return;
			if (SWITCHER) hideSwitcherText();
			ScreenEvents.afterRender(screen).register((s, g, mouseX, mouseY, delta) -> draw(mc, g, s, mouseX, mouseY));
			ScreenMouseEvents.allowMouseClick(screen).register((s, click) -> {
				int[] at = place(mc, s);
				if (!SWITCHER || click.x() < at[0] || click.x() >= at[2] || click.y() < at[1] || click.y() >= at[3]) return true;
				openSwitcher(mc, s);
				return false;
			});
		});
	}

	private static void draw(Minecraft mc, GuiGraphics g, Screen screen, int mouseX, int mouseY) {
		Theme t = ConfigManager.THEME;
		Draw.pixelScale = (float) mc.getWindow().getGuiScale();
		Draw.fade = 1;
		String nick = mc.getUser().getName();
		int[] at = place(mc, screen);
		int x1 = at[0], y1 = at[1], x2 = at[2], y2 = at[3];
		boolean hover = SWITCHER && mouseX >= x1 && mouseX < x2 && mouseY >= y1 && mouseY < y2;
		Draw.glassPlate(g, x1, y1, x2, y2, Draw.eased("account-chip", hover), Draw.withAlpha(t.bg(), 0xC8));
		PlayerFaceRenderer.draw(g, mc.getSkinManager().createLookup(mc.getGameProfile(), false).get(), x1 + 4, y1 + 3, HEIGHT - 6);
		Draw.crisp(g, nick, FONT, x1 + HEIGHT + 2, y1 + HEIGHT / 2f - EM * 0.62f, EM, t.text());
	}

	private static int width(String nick) {
		return Math.round(Draw.crispWidth(nick, FONT, EM)) + HEIGHT + 9;
	}

	/**
	 * Where the chip goes: the top right corner, moved left past any button another mod put there (ViaFabricPlus keeps
	 * its version button in that corner).
	 */
	private static int[] place(Minecraft mc, Screen screen) {
		int width = width(mc.getUser().getName()), y1 = MARGIN, y2 = MARGIN + HEIGHT;
		int x2 = screen.width - MARGIN;
		for (int pass = 0; pass < 8; pass++) {
			int x1 = x2 - width;
			int blockedAt = Integer.MAX_VALUE;
			for (var child : screen.children()) {
				if (!(child instanceof AbstractWidget widget) || !widget.visible) continue;
				boolean across = widget.getX() < x2 && widget.getRight() > x1;
				boolean down = widget.getY() < y2 && widget.getBottom() > y1;
				if (across && down) blockedAt = Math.min(blockedAt, widget.getX());
			}
			if (blockedAt == Integer.MAX_VALUE) return new int[]{x1, y1, x2, y2};
			x2 = blockedAt - 4;
		}
		return new int[]{x2 - width, y1, x2, y2};
	}

	private static void openSwitcher(Minecraft mc, Screen parent) {
		try {
			mc.setScreen((Screen) Class.forName("ru.vidtu.ias.screen.AccountScreen").getConstructor(Screen.class).newInstance(parent));
		} catch (ReflectiveOperationException | LinkageError e) {
			AetherClient.LOG.warn("Account switcher screen did not open", e);
		}
	}

	/** Turns off the switcher's own text on this screen; the chip shows the same nick. Only in memory, not its config. */
	private static void hideSwitcherText() {
		try {
			Class.forName("ru.vidtu.ias.config.IASConfig").getField("serversText").setBoolean(null, false);
		} catch (ReflectiveOperationException | LinkageError e) {
			AetherClient.LOG.warn("Account switcher text left as is: its settings changed", e);
		}
	}
}
