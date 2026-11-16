package dev.aether.ui;

import dev.aether.config.ConfigManager;
import dev.aether.config.Theme;
import dev.aether.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** The game's own buttons, sliders and text fields drawn in the client's look (Main Menu module). */
public final class WidgetStyle {
	private WidgetStyle() {
	}

	private static Theme t() {
		return ConfigManager.THEME;
	}

	public static boolean on() {
		return ModuleManager.TITLE_MENU != null && ModuleManager.TITLE_MENU.stylesWidgets();
	}

	private static void begin(float alpha) {
		Draw.pixelScale = (float) Minecraft.getInstance().getWindow().getGuiScale();
		Draw.fade = alpha;
	}

	private static void end() {
		Draw.fade = 1;
	}

	public static void button(GuiGraphics g, int x, int y, int w, int h, boolean active, boolean hovered, float alpha) {
		begin(alpha);
		int r = Math.min(t().radius + 1, h / 3);
		if (!active) Draw.panel(g, x, y, x + w, y + h, r, Draw.withAlpha(t().inset(), 0x90), Draw.alpha(t().border(), 0.6f));
		else if (hovered) Draw.selection(g, x, y, x + w, y + h, r, Draw.withAlpha(t().inset(), 0xE0), 1.3f);
		else Draw.panel(g, x, y, x + w, y + h, r, Draw.withAlpha(Draw.mix(t().inset(), t().card(), 0.5f), 0xD8), t().border());
		end();
	}

	public static void sliderTrack(GuiGraphics g, int x, int y, int w, int h, boolean hovered, float alpha) {
		begin(alpha);
		int r = Math.min(t().radius + 1, h / 3);
		Draw.panel(g, x, y, x + w, y + h, r, Draw.withAlpha(t().inset(), 0xD8), hovered ? t().accent(0x90) : t().border());
		end();
	}

	public static void sliderHandle(GuiGraphics g, int x, int y, int w, int h, float alpha) {
		begin(alpha);
		Draw.round(g, x + 1, y + 2, x + w - 1, y + h - 2, 2, t().accent());
		Draw.round(g, x + w / 2 - 1, y + 5, x + w / 2 + 1, y + h - 5, 1, 0xC0FFFFFF);
		end();
	}

	public static void textField(GuiGraphics g, int x, int y, int w, int h, boolean active, boolean focused) {
		begin(1);
		int r = Math.min(t().radius, h / 3);
		Draw.panel(g, x, y, x + w, y + h, r, Draw.withAlpha(t().inset(), active ? 0xE8 : 0xA0), focused ? t().accent() : t().border());
		end();
	}

	/** The label in the client's font (children keep their own colors and styles). */
	public static Component label(Component message) {
		return Component.empty().withStyle(Draw.UI).append(message);
	}
}
