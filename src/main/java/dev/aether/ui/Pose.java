package dev.aether.ui;

import net.minecraft.util.Mth;

/** The ways the player can be on the island of the main menu. Angles are in degrees; every pose moves a little by itself. */
enum Pose {
	SITS(0) {
		@Override
		void take(Stance s, float time) {
			s.place(-10.2f, 1, 0, 0);
			s.cape = 14;
			s.head(2, 0);
			s.rightArm(16 + wave(time, 1.5f, 0), 0, -11);
			s.leftArm(-38 + 1.5f * wave(time, 1.5f, 0.4f), 14, 6);
			s.rightLeg(-66 + 9 * wave(time, 1.25f, 0), -8, 0);
			s.leftLeg(-66 + 9 * wave(time, 1.25f, 2.4f), 9, 0);
			s.shadow = 1;
		}
	},
	FISHES(0) {
		@Override
		void take(Stance s, float time) {
			float pull = pull(time);
			s.place(-10.2f, 1, 0, 0);
			s.cape = 14;
			s.head(9 - 6 * pull, 0);
			s.rightArm(-47 + 1.2f * wave(time, 1.5f, 0) - 24 * pull, 17, 0);
			s.leftArm(-55 + 1.2f * wave(time, 1.5f, 0) - 20 * pull, -40, 0);
			s.rightLeg(-66 + 8 * wave(time, 1.25f, 0), -8, 0);
			s.leftLeg(-66 + 8 * wave(time, 1.25f, 2.4f), 9, 0);
			s.shadow = 1;
			s.rod = 1;
		}
	},
	STANDS(-0.24f) {
		@Override
		void take(Stance s, float time) {
			s.place(0, -14, 4, 0);
			s.cape = 9;
			s.head(3, 0);
			s.rightArm(-60 + 1.6f * wave(time, 1.6f, 0), 33, 0);
			s.leftArm(-55 + 1.6f * wave(time, 1.6f, 0), -37, 0);
			// the arms are crossed, the left one over the right
			s.set(LEFT_ARM_DOWN, -1);
			s.set(LEFT_ARM_OUT, 1.2f);
			s.rightLeg(0, 0, -4);
			s.leftLeg(-6, 0, 5);
			s.shadow = 1;
		}
	},
	WAVES(-0.24f) {
		@Override
		void take(Stance s, float time) {
			float up = (float) Math.pow(Math.max(0, Mth.sin(time * 0.55f)), 0.4);
			s.place(0, -14, 8, 0);
			s.cape = 9;
			s.head(-3, -5 * up);
			s.rightArm(-168 * up, 0, (-16 + 17 * wave(time, 7.5f, 0)) * up - 4);
			s.leftArm(4 + 2 * wave(time, 1.6f, 0), 0, 6);
			s.rightLeg(0, 0, -3);
			s.leftLeg(3, 0, 4);
			s.shadow = 1;
		}
	},
	FLOATS(-0.42f) {
		@Override
		void take(Stance s, float time) {
			s.place(13 + 2.4f * wave(time, 1.1f, 0), -12, -6, 10 + 3 * wave(time, 0.7f, 0));
			s.cape = 34 + 8 * wave(time, 1.3f, 0);
			s.head(-9, 0);
			s.rightArm(18 + 5 * wave(time, 1.1f, 0.5f), 0, -34 - 5 * wave(time, 1.1f, 0));
			s.leftArm(14 + 5 * wave(time, 1.1f, 0.9f), 0, 36 + 5 * wave(time, 1.1f, 0));
			s.rightLeg(-34 + 5 * wave(time, 1.1f, 1), 0, -5);
			s.leftLeg(16 + 5 * wave(time, 1.1f, 1.8f), 0, 5);
			s.shadow = 0.45f;
		}
	};

	private static final int HEAD = 0, RIGHT_ARM = 3, LEFT_ARM = 6, RIGHT_LEG = 9, LEFT_LEG = 12, LEFT_ARM_DOWN = 15, LEFT_ARM_OUT = 16;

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
		private final float[] turns = new float[17];

		void clear() {
			java.util.Arrays.fill(turns, 0);
			rod = 0;
		}

		private void set(int at, float value) {
			turns[at] = value;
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

		private void rightArm(float x, float y, float z) {
			set(RIGHT_ARM, x, y, z);
		}

		private void leftArm(float x, float y, float z) {
			set(LEFT_ARM, x, y, z);
		}

		private void rightLeg(float x, float y, float z) {
			set(RIGHT_LEG, x, y, z);
		}

		private void leftLeg(float x, float y, float z) {
			set(LEFT_LEG, x, y, z);
		}

		/** Turn of a bone around an axis, by the numbers of the bones of {@link SkinShape}; the body itself has none. */
		float turn(int bone, int axis) {
			return bone == 1 ? 0 : turns[(bone == 0 ? 0 : bone - 1) * 3 + axis];
		}

		float leftArmDown() {
			return turns[LEFT_ARM_DOWN];
		}

		float leftArmOut() {
			return turns[LEFT_ARM_OUT];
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
