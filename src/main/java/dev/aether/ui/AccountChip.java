package dev.aether.ui;

import dev.aether.AetherClient;
import dev.aether.config.ConfigManager;
import dev.aether.config.Theme;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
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
			ScreenEvents.afterRender(screen).register((s, g, mouseX, mouseY, delta) -> draw(mc, g, s.width, mouseX, mouseY));
			ScreenMouseEvents.allowMouseClick(screen).register((s, click) -> {
				if (!SWITCHER || !inside(mc, s.width, click.x(), click.y())) return true;
				openSwitcher(mc, s);
				return false;
			});
		});
	}

	private static void draw(Minecraft mc, GuiGraphics g, int screenWidth, int mouseX, int mouseY) {
		Theme t = ConfigManager.THEME;
		Draw.pixelScale = (float) mc.getWindow().getGuiScale();
		Draw.fade = 1;
		String nick = mc.getUser().getName();
		int x2 = screenWidth - MARGIN, x1 = x2 - width(nick), y1 = MARGIN, y2 = y1 + HEIGHT;
		boolean hover = SWITCHER && mouseX >= x1 && mouseX < x2 && mouseY >= y1 && mouseY < y2;
		int dark = Draw.mix(0xFF000000, t.bg() | 0xFF000000, 0.6f);
		Draw.round(g, x1, y1, x2, y2, HEIGHT / 2, Draw.withAlpha(hover ? Draw.mix(dark, t.accent(), 0.18f) : dark, hover ? 0xE0 : 0xC8));
		PlayerFaceRenderer.draw(g, mc.getSkinManager().createLookup(mc.getGameProfile(), false).get(), x1 + 4, y1 + 3, HEIGHT - 6);
		Draw.crisp(g, nick, FONT, x1 + HEIGHT + 2, y1 + HEIGHT / 2f - EM * 0.62f, EM, t.text());
	}

	private static int width(String nick) {
		return Math.round(Draw.crispWidth(nick, FONT, EM)) + HEIGHT + 9;
	}

	private static boolean inside(Minecraft mc, int screenWidth, double x, double y) {
		int x2 = screenWidth - MARGIN, x1 = x2 - width(mc.getUser().getName());
		return x >= x1 && x < x2 && y >= MARGIN && y < MARGIN + HEIGHT;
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
