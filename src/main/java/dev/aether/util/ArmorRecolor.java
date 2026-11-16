package dev.aether.util;

import com.mojang.blaze3d.platform.NativeImage;

import java.util.Arrays;

/**
 * Aether PvP armor colours: the game's own netherite and diamond armor, recoloured by brightness onto the same
 * material ramps as the pack's swords. Done as the texture loads, so the mod ships no game textures.
 */
public final class ArmorRecolor {
	private static final int[][] NETHERITE = {{200, 184, 226}, {138, 108, 180}, {88, 66, 130}, {54, 40, 80}};
	private static final int[][] DIAMOND = {{214, 255, 250}, {110, 226, 222}, {48, 172, 190}, {22, 104, 120}};

	private ArmorRecolor() {
	}

	/** The ramp (H, L, M, D) for an armor texture path, or null if it isn't one we recolour. */
	public static int[][] rampFor(String path) {
		if (!path.startsWith("textures/entity/equipment/humanoid")) return null;
		if (path.endsWith("/netherite.png")) return NETHERITE;
		if (path.endsWith("/diamond.png")) return DIAMOND;
		return null;
	}

	public static void apply(NativeImage image, int[][] ramp) {
		int w = image.getWidth(), h = image.getHeight();
		float[] lum = new float[w * h];
		int n = 0;
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int argb = image.getPixel(x, y);
				if ((argb >>> 24) == 0) continue;
				lum[n++] = luma(argb);
			}
		}
		if (n == 0) return;
		float[] sorted = Arrays.copyOf(lum, n);
		Arrays.sort(sorted);
		float lo = sorted[(int) (n * 0.03f)], hi = sorted[Math.min(n - 1, (int) (n * 0.97f))];
		float span = Math.max(1, hi - lo);

		// dark edge -> D -> M -> L -> H
		float[][] stops = {
				{ramp[3][0] * 0.4f, ramp[3][1] * 0.4f, ramp[3][2] * 0.4f},
				f(ramp[3]), f(ramp[2]), f(ramp[1]), f(ramp[0])};
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int argb = image.getPixel(x, y);
				int a = argb >>> 24;
				if (a == 0) continue;
				float t = Math.max(0, Math.min(1, (luma(argb) - lo) / span));
				float pos = t * (stops.length - 1);
				int i = Math.min(stops.length - 2, (int) pos);
				float k = pos - i;
				int r = Math.round(stops[i][0] + (stops[i + 1][0] - stops[i][0]) * k);
				int g = Math.round(stops[i][1] + (stops[i + 1][1] - stops[i][1]) * k);
				int b = Math.round(stops[i][2] + (stops[i + 1][2] - stops[i][2]) * k);
				image.setPixel(x, y, a << 24 | clamp(r) << 16 | clamp(g) << 8 | clamp(b));
			}
		}
	}

	private static float[] f(int[] c) {
		return new float[]{c[0], c[1], c[2]};
	}

	private static float luma(int argb) {
		return 0.299f * (argb >> 16 & 0xFF) + 0.587f * (argb >> 8 & 0xFF) + 0.114f * (argb & 0xFF);
	}

	private static int clamp(int v) {
		return Math.max(0, Math.min(255, v));
	}
}
