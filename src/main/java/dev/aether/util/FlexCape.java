package dev.aether.util;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;

/**
 * A cape that bends like cloth: sixteen strips hung one under the other along its middle line. The line comes either from
 * a formula, each strip turned a little further than the one above with a wave running down, or from a {@link CapeChain}.
 * The texture layout is the game's own: the picture faces away from the player, the lining faces the back.
 */
public final class FlexCape {
	private static final int STRIPS = 16;
	private static final float W = 10, H = 16, T = 1; // in pixels of the player model

	private FlexCape() {
	}

	/** The middle line of the cloth joint by joint, and which way its width and its lining's back look there. */
	public static final class Shape {
		private final float[] x = new float[STRIPS + 1], y = new float[STRIPS + 1], z = new float[STRIPS + 1];
		private final float[] wx = new float[STRIPS + 1], wy = new float[STRIPS + 1], wz = new float[STRIPS + 1];
		private final float[] nx = new float[STRIPS + 1], ny = new float[STRIPS + 1], nz = new float[STRIPS + 1];
	}

	/** The shape by the formula: for everybody, and for the wearer when the cape isn't a living one. */
	public static Shape formula(AvatarRenderState state, float wave) {
		return bent(angles(state, wave));
	}

	/** A calm cape on somebody who stands still; it needs no world and no player. */
	public static Shape hanging(float time, float wave) {
		float[] angles = new float[STRIPS + 1];
		angles[0] = 4;
		for (int k = 1; k <= STRIPS; k++) {
			float share = k / (float) STRIPS;
			angles[k] = 4 + 2 * share + 2.2f * wave * share * Mth.sin(time * 0.07f - k * 0.16f);
		}
		return bent(angles);
	}

	/** The shape of a living cape between its last two ticks. */
	public static Shape of(CapeChain chain, float partial) {
		Shape s = new Shape();
		int fine = STRIPS / CapeChain.LINKS;
		for (int k = 0; k <= STRIPS; k++) {
			int joint = Math.min(k / fine, CapeChain.LINKS - 1);
			float t = k / (float) fine - joint;
			int before = Math.max(0, joint - 1), next = joint + 1, after = Math.min(CapeChain.LINKS, joint + 2);
			s.x[k] = Mth.catmullrom(t, chain.x(before, partial), chain.x(joint, partial), chain.x(next, partial), chain.x(after, partial));
			s.y[k] = Mth.catmullrom(t, chain.y(before, partial), chain.y(joint, partial), chain.y(next, partial), chain.y(after, partial));
			s.z[k] = Mth.catmullrom(t, chain.z(before, partial), chain.z(joint, partial), chain.z(next, partial), chain.z(after, partial));
		}
		for (int k = 0; k <= STRIPS; k++) {
			int a = Math.max(0, k - 1), b = Math.min(STRIPS, k + 1);
			float tx = s.x[b] - s.x[a], ty = s.y[b] - s.y[a], tz = s.z[b] - s.z[a];
			float length = Mth.sqrt(tx * tx + ty * ty + tz * tz);
			tx /= length;
			ty /= length;
			tz /= length;
			// across the cloth, at a right angle to the way it hangs, and turned a little where it swings aside
			float wx = 1 - tx * tx, wy = -tx * ty, wz = -tx * tz, across = Mth.sqrt(wx * wx + wy * wy + wz * wz);
			wx /= across;
			wy /= across;
			wz /= across;
			float nx = wy * tz - wz * ty, ny = wz * tx - wx * tz, nz = wx * ty - wy * tx;
			float twist = CapeChain.twist(s.x[k], k / (float) STRIPS), sin = Mth.sin(twist), cos = Mth.cos(twist);
			s.wx[k] = wx * cos + nx * sin;
			s.wy[k] = wy * cos + ny * sin;
			s.wz[k] = wz * cos + nz * sin;
			s.nx[k] = nx * cos - wx * sin;
			s.ny[k] = ny * cos - wy * sin;
			s.nz[k] = nz * cos - wz * sin;
		}
		return s;
	}

	/** Angles in degrees for each strip, measured from straight down, accumulated from the top. */
	private static float[] angles(AvatarRenderState s, float wave) {
		float swing = 6 + s.capeLean / 2 + s.capeFlap;
		// how much the player moves: nothing standing, about 1 when running
		float motion = Math.min(1, Math.max(0, s.capeLean / 60f));
		float[] a = new float[STRIPS + 1];
		// the top leans at least as much as the game's own cape does, so the cloth hangs clear of the back and legs
		float top = Math.max(6, swing * 0.35f);
		float rest = Math.max(0, swing - top) + motion * 18;
		float time = s.ageInTicks;
		a[0] = top;
		for (int k = 1; k <= STRIPS; k++) {
			float share = rest / STRIPS * (0.6f + 0.8f * k / STRIPS);
			// a ripple running down the cape: faster and stronger in motion, a slow breath standing
			float ripple = (float) Math.sin(time * (0.18f + motion * 0.32f) - k * 0.55f) * (1.2f + motion * 5.5f) * wave;
			a[k] = a[k - 1] + share + ripple * (k / (float) STRIPS);
		}
		return a;
	}

