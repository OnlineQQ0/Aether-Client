package dev.aether.chests;

import it.unimi.dsi.fastutil.Hash;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.List;

/** What makes two stacks the same thing, and what a stack holds inside. */
final class Stacks {
	/** A shulker box holds no other, but a server could send boxes in boxes without an end. */
	static final int DEPTH = 4;

	/** The same item with the same things on it, however many. */
	static final Hash.Strategy<ItemStack> ALIKE = new Hash.Strategy<>() {
		@Override
		public int hashCode(ItemStack stack) {
			// what differs from the plain item is enough and far less than all it has
			return stack == null ? 0 : 31 * stack.getItem().hashCode() + stack.getComponentsPatch().hashCode();
		}

		@Override
		public boolean equals(ItemStack a, ItemStack b) {
			return a == b || a != null && b != null && ItemStack.isSameItemSameComponents(a, b);
		}
	};

	private Stacks() {
	}

	/** Without what comes from use: a worn pickaxe is found together with a new one. */
	static ItemStack unworn(ItemStack stack) {
		boolean damaged = stack.isDamaged(), repaired = stack.getOrDefault(DataComponents.REPAIR_COST, 0) > 0;
		if (!damaged && !repaired) return stack;
		ItemStack fresh = stack.copy();
		if (damaged) fresh.setDamageValue(0);
		if (repaired) fresh.set(DataComponents.REPAIR_COST, 0);
		return fresh;
	}

	/** The stacks in a shulker box or a bundle, as they are: not to be changed. */
	static Iterable<ItemStack> inside(ItemStack stack) {
		ItemContainerContents box = stack.get(DataComponents.CONTAINER);
		if (box != null) return box.nonEmptyItems();
		BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
		return bundle == null ? List.of() : bundle.items();
	}

	/** Whether a stack is the wanted thing (which is unworn) or holds it. */
	static boolean has(ItemStack stack, ItemStack wanted) {
		return has(stack, wanted, DEPTH);
	}

	private static boolean has(ItemStack stack, ItemStack wanted, int depth) {
		if (stack.is(wanted.getItem()) && ItemStack.isSameItemSameComponents(unworn(stack), wanted)) return true;
		if (depth == 0) return false;
		for (ItemStack held : inside(stack)) if (has(held, wanted, depth - 1)) return true;
		return false;
	}
}
