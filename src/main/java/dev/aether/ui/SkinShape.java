package dev.aether.ui;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.PlayerModelPart;
import org.joml.Vector3f;

import java.util.function.Predicate;

/**
 * A player out of the pixels of the skin. The outer layer isn't the usual shell around the body: every pixel of it is a
 * small block standing on the body, so hair, pockets and laces have a side one can see.
 */
final class SkinShape {
	/** In the order of the bones; the place of the lower corner with the player looking at the viewer, the sizes, both places in the skin, how far the outer layer stands off. */
	private enum Part {
		HEAD(-4, 24, -4, 8, 8, 8, 0, 0, 32, 0, 0.62f, PlayerModelPart.HAT),
		BODY(-4, 12, -2, 8, 12, 4, 16, 16, 16, 32, 0.46f, PlayerModelPart.JACKET),
		RIGHT_ARM(-8, 12, -2, 4, 12, 4, 40, 16, 40, 32, 0.42f, PlayerModelPart.RIGHT_SLEEVE),
		LEFT_ARM(4, 12, -2, 4, 12, 4, 32, 48, 48, 48, 0.42f, PlayerModelPart.LEFT_SLEEVE),
		RIGHT_LEG(-4, 0, -2, 4, 12, 4, 0, 16, 0, 32, 0.42f, PlayerModelPart.RIGHT_PANTS_LEG),
		// not quite as far as the other leg, or their fronts would lie in one plane where they meet
		LEFT_LEG(0, 0, -2, 4, 12, 4, 16, 48, 0, 48, 0.4f, PlayerModelPart.LEFT_PANTS_LEG);

		final int x, y, z, w, h, d, u, v, outerU, outerV;
		final float off;
		final PlayerModelPart outer;

		Part(int x, int y, int z, int w, int h, int d, int u, int v, int outerU, int outerV, float off, PlayerModelPart outer) {
			this.x = x;
			this.y = y;
			this.z = z;
			this.w = w;
			this.h = h;
			this.d = d;
			this.u = u;
			this.v = v;
			this.outerU = outerU;
			this.outerV = outerV;
			this.off = off;
			this.outer = outer;
		}
	}

	private static final int[][] TOWARD = {{0, 0, 1}, {0, 0, -1}, {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}};

	private final NativeImage skin;
	private final int fine;
	private final Shape shape = new Shape(3000);
	private int w, h, d, u, v;

	private SkinShape(NativeImage skin) {
		this.skin = skin;
		fine = Math.max(1, skin.getWidth() / 64);
	}

	static Shape of(NativeImage skin, boolean slim, Predicate<PlayerModelPart> worn) {
		SkinShape made = new SkinShape(skin);
		for (Part part : Part.values()) {
			boolean arm = part == Part.RIGHT_ARM || part == Part.LEFT_ARM;
			made.w = arm && slim ? 3 : part.w;
			made.h = part.h;
			made.d = part.d;
			int x = part == Part.RIGHT_ARM && slim ? -7 : part.x;
			made.body(part, x);
			if (worn.test(part.outer)) made.outerLayer(part, x);
		}
		return made.shape;
	}

	/**
	 * A long item as the game holds it, out of its picture, but slimmer than the picture has it. It lies along the front (z) with the lower
	 * left corner of the picture at the origin and the upper right one ahead, {@code length} from there.
	 */
	static Shape item(NativeImage picture, int bone, float length) {
		int n = picture.getWidth();
		float s = length / (n * Mth.SQRT_OF_TWO), r = Mth.SQRT_OF_TWO / 2 * s, slim = 0.5f;
		Shape shape = new Shape(n * 24);
		for (int y = 0; y < n; y++) {
			for (int x = 0; x < n; x++) {
				if (!solid(picture, x, y)) continue;
				Vector3f[][] sides = Shape.sides(x, n - 1 - y, 0, 1, 1, 1);
				boolean[] hidden = {false, false, solid(picture, x + 1, y), solid(picture, x - 1, y), solid(picture, x, y - 1), solid(picture, x, y + 1)};
				for (int side = 0; side < 6; side++) {
					if (hidden[side]) continue;
					for (Vector3f corner : sides[side]) corner.set((0.5f - corner.z) * s * n / 16 * slim, (corner.y - corner.x) * r * slim, (corner.x + corner.y) * r);
					shape.add(bone, sides[side][0], sides[side][1], sides[side][2], (x + 0.5f) / n, (y + 0.5f) / n, 0, 0);
				}
			}
		}
		return shape;
	}