	private static Shape bent(float[] angles) {
		Shape s = new Shape();
		float len = H / STRIPS;
		for (int k = 0; k <= STRIPS; k++) {
			double rad = Math.toRadians(angles[k]);
			if (k > 0) {
				double prev = Math.toRadians(angles[k - 1]);
				double mid = (prev + rad) / 2;
				s.y[k] = s.y[k - 1] + (float) (Math.cos(mid) * len);
				s.z[k] = s.z[k - 1] + (float) (Math.sin(mid) * len);
			}
			s.wx[k] = 1;
			s.ny[k] = (float) -Math.sin(rad);
			s.nz[k] = (float) Math.cos(rad);
		}
		return s;
	}

	/** Draws the cape in the pose given: its top edge at the origin, hanging along +Y, thickness along -Z. */
	public static void draw(PoseStack.Pose pose, VertexConsumer vc, int light, Shape s) {
		for (int k = 0; k < STRIPS; k++) {
			float v0 = 1 + k * H / STRIPS, v1 = 1 + (k + 1) * H / STRIPS;
			// the outer side (seen from behind) and the inner side, offset by the thickness along the facing
			// the side away from the back carries the picture; the one against the back is the cape's lining
			quad(pose, vc, light, s, k, -T, -1, v0, v1, 12, 22, true);
			quad(pose, vc, light, s, k, 0, 1, v0, v1, 1, 11, false);
			side(pose, vc, light, s, k, -W / 2, v0, v1, 0, 1);
			side(pose, vc, light, s, k, W / 2, v0, v1, 11, 12);
		}
		// the bottom edge looks the way the cloth hangs there
		int k = STRIPS;
		float ex = s.ny[k] * s.wz[k] - s.nz[k] * s.wy[k], ey = s.nz[k] * s.wx[k] - s.nx[k] * s.wz[k], ez = s.nx[k] * s.wy[k] - s.ny[k] * s.wx[k];
		vertex(pose, vc, light, s, k, -W / 2, 0, 11, 0, ex, ey, ez);
		vertex(pose, vc, light, s, k, W / 2, 0, 21, 0, ex, ey, ez);
		vertex(pose, vc, light, s, k, W / 2, -T, 21, 1, ex, ey, ez);
		vertex(pose, vc, light, s, k, -W / 2, -T, 11, 1, ex, ey, ez);
		// the top edge
		vertex(pose, vc, light, s, 0, -W / 2, -T, 1, 1, 0, -1, 0);
		vertex(pose, vc, light, s, 0, W / 2, -T, 11, 1, 0, -1, 0);
		vertex(pose, vc, light, s, 0, W / 2, 0, 11, 0, 0, -1, 0);
		vertex(pose, vc, light, s, 0, -W / 2, 0, 1, 0, 0, -1, 0);
	}

	private static void quad(PoseStack.Pose pose, VertexConsumer vc, int light, Shape s, int k, float offset, float facing, float v0, float v1, float u0, float u1, boolean outer) {
		float nx = s.nx[k] * facing, ny = s.ny[k] * facing, nz = s.nz[k] * facing;
		// corners in the order that faces outward
		float first = outer ? W / 2 : -W / 2;
		vertex(pose, vc, light, s, k, first, offset, u0, v0, nx, ny, nz);
		vertex(pose, vc, light, s, k, -first, offset, u1, v0, nx, ny, nz);
		vertex(pose, vc, light, s, k + 1, -first, offset, u1, v1, nx, ny, nz);
		vertex(pose, vc, light, s, k + 1, first, offset, u0, v1, nx, ny, nz);
	}

	private static void side(PoseStack.Pose pose, VertexConsumer vc, int light, Shape s, int k, float across, float v0, float v1, float u0, float u1) {
		float to = Math.signum(across), nx = s.wx[k] * to, ny = s.wy[k] * to, nz = s.wz[k] * to;
		float first = across > 0 ? 0 : -T, second = -T - first;
		vertex(pose, vc, light, s, k, across, first, u0, v0, nx, ny, nz);
		vertex(pose, vc, light, s, k, across, second, u1, v0, nx, ny, nz);
		vertex(pose, vc, light, s, k + 1, across, second, u1, v1, nx, ny, nz);
		vertex(pose, vc, light, s, k + 1, across, first, u0, v1, nx, ny, nz);
	}

	/** A corner of the cloth: so far across from the middle of a joint and so far off its outer face. */
	private static void vertex(PoseStack.Pose pose, VertexConsumer vc, int light, Shape s, int k, float across, float off, float u, float v, float nx, float ny, float nz) {
		float x = s.x[k] + across * s.wx[k] + off * s.nx[k], y = s.y[k] + across * s.wy[k] + off * s.ny[k], z = s.z[k] + across * s.wz[k] + off * s.nz[k];
		vc.addVertex(pose, x / 16f, y / 16f, z / 16f).setColor(-1).setUv(u / 64f, v / 32f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
				.setNormal(pose, nx, ny, nz);
	}
}
