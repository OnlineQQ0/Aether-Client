package dev.aether.util;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Vector3f;

/**
 * A cape that bends like cloth: sixteen strips hung one under the other, each turned a little further than the one above,
 * so it curves away from the back when running, with a wave running down it. The texture layout is the game's own:
 * the picture faces away from the player, the lining faces the back.
 */
public final class FlexCape {
	private static final int STRIPS = 16;
	private static final float W = 10, H = 16, T = 1; // in pixels of the player model

	private FlexCape() {
	}

	/** Angles in degrees for each strip, measured from straight down, accumulated from the top. */
	public static float[] angles(AvatarRenderState s, float wave) {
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

	/** Draws the cape in the pose given: its top edge at the origin, hanging along +Y, thickness along -Z. */
	public static void draw(PoseStack.Pose pose, VertexConsumer vc, int light, float[] angles) {
		// points along the centre line and the cloth's facing at each joint
		float[] y = new float[STRIPS + 1], z = new float[STRIPS + 1], ny = new float[STRIPS + 1], nz = new float[STRIPS + 1];
		float len = H / STRIPS;
		for (int k = 0; k <= STRIPS; k++) {
			double rad = Math.toRadians(angles[k]);
			if (k > 0) {
				double prev = Math.toRadians(angles[k - 1]);
				double mid = (prev + rad) / 2;
				y[k] = y[k - 1] + (float) (Math.cos(mid) * len);
				z[k] = z[k - 1] + (float) (Math.sin(mid) * len);
			}
			ny[k] = (float) -Math.sin(rad);
			nz[k] = (float) Math.cos(rad);
		}
		for (int k = 0; k < STRIPS; k++) {
			float v0 = 1 + k * H / STRIPS, v1 = 1 + (k + 1) * H / STRIPS;
			// the outer side (seen from behind) and the inner side, offset by the thickness along the facing
			// the side away from the back carries the picture; the one against the back is the cape's lining
			quad(pose, vc, light, k, y, z, ny, nz, -T, -1, v0, v1, 12, 22, true);
			quad(pose, vc, light, k, y, z, ny, nz, 0, 1, v0, v1, 1, 11, false);
			side(pose, vc, light, k, y, z, ny, nz, -W / 2, v0, v1, 0, 1);
			side(pose, vc, light, k, y, z, ny, nz, W / 2, v0, v1, 11, 12);
		}
		// the bottom edge
		int k = STRIPS;
		Vector3f n = new Vector3f(0, (float) Math.cos(Math.toRadians(angles[k])), (float) Math.sin(Math.toRadians(angles[k])));
		vertex(pose, vc, light, -W / 2, y[k], z[k], 11, 0, n);
		vertex(pose, vc, light, W / 2, y[k], z[k], 21, 0, n);
		vertex(pose, vc, light, W / 2, y[k] - T * ny[k], z[k] - T * nz[k], 21, 1, n);
		vertex(pose, vc, light, -W / 2, y[k] - T * ny[k], z[k] - T * nz[k], 11, 1, n);
		// the top edge
		n = new Vector3f(0, -1, 0);
		vertex(pose, vc, light, -W / 2, y[0] - T * ny[0], z[0] - T * nz[0], 1, 1, n);
		vertex(pose, vc, light, W / 2, y[0] - T * ny[0], z[0] - T * nz[0], 11, 1, n);
		vertex(pose, vc, light, W / 2, y[0], z[0], 11, 0, n);
		vertex(pose, vc, light, -W / 2, y[0], z[0], 1, 0, n);
	}

	private static void quad(PoseStack.Pose pose, VertexConsumer vc, int light, int k, float[] y, float[] z, float[] ny, float[] nz,
			float offset, float facing, float v0, float v1, float u0, float u1, boolean outer) {
		Vector3f n = new Vector3f(0, ny[k] * facing, nz[k] * facing);
		float ya = y[k] + offset * ny[k], za = z[k] + offset * nz[k];
		float yb = y[k + 1] + offset * ny[k + 1], zb = z[k + 1] + offset * nz[k + 1];
		// corners in the order that faces outward
		if (outer) {
			vertex(pose, vc, light, W / 2, ya, za, u0, v0, n);
			vertex(pose, vc, light, -W / 2, ya, za, u1, v0, n);
			vertex(pose, vc, light, -W / 2, yb, zb, u1, v1, n);
			vertex(pose, vc, light, W / 2, yb, zb, u0, v1, n);
		} else {
			vertex(pose, vc, light, -W / 2, ya, za, u0, v0, n);
			vertex(pose, vc, light, W / 2, ya, za, u1, v0, n);
			vertex(pose, vc, light, W / 2, yb, zb, u1, v1, n);
			vertex(pose, vc, light, -W / 2, yb, zb, u0, v1, n);
		}
	}

	private static void side(PoseStack.Pose pose, VertexConsumer vc, int light, int k, float[] y, float[] z, float[] ny, float[] nz,
			float x, float v0, float v1, float u0, float u1) {
		Vector3f n = new Vector3f(Math.signum(x), 0, 0);
		float y0o = y[k] - T * ny[k], z0o = z[k] - T * nz[k], y1o = y[k + 1] - T * ny[k + 1], z1o = z[k + 1] - T * nz[k + 1];
		if (x > 0) {
			vertex(pose, vc, light, x, y[k], z[k], u0, v0, n);
			vertex(pose, vc, light, x, y0o, z0o, u1, v0, n);
			vertex(pose, vc, light, x, y1o, z1o, u1, v1, n);
			vertex(pose, vc, light, x, y[k + 1], z[k + 1], u0, v1, n);
		} else {
			vertex(pose, vc, light, x, y0o, z0o, u0, v0, n);
			vertex(pose, vc, light, x, y[k], z[k], u1, v0, n);
			vertex(pose, vc, light, x, y[k + 1], z[k + 1], u1, v1, n);
			vertex(pose, vc, light, x, y1o, z1o, u0, v1, n);
		}
	}

	private static void vertex(PoseStack.Pose pose, VertexConsumer vc, int light, float x, float y, float z, float u, float v, Vector3f n) {
		vc.addVertex(pose, x / 16f, y / 16f, z / 16f).setColor(-1).setUv(u / 64f, v / 32f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
				.setNormal(pose, n.x, n.y, n.z);
	}
}
