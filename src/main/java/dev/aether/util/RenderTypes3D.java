package dev.aether.util;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.LayeringTransform;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;

/** Line and fill render types, each in a depth tested and a see-through variant, and the one of {@link Glow}. */
public final class RenderTypes3D {
	private static final RenderPipeline LINES_PIPELINE = RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
		.withLocation(Identifier.fromNamespaceAndPath("aether", "pipeline/lines"))
		.withDepthWrite(false)
		.build();
	private static final RenderPipeline LINES_XRAY_PIPELINE = RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
		.withLocation(Identifier.fromNamespaceAndPath("aether", "pipeline/lines_xray"))
		.withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
		.withDepthWrite(false)
		.build();
	/** Only what lies behind something: the parts of a line the ordinary one leaves out, for a style of their own. */
	private static final RenderPipeline LINES_BEHIND_PIPELINE = RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
		.withLocation(Identifier.fromNamespaceAndPath("aether", "pipeline/lines_behind"))
		.withDepthTestFunction(DepthTestFunction.GREATER_DEPTH_TEST)
		.withDepthWrite(false)
		.build();
	private static final RenderPipeline FILL_PIPELINE = RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
		.withLocation(Identifier.fromNamespaceAndPath("aether", "pipeline/fill"))
		.withVertexFormat(DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS)
		.withCull(false)
		.withDepthWrite(false)
		.build();
	private static final RenderPipeline FILL_XRAY_PIPELINE = RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
		.withLocation(Identifier.fromNamespaceAndPath("aether", "pipeline/fill_xray"))
		.withVertexFormat(DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS)
		.withCull(false)
		.withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
		.withDepthWrite(false)
		.build();

	/**
	 * Soft lights: colours multiplied by their alpha beforehand, so that one draw holds light, which adds to what is behind
	 * it, and paint, which covers it. Registered, so it is compiled with the game's own instead of in the first fight.
	 */
	private static final RenderPipeline GLOW_PIPELINE = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
		.withLocation(Identifier.fromNamespaceAndPath("aether", "pipeline/glow"))
		.withVertexShader(Identifier.fromNamespaceAndPath("aether", "core/glow"))
		.withFragmentShader(Identifier.fromNamespaceAndPath("aether", "core/glow"))
		.withSampler("Sampler0")
		.withVertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR, VertexFormat.Mode.QUADS)
		.withBlend(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA)
		.withCull(false)
		.withDepthWrite(false)
		.build());

	// lines must not be depth sorted: sorting assumes quads and scrambles line segments depending on the camera angle
	public static final RenderType LINES = create("aether_lines", LINES_PIPELINE, false);
	public static final RenderType LINES_XRAY = create("aether_lines_xray", LINES_XRAY_PIPELINE, false);
	public static final RenderType LINES_BEHIND = create("aether_lines_behind", LINES_BEHIND_PIPELINE, false);
	public static final RenderType FILL = create("aether_fill", FILL_PIPELINE, true);
	public static final RenderType FILL_XRAY = create("aether_fill_xray", FILL_XRAY_PIPELINE, true);

	public static final RenderType GLOW = RenderType.create("aether_glow", RenderSetup.builder(GLOW_PIPELINE)
		.withTexture("Sampler0", Identifier.fromNamespaceAndPath("aether", "textures/effect/glow.png"))
		.setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING)
		.createRenderSetup());

	private RenderTypes3D() {
	}

	private static RenderType create(String name, RenderPipeline pipeline, boolean sort) {
		RenderSetup.RenderSetupBuilder builder = RenderSetup.builder(pipeline).setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING);
		if (sort) builder.sortOnUpload();
		return RenderType.create(name, builder.createRenderSetup());
	}

	public static RenderType lines(boolean xray) {
		return xray ? LINES_XRAY : LINES;
	}

	public static RenderType fill(boolean xray) {
		return xray ? FILL_XRAY : FILL;
	}
}
