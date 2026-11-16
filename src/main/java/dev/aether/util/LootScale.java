package dev.aether.util;

/**
 * Extra facts carried by a dropped item's render state: how much larger Loot Highlight draws it (1 = as usual),
 * and for Item Physics whether it rests on the ground and which way it happens to face.
 */
public interface LootScale {
	float aether$lootScale();

	void aether$lootScale(float scale);

	boolean aether$resting();

	/** Radians; fixed for the life of the item, so it doesn't twitch. */
	float aether$facing();

	void aether$pose(boolean resting, float facing);

	/** The item's age when it touched the ground, NaN when it was never seen falling (it was already lying there). */
	float aether$landedAt();

	void aether$landedAt(float age);
}
