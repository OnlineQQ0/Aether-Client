package dev.aether.kits;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** The player's real inventory, as the plans see it. */
public final class Carried {
	private Carried() {
	}

	/** A copy: the game changes its own stacks in place. */
	public static Pockets now(Player player) {
		Inventory inventory = player.getInventory();
		ItemStack[] slots = new ItemStack[Pockets.SIZE];
		for (int slot = 0; slot < Pockets.SIZE; slot++) slots[slot] = inventory.getItem(slot).copy();
		Pockets pockets = new Pockets(slots);
		pockets.cursor = player.containerMenu.getCarried().copy();
		return pockets;
	}

	/** Pieces that can't be taken off. */
	public static boolean[] locked(Player player) {
		boolean[] locked = new boolean[Pockets.SIZE];
		for (int slot = Pockets.FEET; slot < Pockets.OFFHAND; slot++) {
			Slot worn = player.inventoryMenu.getSlot(Click.menuSlot(slot));
			locked[slot] = worn.hasItem() && !worn.mayPickup(player) || !worn.isActive();
		}
		return locked;
	}
}
