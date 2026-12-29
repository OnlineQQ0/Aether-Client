package dev.aether.util;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import java.util.OptionalInt;

/**
 * Full-screen passes over the picture of the world, for Motion Blur (before the hand is drawn) and Color Grading (after
 * it). A pass can't write into the picture it reads, so there is one more texture of the screen's size, which both use.
 * <p>
 * With both on nothing is copied: the blurred picture stays in that texture, the hand is drawn there too, and the
 * grading brings everything back.
 */
public final class WorldPicture {
	private static final String INPUT = "InSampler", DEPTH = "DepthSampler";

	private static RenderTarget spare;
	/** The picture is in the spare texture, and what the game draws goes there. */
	private static boolean away;

	private WorldPicture() {
	}

	/** A pass with the shader {@code post/<name>}, which reads the picture and one block of values. */
	public static RenderPipeline pipeline(String name, String values, boolean depth) {
		RenderPipeline.Builder builder = RenderPipeline.builder()
				.withLocation(Identifier.fromNamespaceAndPath("aether", "pipeline/" + name))
				.withVertexShader("core/screenquad")
				.withFragmentShader(Identifier.fromNamespaceAndPath("aether", "post/" + name))
				.withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES)
				.withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
				.withDepthWrite(false)
				.withSampler(INPUT)
				.withUniform(values, UniformType.UNIFORM_BUFFER);
		if (depth) builder.withSampler(DEPTH);
		return builder.build();
	}

	public static GpuBuffer values(String label, int size) {
		return RenderSystem.getDevice().createBuffer(() -> label, GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, size);
	}

	/** Changes the world before the hand is drawn; {@code gradedLater} leaves the picture where the grading takes it from. */
	public static void change(RenderPipeline pipeline, String name, GpuBuffer values, boolean gradedLater) {
		RenderTarget screen = screen();
		pass(pipeline, name, values, screen.getColorTextureView(), screen.getDepthTextureView(), spare.getColorTextureView());
		if (gradedLater) {
			away = true;
			RenderSystem.outputColorTextureOverride = spare.getColorTextureView();
			return;
		}
		copy(spare, screen);
	}

	/** Changes the whole picture, the hand included. */
	public static void grade(RenderPipeline pipeline, String name, GpuBuffer values) {
		RenderTarget screen = screen();
		if (away) RenderSystem.outputColorTextureOverride = null;
		else copy(screen, spare);
		away = false;
		pass(pipeline, name, values, spare.getColorTextureView(), null, screen.getColorTextureView());
	}

	public static void release() {
		if (spare != null) spare.destroyBuffers();
		spare = null;
	}

	private static RenderTarget screen() {
		RenderTarget screen = Minecraft.getInstance().getMainRenderTarget();
		if (spare == null) spare = new TextureTarget("Aether world picture", screen.width, screen.height, false);
		else if (spare.width != screen.width || spare.height != screen.height) spare.resize(screen.width, screen.height);
		return screen;
	}

	private static void copy(RenderTarget from, RenderTarget to) {
		RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(from.getColorTexture(), to.getColorTexture(), 0, 0, 0, 0, 0, from.width, from.height);
	}

	private static void pass(RenderPipeline pipeline, String name, GpuBuffer values, GpuTextureView from, GpuTextureView depth, GpuTextureView to) {
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		try (RenderPass pass = encoder.createRenderPass(() -> name, to, OptionalInt.empty())) {
			pass.setPipeline(pipeline);
			pass.setUniform(name, values);
			pass.bindTexture(INPUT, from, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
			if (depth != null) pass.bindTexture(DEPTH, depth, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
			pass.draw(0, 3);
		}
	}
}
