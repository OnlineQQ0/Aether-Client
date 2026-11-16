package dev.aether.util;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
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

import java.util.OptionalDouble;
import java.util.OptionalInt;

/**
 * Pictures on the sky: a sphere around the camera that an equirectangular picture is wrapped onto, and a flat
 * square for glows. Both are added onto what is already there (light on black), the way the game draws its sun.
 */
public final class SkyDome {
	private static final int SLICES = 48, STACKS = 24;
	private static final float RADIUS = 100;
	private static GpuBuffer sphere, quad;
	private static int sphereIndices;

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

	/** The picture wrapped around the whole sky, oriented by the pose, tinted and dimmed by the colour. */
	public static void dome(PoseStack pose, Identifier texture, float r, float g, float b, float alpha) {
		if (alpha <= 0.004f) return;
		if (sphere == null) build();
		Matrix4fStack view = RenderSystem.getModelViewStack();
		view.pushMatrix();
		view.mul(pose.last().pose());
		draw(view, texture, sphere, sphereIndices, r, g, b, alpha);
		view.popMatrix();
	}

	/** A square glow straight "up" in the pose (where the game puts the sun and the moon), half-size in sky units. */
	public static void glow(PoseStack pose, Identifier texture, float size, float r, float g, float b, float alpha) {
		if (alpha <= 0.004f) return;
		if (sphere == null) build();
		Matrix4fStack view = RenderSystem.getModelViewStack();
		view.pushMatrix();
		view.mul(pose.last().pose());
		view.translate(0, RADIUS, 0);
		view.scale(size, 1, size);
		draw(view, texture, quad, 6, r, g, b, alpha);
		view.popMatrix();
	}

	private static void draw(Matrix4f view, Identifier texture, GpuBuffer vertices, int indices, float r, float g, float b, float alpha) {
		Minecraft mc = Minecraft.getInstance();
		AbstractTexture tex = mc.getTextureManager().getTexture(texture);
		GpuBufferSlice transform = RenderSystem.getDynamicUniforms().writeTransform(view, new Vector4f(r, g, b, alpha), new Vector3f(), new Matrix4f());
		GpuTextureView color = mc.getMainRenderTarget().getColorTextureView(), depth = mc.getMainRenderTarget().getDepthTextureView();
		RenderSystem.AutoStorageIndexBuffer quads = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
		GpuBuffer index = quads.getBuffer(indices);
		try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "Aether sky", color, OptionalInt.empty(), depth, OptionalDouble.empty())) {
			pass.setPipeline(RenderPipelines.CELESTIAL);
			RenderSystem.bindDefaultUniforms(pass);
			pass.setUniform("DynamicTransforms", transform);
			pass.bindTexture("Sampler0", tex.getTextureView(), tex.getSampler());
			pass.setVertexBuffer(0, vertices);
			pass.setIndexBuffer(index, quads.type());
			pass.drawIndexed(0, 0, indices, 1);
		}
	}
}
