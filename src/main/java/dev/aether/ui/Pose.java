package dev.aether.ui;

import net.minecraft.util.Mth;

/** The ways the player can be on the island of the main menu. Angles are in degrees; every pose moves a little by itself. */
enum Pose {
	SITS(0) {
		@Override
		void take(Stance s, float time) {
			s.place(-10, 1, 0, 0);
			s.cape = 14;
			s.lean(-4 + 0.8f * wave(time, 1.5f, 0));
			s.head(4, 0);
			// one hand on the ground behind, the other on the knee
			s.rightArm(24, 0, -14, 14);
			s.leftArm(-22 + wave(time, 1.5f, 0.4f), -10, 3, 36);
			s.rightLeg(-86, -5, 0, 70 + 13 * wave(time, 1.25f, 0));
			s.leftLeg(-86, 7, 0, 70 + 13 * wave(time, 1.25f, 2.4f));
			s.shadow = 1;
		}
	},
	FISHES(0) {
		@Override
		void take(Stance s, float time) {
			float pull = pull(time);
			s.place(-10, 1, 0, 0);
			s.cape = 14;
			s.lean(5 + 0.8f * wave(time, 1.5f, 0) - 11 * pull);
			s.head(4 - 4 * pull, 0);
			s.rightArm(-12 + wave(time, 1.5f, 0) - 38 * pull, -12, -4, 68 + 14 * pull);
			s.leftArm(-29 + wave(time, 1.5f, 0.4f) + 11 * pull, -10, 3, 37);
			s.rightLeg(-86, -5, 0, 72 + 9 * wave(time, 1.25f, 0));
			s.leftLeg(-86, 7, 0, 72 + 9 * wave(time, 1.25f, 2.4f));
			s.shadow = 1;
			s.rod = 1;
		}
	},
	STANDS(-0.24f) {
		@Override
		void take(Stance s, float time) {
			s.place(0, -14, 4, 0);
			s.cape = 9;
			s.lean(0.8f * wave(time, 1.6f, 0));
			s.head(3, 0);
			s.rightArm(4 + 2 * wave(time, 1.1f, 0), 6, -6 - wave(time, 1.6f, 0), 17 + 2 * wave(time, 1.1f, 0.6f));
			s.leftArm(-2 + 2 * wave(time, 1.1f, 2.2f), -6, 6 + wave(time, 1.6f, 0), 20 + 2 * wave(time, 1.1f, 2.8f));
			s.rightLeg(1, 0, -3, 2);
			s.leftLeg(-11, 5, 4, 15);
			s.shadow = 1;
		}
	},
	WAVES(-0.24f) {
		@Override
		void take(Stance s, float time) {
			float up = (float) Math.pow(Math.max(0, Mth.sin(time * 0.55f)), 0.4);
			s.place(0, -14, 8, 0);
			s.cape = 9;
			s.lean(0.8f * wave(time, 1.6f, 0));
			s.head(-3, -5 * up);
			// the upper arm out to the side, the forearm up from it and to and fro
			s.rightArm(3 - 13 * up, 0, -6 - 92 * up, 16 + (50 + 20 * wave(time, 7.5f, 0)) * up);
			s.rightArmTwist(-90 * up);
			s.leftArm(-2 + 2 * wave(time, 1.6f, 0), -6, 6, 20);
			s.rightLeg(0, 0, -3, 2);
			s.leftLeg(-10, 5, 4, 14);
			s.shadow = 1;
		}
	},
	FLOATS(-0.42f) {
		@Override
		void take(Stance s, float time) {
			s.place(13 + 2.4f * wave(time, 1.1f, 0), -12, -6, 10 + 3 * wave(time, 0.7f, 0));
			s.cape = 34 + 8 * wave(time, 1.3f, 0);
			s.lean(-5 + 2 * wave(time, 1.1f, 0.3f));
			s.head(-9, 0);
			s.rightArm(6 + 5 * wave(time, 1.1f, 0.5f), 0, -38 - 5 * wave(time, 1.1f, 0), 34 + 8 * wave(time, 1.1f, 1.2f));
			s.leftArm(2 + 5 * wave(time, 1.1f, 0.9f), 0, 40 + 5 * wave(time, 1.1f, 0), 30 + 8 * wave(time, 1.1f, 1.7f));
			s.rightLeg(-48 + 5 * wave(time, 1.1f, 1), 0, -5, 66 + 7 * wave(time, 1.1f, 1.8f));
			s.leftLeg(-4 + 5 * wave(time, 1.1f, 1.8f), 0, 5, 34 + 7 * wave(time, 1.1f, 2.6f));
			s.shadow = 0.45f;
		}
	};

