package dev.aether.util;

import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/** Camera matrices of the last extracted frame, to place HUD drawings over world positions. */
public final class Projection {
	private static final Matrix4f VIEW = new Matrix4f();
	private static final Matrix4f PROJECTION = new Matrix4f();
	private static Vec3 camera = Vec3.ZERO;

	private Projection() {
	}

	public static void capture(net.fabricmc.fabric.api.client.rendering.v1.world.WorldExtractionContext context) {
		VIEW.set(context.viewMatrix());
		PROJECTION.set(context.cullProjectionMatrix());
		camera = context.camera().position();
	}

	public static Vec3 camera() {
		return camera;
	}

	/**
	 * GUI coordinates of a world point, or null when it is behind the camera. The third value is how many GUI
	 * units one block is at that distance.
	 */
	public static float[] toScreen(Vec3 world, int guiWidth, int guiHeight) {
		Vec3 rel = world.subtract(camera);
		Vector4f clip = new Vector4f((float) rel.x, (float) rel.y, (float) rel.z, 1f);
		VIEW.transform(clip);
		PROJECTION.transform(clip);
		if (clip.w <= 0.05f) return null;
		return new float[]{(clip.x / clip.w * 0.5f + 0.5f) * guiWidth, (1 - (clip.y / clip.w * 0.5f + 0.5f)) * guiHeight, PROJECTION.m11() * 0.5f * guiHeight / clip.w};
	}
}
