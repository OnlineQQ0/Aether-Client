package dev.aether.util;

/**
 * The middle line of a cape as a short chain that has weight, is held back by the air and lies against the back. Lengths
 * are pixels of the player model, times are ticks. The axes are those of the body: x to its left, y down, z away from the
 * back; the first joint is where the cape is fastened and never moves.
 */
public final class CapeChain {
	public static final int LINKS = 8;
	private static final float LINK = 2, HALF_WIDTH = 5;
	private static final int STEPS = 4, ROUNDS = 6;
	private static final float H = 1f / STEPS;
	/** Weight, the pull of the air on the flat of the cloth (slow and fast) and along it. */
	private static final float WEIGHT = 1.36f, AIR = 0.17f, FAST_AIR = 0.03f, SLIP = 0.06f;
	/** Neighbouring joints share their speed and don't like a kink between them. */
	private static final float SHARED = 0.34f, STIFF = 0.16f;
	/** Standing, the cape hangs this far from straight down, so it doesn't look pressed. */
	private static final float REST = 0.08f;
	/** The fastening lies this far behind the axis the body turns around. */
	private static final float BEHIND_AXIS = 3;
	private static final float MOST_TURN = 0.6f, MOST_MOVED = 14, MOST_FALL = 5.5f, FASTEST = 9;
	/** In radians: how far a link leans aside, away from the back, and against the one above. */
	private static final float MOST_SIDE = 0.32f, MOST_LEAN = 1.3f, FIRST_BEND = 0.95f, BEND = 0.3f;
	/** How far a link turns in a step at most: cloth in the air never snaps. */
	private static final float LEAN_STEP = 0.36f * H, SIDE_STEP = 0.24f * H;
	/** How far the links lean at least when their end lies on a saddle. */
	private static final float[] SEAT = {0, 0, 0.05f, 0.15f, 0.45f, 0.8f, 1.15f, 1.4f};

	private final float[] x = new float[LINKS + 1], y = new float[LINKS + 1], z = new float[LINKS + 1];
	private final float[] vx = new float[LINKS + 1], vy = new float[LINKS + 1], vz = new float[LINKS + 1];
	/** The same joints a tick earlier, to draw what lies between. */
	private final float[] ox = new float[LINKS + 1], oy = new float[LINKS + 1], oz = new float[LINKS + 1];
	private final float[] qx = new float[LINKS + 1], qy = new float[LINKS + 1], qz = new float[LINKS + 1];
	/** How each link leans away from the back and aside. */
	private final float[] leans = new float[LINKS + 1], sides = new float[LINKS + 1];
	/** Where the flutter is, and how fast the air passes. A sum, so that another speed goes on from the same place. */
	private float phase, pace;

	/** What the body does in a tick. */
	public static final class Motion {
		/** How far it moved, in the axes of a body that stands upright, and how far it turned to its right, in radians. */
		public float left, down, back, turned;
		/** How far it leans forward: 0 upright, a quarter turn lying on the belly. */
		public float tilt;
		/** The wind, in the same axes as the movement. */
		public float windLeft, windBack;
		/** How far back a leg may swing, in radians. */
		public float legs;
		/** The end of the cloth lies on what one sits on. */
		public boolean riding;
		/** How much the cloth flutters: 1 is the usual amount. */
		public float flutter = 1;
	}

	public CapeChain() {
		hang();
	}

	/** Straight down and at rest. */
	public void hang() {
		for (int i = 0; i <= LINKS; i++) {
			x[i] = ox[i] = 0;
			y[i] = oy[i] = i * LINK * (float) Math.cos(REST);
			z[i] = oz[i] = i * LINK * (float) Math.sin(REST);
			vx[i] = vy[i] = vz[i] = sides[i] = 0;
			leans[i] = REST;
		}
	}

	public void tick(Motion motion) {
		System.arraycopy(x, 0, ox, 0, x.length);
		System.arraycopy(y, 0, oy, 0, y.length);
		System.arraycopy(z, 0, oz, 0, z.length);
		for (int step = 0; step < STEPS; step++) step(motion);
	}

