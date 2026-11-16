package dev.aether.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** A shulker box's (or any filled container's) contents as a grid of slots inside its tooltip. */
public final class ContainerTooltip implements ClientTooltipComponent {
	private static final int COLUMNS = 9, SLOT = 18, PAD = 3;

	/** Slots in order (empty ones included) and the panel tint, 0 for none. */
	public record Data(List<ItemStack> items, int tint) implements TooltipComponent {
	}

	private final Data data;
	private final int rows;

	public ContainerTooltip(Data data) {
		this.data = data;
		this.rows = Math.max(3, (data.items.size() + COLUMNS - 1) / COLUMNS);
	}

	@Override
	public int getHeight(Font font) {
		return rows * SLOT + PAD * 2 + 3;
	}

	@Override
	public int getWidth(Font font) {
		return COLUMNS * SLOT + PAD * 2;
	}

	@Override
	public void renderImage(Font font, int x, int y, int w, int h, GuiGraphics g) {
		Draw.pixelScale = (float) Minecraft.getInstance().getWindow().getGuiScale();
		Draw.fade = 1;
		int bw = getWidth(font), bh = rows * SLOT + PAD * 2;
		int tint = data.tint == 0 ? 0x70000000 : 0x70000000 | data.tint & 0xFFFFFF;
		Draw.round(g, x, y, x + bw, y + bh, 3, tint);
		for (int i = 0; i < rows * COLUMNS; i++) {
			int sx = x + PAD + i % COLUMNS * SLOT, sy = y + PAD + i / COLUMNS * SLOT;
			Draw.round(g, sx, sy, sx + SLOT - 1, sy + SLOT - 1, 2, 0x50000000);
			if (i >= data.items.size() || data.items.get(i).isEmpty()) continue;
			g.renderItem(data.items.get(i), sx, sy);
			g.renderItemDecorations(font, data.items.get(i), sx, sy);
		}
	}
}
