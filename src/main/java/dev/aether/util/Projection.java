package dev.aether.util;

import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** Camera matrices of the last extracted frame, to place HUD drawings over world positions. */
public final class Projection {
	private static final Matrix4f VIEW = new Matrix4f();
	private static final Matrix4f PROJECTION = new Matrix4f();
	/** Both in one: a point goes through a single matrix. */
	private static final Matrix4f COMBINED = new Matrix4f();
	private static Vec3 camera = Vec3.ZERO;

	private Projection() {
	}

	public static void capture(net.fabricmc.fabric.api.client.rendering.v1.world.WorldExtractionContext context) {
		VIEW.set(context.viewMatrix());
		PROJECTION.set(context.cullProjectionMatrix());
		PROJECTION.mul(VIEW, COMBINED);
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
		float[] at = new float[3];
		return toScreen(world.x, world.y, world.z, guiWidth, guiHeight, at) ? at : null;
	}

	/** The same into an array of the caller's; false when the point is behind the camera. */
	public static boolean toScreen(double x, double y, double z, int guiWidth, int guiHeight, float[] out) {
		Matrix4f m = COMBINED;
		float rx = (float) (x - camera.x), ry = (float) (y - camera.y), rz = (float) (z - camera.z);
		float w = m.m03() * rx + m.m13() * ry + m.m23() * rz + m.m33();
		if (w <= 0.05f) return false;
		out[0] = ((m.m00() * rx + m.m10() * ry + m.m20() * rz + m.m30()) / w * 0.5f + 0.5f) * guiWidth;
		out[1] = (0.5f - (m.m01() * rx + m.m11() * ry + m.m21() * rz + m.m31()) / w * 0.5f) * guiHeight;
		out[2] = PROJECTION.m11() * 0.5f * guiHeight / w;
		return true;
	}
}