	private static boolean solid(NativeImage picture, int x, int y) {
		return x >= 0 && y >= 0 && x < picture.getWidth() && y < picture.getHeight() && ARGB.alpha(picture.getPixel(x, y)) > 127;
	}

	private void body(Part part, int x) {
		Vector3f[][] sides = Shape.sides(x, part.y, part.z, w, h, d);
		int u = part.u, v = part.v;
		int[][] at = {{u + d, v + d, w, h}, {u + 2 * d + w, v + d, w, h}, {u + d + w, v + d, d, h}, {u, v + d, d, h}, {u + d, v, w, d}, {u + d + w, v + d, w, -d}};
		for (int i = 0; i < 6; i++) shape.add(part.ordinal(), sides[i][0], sides[i][1], sides[i][2], at[i][0] / 64f, at[i][1] / 64f, at[i][2] / 64f, at[i][3] / 64f);
	}

	private void outerLayer(Part part, int x) {
		u = part.outerU;
		v = part.outerV;
		int[] c = new int[3], size = {w, h, d};
		float[] from = {x, part.y, part.z}, low = new float[3], long_ = new float[3];
		for (c[0] = -1; c[0] <= w; c[0]++) {
			for (c[1] = -1; c[1] <= h; c[1]++) {
				for (c[2] = -1; c[2] <= d; c[2]++) {
					if (inside(c)) continue;
					int any = colored(c, -1);
					if (any < 0) continue;
					for (int a = 0; a < 3; a++) {
						boolean edge = c[a] < 0 || c[a] == size[a];
						low[a] = from[a] + (c[a] < 0 ? -part.off : c[a]);
						long_[a] = edge ? part.off : 1;
					}
					block(part.ordinal(), c, any, Shape.sides(low[0], low[1], low[2], long_[0], long_[1], long_[2]));
				}
			}
		}
	}

	private void block(int bone, int[] c, int any, Vector3f[][] sides) {
		int[] next = new int[3];
		for (int side = 0; side < 6; side++) {
			for (int a = 0; a < 3; a++) next[a] = c[a] + TOWARD[side][a];
			if (inside(next) || colored(next, -1) >= 0) continue;
			int own = colored(c, side), pixel = own >= 0 ? own : any;
			shape.add(bone, sides[side][0], sides[side][1], sides[side][2], ((pixel & 0xFF) + 0.5f) / 64, ((pixel >> 8) + 0.5f) / 64, 0, 0);
		}
	}

	private boolean inside(int[] c) {
		return c[0] >= 0 && c[0] < w && c[1] >= 0 && c[1] < h && c[2] >= 0 && c[2] < d;
	}

	/**
	 * The pixel of the skin a small block around the body belongs to, as x and y in one number: on a side it is one pixel,
	 * on an edge two sides meet and at a corner three. Less than zero when they are clear, or when it doesn't lie on the side asked for.
	 */
	private int colored(int[] c, int wanted) {
		if (c[0] < -1 || c[0] > w || c[1] < -1 || c[1] > h || c[2] < -1 || c[2] > d) return -1;
		int x = Math.clamp(c[0], 0, w - 1), y = h - 1 - Math.clamp(c[1], 0, h - 1), z = Math.clamp(c[2], 0, d - 1);
		for (int side = 0; side < 6; side++) {
			if (wanted >= 0 && wanted != side) continue;
			boolean on = switch (side) {
				case 0 -> c[2] == d;
				case 1 -> c[2] < 0;
				case 2 -> c[0] == w;
				case 3 -> c[0] < 0;
				case 4 -> c[1] == h;
				default -> c[1] < 0;
			};
			if (!on) continue;
			int px = switch (side) {
				case 0, 4 -> u + d + x;
				case 1 -> u + 2 * d + 2 * w - 1 - x;
				case 2 -> u + 2 * d + w - 1 - z;
				case 3 -> u + z;
				default -> u + d + w + x;
			};
			int py = side < 4 ? v + d + y : v + z;
			if (ARGB.alpha(skin.getPixel(px * fine, py * fine)) > 127) return py << 8 | px;
		}
		return -1;
	}
}
