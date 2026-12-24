package dev.aether.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.render.state.GuiItemRenderState;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3x2f;

/**
 * An item the way the game draws it in a slot, with its model worked out once. The game does that on every frame for
 * every icon; what the HUD and the name tags show changes at most with the ticks. Not to be kept over a resource reload.
 */
public final class ItemIcon {
	private final String name;
	private final TrackingItemStackRenderState model = new TrackingItemStackRenderState();

	public ItemIcon(ItemStack stack) {
		Minecraft mc = Minecraft.getInstance();
		name = stack.getItem().getDescriptionId();
		mc.getItemModelResolver().updateForTopItem(model, stack, ItemDisplayContext.GUI, mc.level, mc.player, 0);
	}

	public void draw(GuiGraphics g, int x, int y) {
		g.guiRenderState.submitItem(new GuiItemRenderState(name, new Matrix3x2f(g.pose()), model, x, y, g.scissorStack.peek()));
	}
}
