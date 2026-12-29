package dev.aether.ui;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.fabric.api.client.rendering.v1.SpecialGuiElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.gui.render.state.pip.PictureInPictureRenderState;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;

/**
 * An item larger than in a slot. The game draws items into a shared picture at the size of a slot, and stretching that
 * blurs them; here the model is drawn anew at its real size, once, and on every frame only while it has a glint.
 */
public final class ItemPicture {
	/** Room around the item: models of weapons reach past its square. */
	private static final int MARGIN = 2;
	private static final int TEXELS = 16;

	private ItemPicture() {
	}

	public static void register() {
		SpecialGuiElementRegistry.register(context -> new Renderer(context.vertexConsumers()));
	}

	/** Draws the item around a point. The size is taken to a whole number of screen pixels for each pixel of the item. */
	public static void draw(GuiGraphics g, TrackingItemStackRenderState model, int cx, int cy, int size) {
		int gui = Minecraft.getInstance().getWindow().getGuiScale();
		float real = size * gui < 2 * TEXELS ? size : (float) Math.round((float) size * gui / TEXELS) * TEXELS / gui;
		int half = size / 2 + MARGIN;
		g.guiRenderState.submitPicturesInPictureState(new State(model, cx - half, cy - half, cx + half, cy + half, real, g.scissorStack.peek()));
	}

	private record State(TrackingItemStackRenderState model, int x0, int y0, int x1, int y1, float scale, ScreenRectangle scissorArea) implements PictureInPictureRenderState {
		@Override
		public ScreenRectangle bounds() {
			return PictureInPictureRenderState.getBounds(x0, y0, x1, y1, scissorArea);
		}
	}

	private static final class Renderer extends PictureInPictureRenderer<State> {
		private Object drawn;
		private float drawnScale;

		Renderer(MultiBufferSource.BufferSource buffers) {
			super(buffers);
		}

		@Override
		public Class<State> getRenderStateClass() {
			return State.class;
		}

		@Override
		protected void renderToTexture(State state, PoseStack pose) {
			pose.scale(1, -1, -1);
			var renderer = Minecraft.getInstance().gameRenderer;
			renderer.getLighting().setupFor(state.model.usesBlockLight() ? Lighting.Entry.ITEMS_3D : Lighting.Entry.ITEMS_FLAT);
			var features = renderer.getFeatureRenderDispatcher();
			state.model.submit(pose, features.getSubmitNodeStorage(), 0xF000F0, OverlayTexture.NO_OVERLAY, 0);
			features.renderAllFeatures();
			drawn = state.model.getModelIdentity();
			drawnScale = state.scale;
		}

		@Override
		protected boolean textureIsReadyToBlit(State state) {
			return !state.model.isAnimated() && drawnScale == state.scale && state.model.getModelIdentity().equals(drawn);
		}

		@Override
		protected float getTranslateY(int height, int guiScale) {
			return height / 2f;
		}

		@Override
		protected String getTextureLabel() {
			return "large item";
		}
	}
}
