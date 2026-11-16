package dev.aether.util;

import dev.aether.mixin.AbstractContainerScreenAccessor;
import dev.aether.mixin.AnvilScreenAccessor;
import dev.aether.module.ModuleManager;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;

/**
 * Colour and style buttons above the anvil: a click writes the code ({@code &c}, {@code &l}...) into the name, and a
 * line shows how the name will look. The anvil itself sends plain text, so the colours appear only where the server
 * turns such codes into colours; a plain server keeps them as typed.
 */
public final class AnvilColors {
	private static final String[][] STYLES = {{"B", "l"}, {"I", "o"}, {"U", "n"}, {"S", "m"}, {"?", "k"}, {"R", "r"}};
	private static final int CELL = 8;

	private AnvilColors() {
	}

	public static void init() {
		ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
			if (!(screen instanceof AnvilScreen anvil)) return;
			ScreenEvents.afterRender(screen).register((s, g, mouseX, mouseY, delta) -> {
				if (ModuleManager.ITEM_EDITOR.anvilColors()) draw(anvil, g, mouseX, mouseY);
			});
			ScreenMouseEvents.allowMouseClick(screen).register((s, event) -> !ModuleManager.ITEM_EDITOR.anvilColors() || !click(anvil, event.x(), event.y()));
		});
	}

	private static int left(AnvilScreen anvil) {
		return ((AbstractContainerScreenAccessor) anvil).aether$left();
	}

	private static int top(AnvilScreen anvil) {
		return ((AbstractContainerScreenAccessor) anvil).aether$top() - 15;
	}

	private static void draw(AnvilScreen anvil, GuiGraphics g, int mouseX, int mouseY) {
		int x = left(anvil), y = top(anvil);
		g.fill(x - 1, y - 1, x + 22 * CELL + 1, y + 13, 0xE0101018);
		for (int i = 0; i < 16; i++) {
			int cx = x + i * CELL;
			g.fill(cx + 1, y + 1, cx + CELL, y + 12, 0xFF000000 | ChatFormatting.getById(i).getColor());
			if (mouseX >= cx && mouseX < cx + CELL && mouseY >= y && mouseY < y + 12) g.renderOutline(cx, y, CELL + 1, 13, 0xFFFFFFFF);
		}
		var font = net.minecraft.client.Minecraft.getInstance().font;
		for (int i = 0; i < STYLES.length; i++) {
			int cx = x + (16 + i) * CELL;
			boolean hover = mouseX >= cx && mouseX < cx + CELL && mouseY >= y && mouseY < y + 12;
			g.drawString(font, STYLES[i][0], cx + 2, y + 2, hover ? 0xFFFFFFFF : 0xFFA0A0B0, false);
		}
		// how it will read, once there is a code in it
		EditBox name = ((AnvilScreenAccessor) anvil).aether$name();
		if (name != null && name.getValue().indexOf('&') >= 0) {
			var preview = ColorText.parse(name.getValue());
			// beside the name box, where there is always room
			int px = x + ((AbstractContainerScreenAccessor) anvil).aether$width() + 6, py = y + 15 + 22;
			g.fill(px - 3, py - 3, px + font.width(preview) + 3, py + 11, 0xE0101018);
			g.drawString(font, preview, px, py, 0xFFFFFFFF, true);
		}
	}

	private static boolean click(AnvilScreen anvil, double mx, double my) {
		int x = left(anvil), y = top(anvil);
		if (my < y || my >= y + 12 || mx < x || mx >= x + 22 * CELL) return false;
		EditBox name = ((AnvilScreenAccessor) anvil).aether$name();
		if (name == null || !anvil.getMenu().getSlot(0).hasItem()) return true;
		int i = (int) ((mx - x) / CELL);
		name.insertText("&" + (i < 16 ? String.valueOf(ChatFormatting.getById(i).getChar()) : STYLES[i - 16][1]));
		anvil.setFocused(name);
		name.setFocused(true);
		return true;
	}
}
