package dev.aether.util;

/** When a falling item touched the ground: its age then, -1 while it is still in the air, NaN when it was never seen falling. */
public interface Landing {
	float aether$landed();

	void aether$landed(float age);
}
