package dev.aether.ui;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import dev.aether.util.EcoMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.state.BlitRenderState;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import org.joml.Matrix3x2f;

/**
 * The way from the loading screen into the world: the screen is gone the moment the game closes it, but the last picture
 * of it stays over the first frames and fades. It is a picture and not a screen, so the player already moves.
 */
public final class WorldEntry {
	private static final float SECONDS = 0.45f, LONGEST_FRAME = 0.05f;
	private static final RenderPipeline PIPELINE = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.GUI_TEXTURED_SNIPPET)
		.withLocation(Identifier.fromNamespaceAndPath("aether", "pipeline/last_look"))
		.withFragmentShader(Identifier.fromNamespaceAndPath("aether", "core/last_look"))
		.build());

	private static GpuTexture picture;
	private static GpuTextureView view;
	private static float age;
	private static long lastFrame;

	private WorldEntry() {
	}

	/** Makes the pipeline known before the game compiles its shaders, or the first fade would wait for it. */
	public static void prepare() {
	}

	/** The loading screen is about to close: the last frame, still in the game's own target, is all there is to keep. */
	public static void begin() {
		end();
		RenderTarget frame = Minecraft.getInstance().getMainRenderTarget();
		if (EcoMode.active() || Minecraft.getInstance().getWindow().isMinimized() || frame.getColorTexture() == null) return;
		picture = RenderSystem.getDevice().createTexture("Aether last look", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, TextureFormat.RGBA8, frame.width, frame.height, 1, 1);
		view = RenderSystem.getDevice().createTextureView(picture);
		RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(frame.getColorTexture(), picture, 0, 0, 0, 0, 0, frame.width, frame.height);
		age = 0;
		lastFrame = 0;
	}

	/** On every frame, over the HUD. The first frames of a world are long, so the clock takes at most a part of each. */
	public static void render(GuiGraphics g) {
		if (picture == null) return;
		Minecraft mc = Minecraft.getInstance();
		long now = System.nanoTime();
		if (lastFrame != 0) age += Math.min(LONGEST_FRAME, (now - lastFrame) / 1e9f);
		lastFrame = now;
		if (age >= SECONDS || mc.level == null || mc.screen != null || mc.getOverlay() != null) {
			end();
			return;
		}
		float left = 1 - age / SECONDS;
		g.nextStratum();
		// a frame lies upside down in its texture
		g.guiRenderState.submitGuiElement(new BlitRenderState(PIPELINE, TextureSetup.singleTexture(view, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR)),
			new Matrix3x2f(), 0, 0, g.guiWidth(), g.guiHeight(), 0, 1, 1, 0, ARGB.white(left * left * left), null));
	}

	private static void end() {
		if (picture == null) return;
		view.close();
		picture.close();
		view = null;
		picture = null;
	}
}