	private static final int HEAD = 0, RIGHT_ARM = 3, LEFT_ARM = 6, RIGHT_LEG = 9, LEFT_LEG = 12, BENDS = 15, RIGHT_ARM_TWIST = 19, LEAN = 20;

	/** How much lower the island has to be for the head to stay on the screen. */
	final float lower;

	Pose(float lower) {
		this.lower = lower;
	}

	abstract void take(Stance s, float time);

	/** Something bites every so often: the float goes under twice, then the rod is pulled up, too late. */
	private static final float BITES_EVERY = 17;

	/** How far the rod is pulled up, 0 to 1. */
	static float pull(float time) {
		float at = time % BITES_EVERY - 1.7f;
		return at < 0 ? 0 : at < 0.35f ? (float) Mth.smoothstep(at / 0.35f) : 1 - (float) Mth.smoothstep(Math.min(1, (at - 0.35f) / 2));
	}

	/** How far the float is under water, 0 to 1. */
	static float sunk(float time) {
		float at = time % BITES_EVERY;
		return at < 1.7f ? Math.max(0, Mth.sin(at * Mth.TWO_PI / 0.85f)) : 0;
	}

	private static float wave(float time, float pace, float phase) {
		return Mth.sin(time * pace + phase);
	}

	/** Where every part is. */
	static final class Stance {
		float up, back, yaw, pitch, cape, shadow;
		/** How much of the fishing rod is there, 0 to 1. */
		float rod;
		private final float[] turns = new float[21];

		void clear() {
			java.util.Arrays.fill(turns, 0);
			rod = 0;
		}

		private void set(int at, float x, float y, float z) {
			turns[at] = x;
			turns[at + 1] = y;
			turns[at + 2] = z;
		}

		private void place(float up, float back, float yaw, float pitch) {
			this.up = up;
			this.back = back;
			this.yaw = yaw;
			this.pitch = pitch;
		}

		private void head(float x, float z) {
			set(HEAD, x, 0, z);
		}

		private void rightArm(float x, float y, float z, float bend) {
			set(RIGHT_ARM, x, y, z);
			turns[BENDS] = -bend;
		}

		private void leftArm(float x, float y, float z, float bend) {
			set(LEFT_ARM, x, y, z);
			turns[BENDS + 1] = -bend;
		}

		private void rightLeg(float x, float y, float z, float bend) {
			set(RIGHT_LEG, x, y, z);
			turns[BENDS + 2] = bend;
		}

		private void leftLeg(float x, float y, float z, float bend) {
			set(LEFT_LEG, x, y, z);
			turns[BENDS + 3] = bend;
		}

		/** Turns the arm around its own length, and with it the way the elbow bends. */
		private void rightArmTwist(float degrees) {
			turns[RIGHT_ARM_TWIST] = degrees;
		}

		/** The body forward from the hips, with the head and the arms. */
		private void lean(float degrees) {
			turns[LEAN] = degrees;
		}

		/** How far the elbow or the knee of an arm or a leg is bent, by the numbers of the bones: elbows to the front, knees to the back. */
		float bend(int bone) {
			return turns[BENDS + bone - 2];
		}

		float twist(int bone) {
			return bone == 2 ? turns[RIGHT_ARM_TWIST] : 0;
		}

		float lean() {
			return turns[LEAN];
		}

		/** Turn of a bone around an axis, by the numbers of the bones of {@link SkinShape}; the body itself has none. */
		float turn(int bone, int axis) {
			return bone == 1 ? 0 : turns[(bone == 0 ? 0 : bone - 1) * 3 + axis];
		}

		void copy(Stance other) {
			place(other.up, other.back, other.yaw, other.pitch);
			cape = other.cape;
			shadow = other.shadow;
			rod = other.rod;
			System.arraycopy(other.turns, 0, turns, 0, turns.length);
		}

		/** The way from another stance to this one, {@code k} from 0 to 1. */
		void from(Stance other, float k) {
			place(Mth.lerp(k, other.up, up), Mth.lerp(k, other.back, back), Mth.lerp(k, other.yaw, yaw), Mth.lerp(k, other.pitch, pitch));
			cape = Mth.lerp(k, other.cape, cape);
			shadow = Mth.lerp(k, other.shadow, shadow);
			rod = Mth.lerp(k, other.rod, rod);
			for (int i = 0; i < turns.length; i++) turns[i] = Mth.lerp(k, other.turns[i], turns[i]);
		}
	}
}
