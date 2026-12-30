package dev.aether.util;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Soft lights in the world: a round one, a ring, a ribbon, and leaves. They share one small picture and one render type,
 * so all of them go out in a single draw between the entities and the water. Everything here is given in the world's coordinates.
 */
public final class Glow {
	private static final int SEGMENTS = 40;
	private static final float[] SIN = new float[SEGMENTS + 1], COS = new float[SEGMENTS + 1];
	/** Where the cross sections lie in the picture, see branding/make_glow.py: the round light takes its first quarter. */
	private static final float LIGHT_FROM = 0.5f / 256, LIGHT_TO = 63.5f / 256, LINE = 80 / 256f;
	/** The cross section of a wave: nothing at v 0, a sharp front at v 1. */
	public static final float WAVE = 112 / 256f;
	private static final float LEAVES = 128 / 256f, LEAF = 64 / 256f;
	/** Half a line is never thinner than this share of its distance, a little more than a pixel, or it would flicker. */
	private static final float THINNEST = 0.0016f;

	static {
		for (int i = 0; i <= SEGMENTS; i++) {
			SIN[i] = Mth.sin(i * Mth.TWO_PI / SEGMENTS);
			COS[i] = Mth.cos(i * Mth.TWO_PI / SEGMENTS);
		}
	}

	private static final Glow SHARED = new Glow();

	private VertexConsumer out;
	private Matrix4f view;
	private Vec3 eye = Vec3.ZERO;
	private final Vector3f right = new Vector3f(), up = new Vector3f(), at = new Vector3f();
	private final Vector3f along = new Vector3f(), side = new Vector3f(), lastSide = new Vector3f();

	private Glow() {
	}

	/** Ready to draw in this frame; good until the caller returns. */
	public static Glow in(WorldRenderContext context) {
		Glow glow = SHARED;
		Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
		glow.out = context.consumers().getBuffer(RenderTypes3D.GLOW);
		glow.view = context.matrices().last().pose();
		glow.eye = camera.position();
		glow.right.set(camera.leftVector()).negate();
		glow.up.set(camera.upVector());
		return glow;
	}

	/**
	 * A colour for what is drawn here. {@code cover} is how much of what lies behind is hidden rather than lit up: at 0 it
	 * is light alone, at 1 it is paint.
	 */
	public static int tint(int rgb, float alpha, float cover) {
		float a = Mth.clamp(alpha, 0, 1);
		return Math.round(a * cover * 255) << 24 | Math.round((rgb >> 16 & 255) * a) << 16 | Math.round((rgb >> 8 & 255) * a) << 8 | Math.round((rgb & 255) * a);
	}

	public Vec3 eye() {
		return eye;
	}

	public double distance(double x, double y, double z) {
		return Math.sqrt(eye.distanceToSqr(x, y, z));
	}

	/** A round light, lying flat on the ground or facing the camera. */
	public void light(double x, double y, double z, float radius, boolean flat, int color) {
		float cx = (float) (x - eye.x), cy = (float) (y - eye.y), cz = (float) (z - eye.z);
		float ax = flat ? radius : right.x * radius, ay = flat ? 0 : right.y * radius, az = flat ? 0 : right.z * radius;
		float bx = flat ? 0 : up.x * radius, by = flat ? 0 : up.y * radius, bz = flat ? radius : up.z * radius;
		corner(cx - ax + bx, cy - ay + by, cz - az + bz, LIGHT_FROM, 0, color);
		corner(cx - ax - bx, cy - ay - by, cz - az - bz, LIGHT_FROM, 1, color);
		corner(cx + ax - bx, cy + ay - by, cz + az - bz, LIGHT_TO, 1, color);
		corner(cx + ax + bx, cy + ay + by, cz + az + bz, LIGHT_TO, 0, color);
	}

