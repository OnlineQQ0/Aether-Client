package dev.aether.ui;

import dev.aether.config.ConfigManager;
import dev.aether.config.Theme;
import dev.aether.module.ModuleManager;
import dev.aether.modules.ItemWindows;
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
		return ModuleManager.TITLE_MENU != null && ModuleManager.TITLE_MENU.stylesWidgets() || ItemWindows.shown();
	}

	private static void begin(float alpha) {
		Draw.pixelScale = (float) Minecraft.getInstance().getWindow().getGuiScale();
		Draw.fade = alpha;
	}

	private static void end() {
		Draw.fade = 1;
	}

	/** A game button as one of the client's plates; the button itself keys its hover animation. */
	public static void button(GuiGraphics g, Object button, int x, int y, int w, int h, boolean active, boolean hovered, float alpha) {
		begin(alpha);
		if (active) Draw.glassPlate(g, x, y, x + w, y + h, Draw.eased(button, hovered), Draw.withAlpha(Draw.mix(t().inset(), t().card(), 0.5f), 0xD8));
		else Draw.round(g, x, y, x + w, y + h, 2, Draw.withAlpha(t().inset(), 0x90));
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

	/** A game text field as a plate that brightens while it has the focus. */
	public static void textField(GuiGraphics g, Object field, int x, int y, int w, int h, boolean active, boolean focused) {
		begin(1);
		if (t().light() && ItemWindows.shown()) Draw.round(g, x, y, x + w, y + h, 3, WindowSkin.cell());
		else Draw.glassPlate(g, x, y, x + w, y + h, Draw.eased(field, focused), Draw.withAlpha(t().inset(), active ? 0xE8 : 0xA0));
		end();
	}

	/** The label in the client's font (children keep their own colors and styles). */
	public static Component label(Component message) {
		Component label = Component.empty().withStyle(Draw.UI).append(message);
		if (!t().light()) return label;
		int color = t().text() & 0xFFFFFF;
		return Component.empty().withStyle(s -> s.withColor(color).withoutShadow()).append(label);
	}
}