	private void step(Motion m) {
		phase = (phase + H * (0.25f + 0.75f * Math.min(1, pace))) % (2 * (float) Math.PI);
		pace = 0;
		float sin = (float) Math.sin(m.tilt), cos = (float) Math.cos(m.tilt);
		// a jump over a great distance is a teleport, which the cape comes along with
		float far = Math.abs(m.left) + Math.abs(m.down) + Math.abs(m.back) > 4 * MOST_MOVED ? 0 : H;
		float mx = clamp(m.left, MOST_MOVED) * far, down = MOST_FALL * (float) Math.tanh(m.down / MOST_FALL) * far, back = clamp(m.back, MOST_MOVED) * far;
		float my = down * cos + back * sin, mz = back * cos - down * sin;
		float turn = clamp(m.turned, MOST_TURN) * H * cos, ts = (float) Math.sin(turn), tc = (float) Math.cos(turn);
		float wx = m.windLeft, wy = m.windBack * sin, wz = m.windBack * cos;
		float lean = m.tilt - REST, gy = WEIGHT * (float) Math.cos(lean), gz = -WEIGHT * (float) Math.sin(lean);

		for (int i = 1; i <= LINKS; i++) {
			// what hangs in the air stays where it is in the world while the body moves away from under it
			float px = x[i] * tc - (z[i] + BEHIND_AXIS) * ts - mx, pz = (z[i] + BEHIND_AXIS) * tc + x[i] * ts - BEHIND_AXIS - mz;
			float sx = vx[i] * tc - vz[i] * ts, sz = vz[i] * tc + vx[i] * ts;
			x[i] = qx[i] = px;
			y[i] = qy[i] = y[i] - my;
			z[i] = qz[i] = pz;
			vx[i] = sx;
			vz[i] = sz;
		}
		for (int i = 1; i <= LINKS; i++) {
			int next = Math.min(i + 1, LINKS);
			float ty = y[next] - y[i - 1], tz = z[next] - z[i - 1], length = Math.max(0.01f, (float) Math.sqrt(ty * ty + tz * tz));
			// the flat of the cloth looks this way: away from the back
			float ny = -tz / length, nz = ty / length;
			float rx = wx - vx[i], ry = wy - vy[i], rz = wz - vz[i];
			float against = ry * ny + rz * nz, share = i / (float) LINKS;
			// the upper part is in the lee of the shoulders
			float push = (AIR + FAST_AIR * Math.abs(against)) * against * (0.7f + 0.6f * share);
			float speed = Math.min(1.6f, (float) Math.sqrt(rx * rx + ry * ry + rz * rz) / 4.8f);
			push += m.flutter * share * (0.02f + 0.14f * speed * speed) * (float) Math.sin(phase - i * 0.75f);
			pace += speed / LINKS;
			float ax = rx * AIR * 0.5f, ay = gy + push * ny + ry * SLIP, az = gz + push * nz + rz * SLIP;
			if (i < LINKS) {
				ax += STIFF * (x[i - 1] + x[i + 1] - 2 * x[i]);
				ay += STIFF * (y[i - 1] + y[i + 1] - 2 * y[i]);
				az += STIFF * (z[i - 1] + z[i + 1] - 2 * z[i]);
			}
			float hx = i == 1 ? mx / H : vx[i - 1], hy = i == 1 ? my / H : vy[i - 1], hz = i == 1 ? mz / H : vz[i - 1];
			ax += SHARED * (hx - vx[i]);
			ay += SHARED * (hy - vy[i]);
			az += SHARED * (hz - vz[i]);
			vx[i] += ax * H;
			vy[i] += ay * H;
			vz[i] += az * H;
		}
		for (int i = 1; i <= LINKS; i++) {
			x[i] += vx[i] * H;
			y[i] += vy[i] * H;
			z[i] += vz[i] * H;
		}
		for (int round = 0; round < ROUNDS; round++) hold();
		lay(m);
		for (int i = 1; i <= LINKS; i++) {
			vx[i] = clamp((x[i] - qx[i]) / H, FASTEST);
			vy[i] = clamp((y[i] - qy[i]) / H, FASTEST);
			vz[i] = clamp((z[i] - qz[i]) / H, FASTEST);
		}
	}