	/** A wave with its front at {@code radius}, lying flat or facing the camera. */
	public void ring(double x, double y, double z, float radius, float width, boolean flat, int color) {
		float cx = (float) (x - eye.x), cy = (float) (y - eye.y), cz = (float) (z - eye.z);
		float inner = Math.max(0, radius - width);
		float ax = flat ? 1 : right.x, ay = flat ? 0 : right.y, az = flat ? 0 : right.z;
		float bx = flat ? 0 : up.x, by = flat ? 0 : up.y, bz = flat ? 1 : up.z;
		for (int i = 0; i < SEGMENTS; i++) {
			float x1 = ax * COS[i] + bx * SIN[i], y1 = ay * COS[i] + by * SIN[i], z1 = az * COS[i] + bz * SIN[i];
			float x2 = ax * COS[i + 1] + bx * SIN[i + 1], y2 = ay * COS[i + 1] + by * SIN[i + 1], z2 = az * COS[i + 1] + bz * SIN[i + 1];
			corner(cx + x1 * inner, cy + y1 * inner, cz + z1 * inner, WAVE, 0, color);
			corner(cx + x1 * radius, cy + y1 * radius, cz + z1 * radius, WAVE, 1, color);
			corner(cx + x2 * radius, cy + y2 * radius, cz + z2 * radius, WAVE, 1, color);
			corner(cx + x2 * inner, cy + y2 * inner, cz + z2 * inner, WAVE, 0, color);
		}
	}

	/** A leaf with its middle there: {@code a} runs from its stem to its tip, {@code b} across. */
	public void leaf(double x, double y, double z, float ax, float ay, float az, float bx, float by, float bz, int shape, int color) {
		float cx = (float) (x - eye.x), cy = (float) (y - eye.y), cz = (float) (z - eye.z), from = LEAVES + shape * LEAF + 0.5f / 256, to = from + LEAF - 1 / 256f;
		corner(cx - ax - bx, cy - ay - by, cz - az - bz, from, 1, color);
		corner(cx + ax - bx, cy + ay - by, cz + az - bz, from, 0, color);
		corner(cx + ax + bx, cy + ay + by, cz + az + bz, to, 0, color);
		corner(cx - ax + bx, cy - ay + by, cz - az + bz, to, 1, color);
	}

	/** A ribbon through points in the world (x, y, z one after another), turned to the camera all along its way. */
	public void ribbon(double[] points, float[] halfWidths, int[] colors, int count) {
		if (count < 2) return;
		lastSide.zero();
		float px = 0, py = 0, pz = 0, sx = 0, sy = 0, sz = 0;
		for (int i = 0; i < count; i++) {
			int before = Math.max(0, i - 1) * 3, after = Math.min(count - 1, i + 1) * 3;
			float x = (float) (points[i * 3] - eye.x), y = (float) (points[i * 3 + 1] - eye.y), z = (float) (points[i * 3 + 2] - eye.z);
			along.set(points[after] - points[before], points[after + 1] - points[before + 1], points[after + 2] - points[before + 2]);
			float far = Mth.sqrt(x * x + y * y + z * z), length = along.length();
			along.cross(x, y, z, side);
			float turned = side.length();
			// looking exactly along the flight there is no side to speak of: keep to the one before
			if (turned > 1e-4f * far * length) side.div(turned);
			else side.set(lastSide);
			if (side.dot(lastSide) < 0) side.negate();
			lastSide.set(side);
			float half = Math.max(halfWidths[i], far * THINNEST);
			float nx = side.x * half, ny = side.y * half, nz = side.z * half;
			if (i > 0) {
				corner(px - sx, py - sy, pz - sz, LINE, 0, colors[i - 1]);
				corner(px + sx, py + sy, pz + sz, LINE, 1, colors[i - 1]);
				corner(x + nx, y + ny, z + nz, LINE, 1, colors[i]);
				corner(x - nx, y - ny, z - nz, LINE, 0, colors[i]);
			}
			px = x;
			py = y;
			pz = z;
			sx = nx;
			sy = ny;
			sz = nz;
		}
	}

	private void corner(float x, float y, float z, float u, float v, int color) {
		view.transformPosition(x, y, z, at);
		out.addVertex(at.x, at.y, at.z).setUv(u, v).setColor(color);
	}
}
