package dev.aether.util;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/**
 * Pictures on the sky: a sphere around the camera that an equirectangular picture is wrapped onto, and a flat
 * square for glows. Both are added onto what is already there (light on black), the way the game draws its sun.
 */
public final class SkyDome {
	private static final int SLICES = 48, STACKS = 24;
	private static final float RADIUS = 100;
	private static GpuBuffer sphere, quad, bow;
	private static int sphereIndices, bowIndices;
	private static float bowTilt = Float.NaN;

	private SkyDome() {
	}

	private static void build() {
		// v = 0 is straight up; u runs once around
		try (ByteBufferBuilder bytes = ByteBufferBuilder.exactlySized(DefaultVertexFormat.POSITION_TEX.getVertexSize() * SLICES * STACKS * 4)) {
			BufferBuilder b = new BufferBuilder(bytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
			for (int i = 0; i < STACKS; i++) {
				for (int j = 0; j < SLICES; j++) {
					float u0 = j / (float) SLICES, u1 = (j + 1) / (float) SLICES, v0 = i / (float) STACKS, v1 = (i + 1) / (float) STACKS;
					point(b, u0, v0);
					point(b, u0, v1);
					point(b, u1, v1);
					point(b, u1, v0);
				}
			}
			try (MeshData mesh = b.buildOrThrow()) {
				sphereIndices = mesh.drawState().indexCount();
				sphere = RenderSystem.getDevice().createBuffer(() -> "Aether sky dome", GpuBuffer.USAGE_VERTEX, mesh.vertexBuffer());
			}
		}
		try (ByteBufferBuilder bytes = ByteBufferBuilder.exactlySized(DefaultVertexFormat.POSITION_TEX.getVertexSize() * 4)) {
			BufferBuilder b = new BufferBuilder(bytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
			b.addVertex(-1, 0, -1).setUv(0, 0);
			b.addVertex(1, 0, -1).setUv(1, 0);
			b.addVertex(1, 0, 1).setUv(1, 1);
			b.addVertex(-1, 0, 1).setUv(0, 1);
			try (MeshData mesh = b.buildOrThrow()) {
				quad = RenderSystem.getDevice().createBuffer(() -> "Aether sky glow", GpuBuffer.USAGE_VERTEX, mesh.vertexBuffer());
			}
		}
	}

	private static void point(BufferBuilder b, float u, float v) {
		double lon = u * Math.PI * 2, lat = v * Math.PI;
		b.addVertex((float) (Math.sin(lat) * Math.cos(lon)) * RADIUS, (float) Math.cos(lat) * RADIUS, (float) (Math.sin(lat) * Math.sin(lon)) * RADIUS).setUv(u, v);
	}

	/** One picture waiting for the pass that draws them all. */
	private record Picture(RenderPipeline pipeline, AbstractTexture texture, GpuBufferSlice transform, GpuBuffer vertices, int first, int indices) {
	}

	/** Light alone would only wash a bright sky out: the bow also covers a part of what is behind it. */
	private static final RenderPipeline BOW = RenderPipeline.builder(RenderPipelines.MATRICES_PROJECTION_SNIPPET)
		.withLocation(Identifier.fromNamespaceAndPath("aether", "pipeline/rainbow"))
		.withVertexShader("core/position_tex")
		.withFragmentShader("core/position_tex")
		.withSampler("Sampler0")
		.withBlend(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA)
		.withDepthWrite(false)
		.withVertexFormat(DefaultVertexFormat.POSITION_TEX, VertexFormat.Mode.QUADS)
		.build();

	private static final List<Picture> PICTURES = new ArrayList<>();

	/** The picture wrapped around the whole sky, oriented by the pose, tinted and dimmed by the colour. */
	public static void dome(PoseStack pose, Identifier texture, float r, float g, float b, float alpha) {
		dome(pose, texture, 0, 1, r, g, b, alpha);
	}

	/**
	 * Only the belt of the sky between two heights of the picture (0 straight up, 1 straight down): where a picture is
	 * black it adds nothing, but the video card would still go over every pixel of it.
	 */
	public static void dome(PoseStack pose, Identifier texture, float from, float to, float r, float g, float b, float alpha) {
		if (alpha <= 0.004f) return;
		if (sphere == null) build();
		int first = (int) Math.floor(from * STACKS), last = (int) Math.ceil(to * STACKS), ring = sphereIndices / STACKS;
		Matrix4fStack view = RenderSystem.getModelViewStack();
		view.pushMatrix();
		view.mul(pose.last().pose());
		add(RenderPipelines.CELESTIAL, view, texture, sphere, first * ring, (last - first) * ring, r, g, b, alpha);
		view.popMatrix();
	}

	/** A square glow straight "up" in the pose (where the game puts the sun and the moon), half-size in sky units. */
	public static void glow(PoseStack pose, Identifier texture, float size, float r, float g, float b, float alpha) {
		glow(pose, texture, size, size, r, g, b, alpha);
	}

	/** The same with a length (along the pose's x) and a width. */
	public static void glow(PoseStack pose, Identifier texture, float length, float width, float r, float g, float b, float alpha) {
		if (alpha <= 0.004f) return;
		if (sphere == null) build();
		Matrix4fStack view = RenderSystem.getModelViewStack();
		view.pushMatrix();
		view.mul(pose.last().pose());
		view.translate(0, RADIUS, 0);
		view.scale(length, 1, width);
		add(RenderPipelines.CELESTIAL, view, texture, quad, 0, 6, r, g, b, alpha);
		view.popMatrix();
	}

	/**
	 * A band of the sky around the pose's "up", between two angles from it: the bow around the point opposite the sun.
	 * It fades out toward the horizon, and which part of it that is depends on how far the pose is tilted. That is kept
	 * in the mesh, so it's made anew when the tilt has changed by half a degree.
	 */
	public static void bow(PoseStack pose, Identifier texture, float tilt, float inner, float outer, float alpha) {
		if (alpha <= 0.004f) return;
		if (sphere == null) build();
		if (!(Math.abs(tilt - bowTilt) <= 0.009f)) buildBow(tilt, inner, outer);
		if (bowIndices == 0) return;
		Matrix4fStack view = RenderSystem.getModelViewStack();
		view.pushMatrix();
		view.mul(pose.last().pose());
		add(BOW, view, texture, bow, 0, bowIndices, alpha, alpha, alpha, alpha);
		view.popMatrix();
	}

	private static void buildBow(float tilt, float inner, float outer) {
		bowTilt = tilt;
		bowIndices = 0;
		int pieces = 96;
		try (ByteBufferBuilder bytes = ByteBufferBuilder.exactlySized(DefaultVertexFormat.POSITION_TEX.getVertexSize() * pieces * 4)) {
			BufferBuilder b = new BufferBuilder(bytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
			for (int i = 0; i < pieces; i++) {
				float from = (float) (Math.PI * 2 * i / pieces), to = (float) (Math.PI * 2 * (i + 1) / pieces);
				float shownFrom = shown(from, tilt, outer), shownTo = shown(to, tilt, outer);
				if (shownFrom <= 0 && shownTo <= 0) continue;
				bowPoint(b, from, inner, 0, shownFrom);
				bowPoint(b, from, outer, 1, shownFrom);
				bowPoint(b, to, outer, 1, shownTo);
				bowPoint(b, to, inner, 0, shownTo);
			}
			MeshData mesh = b.build();
			if (mesh == null) return;
			try (mesh) {
				bowIndices = mesh.drawState().indexCount();
				if (bow != null) bow.close();
				bow = RenderSystem.getDevice().createBuffer(() -> "Aether rainbow", GpuBuffer.USAGE_VERTEX, mesh.vertexBuffer());
			}
		}
	}

	/** 0 at the horizon, 1 from twelve degrees over it on. */
	private static float shown(float around, float tilt, float angle) {
		double height = Math.cos(angle) * Math.cos(tilt) - Math.sin(angle) * Math.sin(around) * Math.sin(tilt);
		float t = (float) Math.max(0, Math.min(1, Math.toDegrees(Math.asin(height)) / 12));
		return t * t * (3 - 2 * t);
	}

	private static void bowPoint(BufferBuilder b, float around, float angle, float u, float shown) {
		// kept off the picture's edges, where the filter would mix in the opposite one
		b.addVertex((float) (Math.sin(angle) * Math.cos(around)) * RADIUS, (float) Math.cos(angle) * RADIUS, (float) (Math.sin(angle) * Math.sin(around)) * RADIUS).setUv(u * 0.99f + 0.005f, shown * 0.95f + 0.025f);
	}

	private static void add(RenderPipeline pipeline, Matrix4f view, Identifier texture, GpuBuffer vertices, int first, int indices, float r, float g, float b, float alpha) {
		AbstractTexture picture = Minecraft.getInstance().getTextureManager().getTexture(texture);
		PICTURES.add(new Picture(pipeline, picture, RenderSystem.getDynamicUniforms().writeTransform(view, new Vector4f(r, g, b, alpha), new Vector3f(), new Matrix4f()), vertices, first, indices));
	}

	/** Draws everything added since the last time, in one pass. */
	public static void draw() {
		if (PICTURES.isEmpty()) return;
		Minecraft mc = Minecraft.getInstance();
		GpuTextureView color = mc.getMainRenderTarget().getColorTextureView(), depth = mc.getMainRenderTarget().getDepthTextureView();
		RenderSystem.AutoStorageIndexBuffer quads = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
		GpuBuffer index = quads.getBuffer(sphereIndices);
		try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "Aether sky", color, OptionalInt.empty(), depth, OptionalDouble.empty())) {
			RenderSystem.bindDefaultUniforms(pass);
			pass.setIndexBuffer(index, quads.type());
			for (Picture picture : PICTURES) {
				pass.setPipeline(picture.pipeline);
				pass.setUniform("DynamicTransforms", picture.transform);
				pass.bindTexture("Sampler0", picture.texture.getTextureView(), picture.texture.getSampler());
				pass.setVertexBuffer(0, picture.vertices);
				pass.drawIndexed(0, picture.first, picture.indices, 1);
			}
		}
		PICTURES.clear();
	}
}
