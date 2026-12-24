package dev.aether.kits;

import net.minecraft.world.inventory.ClickType;

/** One click in the player's own inventory screen; slots are numbered as in the inventory (0-8 hotbar, 9-35 main, 36-39 armour from the feet up, 40 off hand). */
public record Click(int slot, int button, ClickType type) {
	/** A number key (or the off hand key) over a slot. */
	static Click swap(int slot, int hotbar) {
		return new Click(slot, hotbar, ClickType.SWAP);
	}

	static Click take(int slot) {
		return new Click(slot, 0, ClickType.PICKUP);
	}

	static Click half(int slot) {
		return new Click(slot, 1, ClickType.PICKUP);
	}

	static Click shift(int slot) {
		return new Click(slot, 0, ClickType.QUICK_MOVE);
	}

	/** The same slot in the inventory screen's own numbering. */
	public static int menuSlot(int slot) {
		return slot < 9 ? 36 + slot : slot < 36 ? slot : slot == Pockets.OFFHAND ? 45 : 44 - slot;
	}
}