	private static void even(float[] of, int i, float off, float up) {
		float d = of[i] - of[i - 1];
		of[i - 1] += d * off * up;
		of[i] -= d * off * (1 - up);
	}

	/** Every link gets its length back; the upper joint gives way less, since everything hangs from it. */
	private void hold() {
		for (int i = 1; i <= LINKS; i++) {
			float dx = x[i] - x[i - 1], dy = y[i] - y[i - 1], dz = z[i] - z[i - 1];
			float length = Math.max(0.01f, (float) Math.sqrt(dx * dx + dy * dy + dz * dz)), off = (length - LINK) / length;
			float up = i == 1 ? 0 : 0.35f;
			even(x, i, off, up);
			even(y, i, off, up);
			even(z, i, off, up);
		}
	}

	/**
	 * From the top down: a link leans no further aside or up than cloth fastened at the shoulders does, bends only a little
	 * against the one above, and stays outside of the body, the legs and what one rides.
	 */
	private void lay(Motion m) {
		float above = 0, aside = 0, tan = (float) Math.tan(m.legs), leg = 2 / (float) Math.cos(m.legs) - 2;
		for (int i = 1; i <= LINKS; i++) {
			float dx = x[i] - x[i - 1], dy = y[i] - y[i - 1], dz = z[i] - z[i - 1];
			float side = (float) Math.asin(clamp(dx / Math.max(0.01f, (float) Math.sqrt(dx * dx + dy * dy + dz * dz)), 1));
			side = clamp(aside + clamp(side - aside, i == 1 ? MOST_SIDE : BEND), MOST_SIDE);
			side = sides[i] + clamp(side - sides[i], SIDE_STEP);
			float lean = (float) Math.atan2(dz, dy);
			// upside down on the body's side means it was pushed through: it belongs back down
			if (lean < -2.2f) lean = MOST_LEAN;
			lean = above + clamp(lean - above, i == 1 ? FIRST_BEND : BEND);
			if (m.riding) lean = Math.max(lean, SEAT[i - 1]);
			lean = leans[i] + clamp(Math.min(lean, MOST_LEAN) - leans[i], LEAN_STEP);
			float flat = LINK * (float) Math.cos(side);
			x[i] = x[i - 1] + LINK * (float) Math.sin(side);
			y[i] = y[i - 1] + flat * (float) Math.cos(lean);
			z[i] = z[i - 1] + flat * (float) Math.sin(lean);
			float behind = Math.abs(twist(x[i], i / (float) LINKS)) * HALF_WIDTH + 0.1f;
			if (y[i] > 12) behind = Math.max(behind, (y[i] - 12) * tan + leg);
			if (z[i] < behind) {
				lean = (float) Math.asin(clamp((behind - z[i - 1]) / flat, 0.99f));
				y[i] = y[i - 1] + flat * (float) Math.cos(lean);
				z[i] = z[i - 1] + flat * (float) Math.sin(lean);
			}
			leans[i] = above = lean;
			sides[i] = aside = side;
		}
	}

	/** How far the cloth is turned about its own length where it hangs aside: the edge that trails stands off the back. */
	static float twist(float x, float share) {
		return 0.45f * x / (LINKS * LINK) * share;
	}

	public float x(int joint, float partial) {
		return ox[joint] + (x[joint] - ox[joint]) * partial;
	}

	public float y(int joint, float partial) {
		return oy[joint] + (y[joint] - oy[joint]) * partial;
	}

	public float z(int joint, float partial) {
		return oz[joint] + (z[joint] - oz[joint]) * partial;
	}

	private static float clamp(float value, float most) {
		return Math.max(-most, Math.min(most, value));
	}
}
