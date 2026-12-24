package dev.aether.kits;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.Equippable;

import java.util.Arrays;

/**
 * What a player carries and wears, and the cursor, on paper: it answers clicks the way the game's own inventory does, so
 * a plan can be tried out before the first real click. Stacks in it are never changed, only replaced.
 */
public final class Pockets {
	public static final int SIZE = 41, FEET = 36, OFFHAND = 40;

	final ItemStack[] slots;
	ItemStack cursor = ItemStack.EMPTY;

	public Pockets(ItemStack[] slots) {
		this.slots = slots.clone();
	}

	Pockets copy() {
		Pockets copy = new Pockets(slots);
		copy.cursor = cursor;
		return copy;
	}

	public ItemStack get(int slot) {
		return slots[slot];
	}

	public ItemStack cursor() {
		return cursor;
	}

	static boolean armor(int slot) {
		return slot >= FEET && slot < OFFHAND;
	}

	/** Slots the number keys and the off hand key reach. */
	static boolean quick(int slot) {
		return slot < 9 || slot == OFFHAND;
	}

	static boolean fits(int slot, ItemStack stack) {
		if (!armor(slot)) return true;
		Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
		return equippable != null && worn(equippable) == slot && equippable.canBeEquippedBy(EntityType.PLAYER);
	}

	/** The slot a piece is worn in, or -1. */
	private static int worn(Equippable equippable) {
		if (equippable == null) return -1;
		if (equippable.slot() == EquipmentSlot.OFFHAND) return OFFHAND;
		return equippable.slot().getType() == EquipmentSlot.Type.HUMANOID_ARMOR ? FEET + equippable.slot().getIndex() : -1;
	}

	private static int room(int slot, ItemStack stack) {
		return armor(slot) ? 1 : stack.getMaxStackSize();
	}

	private static ItemStack counted(ItemStack stack, int count) {
		return count <= 0 ? ItemStack.EMPTY : stack.copyWithCount(count);
	}

	/** Does the click; false when the game would refuse it, or do something this doesn't cover, and nothing changed here. */
	boolean apply(Click click) {
		return switch (click.type()) {
			case SWAP -> swap(click.slot(), click.button());
			case PICKUP -> click(click.slot(), click.button() == 1);
			case QUICK_MOVE -> shift(click.slot());
			default -> false;
		};
	}

	private boolean swap(int slot, int hotbar) {
		ItemStack there = slots[slot], here = slots[hotbar];
		if (!cursor.isEmpty() || slot == hotbar || there.isEmpty() && here.isEmpty()) return false;
		if (!here.isEmpty() && (!fits(slot, here) || here.getCount() > room(slot, here))) return false;
		slots[slot] = here;
		slots[hotbar] = there;
		return true;
	}

	private boolean click(int slot, boolean right) {
		ItemStack there = slots[slot];
		if (cursor.isEmpty()) {
			// a right click on a bundle takes something out of it
			if (there.isEmpty() || right && there.getItem() instanceof BundleItem) return false;
			int taken = right ? (there.getCount() + 1) / 2 : there.getCount();
			cursor = counted(there, taken);
			slots[slot] = counted(there, there.getCount() - taken);
			return true;
		}
		if (!fits(slot, cursor)) return false;
		if (there.isEmpty() || ItemStack.isSameItemSameComponents(there, cursor)) {
			if (right && cursor.getItem() instanceof BundleItem) return false;
			int placed = Math.min(right ? 1 : cursor.getCount(), room(slot, cursor) - there.getCount());
			if (placed <= 0) return false;
			slots[slot] = counted(cursor, there.getCount() + placed);
			cursor = counted(cursor, cursor.getCount() - placed);
			return true;
		}
		// one over the other: a bundle would swallow it
		if (cursor.getItem() instanceof BundleItem || there.getItem() instanceof BundleItem || cursor.getCount() > room(slot, cursor)) return false;
		slots[slot] = cursor;
		cursor = there;
		return true;
	}

	private boolean shift(int slot) {
		if (!cursor.isEmpty() || slots[slot].isEmpty()) return false;
		int before = slots[slot].getCount(), left;
		do {
			left = slots[slot].getCount();
			moveAway(slot);
		} while (!slots[slot].isEmpty() && slots[slot].getCount() < left);
		return slots[slot].getCount() < before;
	}

	private void moveAway(int slot) {
		int worn = worn(slots[slot].get(DataComponents.EQUIPPABLE));
		if (!armor(slot) && worn >= 0 && slots[worn].isEmpty()) moveTo(slot, worn, worn + 1);
		else if (armor(slot) || slot == OFFHAND) {
			moveTo(slot, 9, 45);
		} else if (slot < 9) moveTo(slot, 9, 36);
		else moveTo(slot, 36, 45);
	}

	/** Into slots {@code from} to {@code to}, where 36 to 44 stand for the hotbar after the main part, as on the screen. */
	private void moveTo(int slot, int from, int to) {
		boolean equipping = to == from + 1;
		ItemStack moving = slots[slot];
		if (moving.isStackable()) {
			for (int i = from; i < to && !moving.isEmpty(); i++) {
				int target = !equipping && i >= 36 ? i - 36 : i;
				ItemStack there = slots[target];
				if (there.isEmpty() || !ItemStack.isSameItemSameComponents(there, moving)) continue;
				int placed = Math.min(moving.getCount(), room(target, there) - there.getCount());
				if (placed <= 0) continue;
				slots[target] = counted(there, there.getCount() + placed);
				moving = counted(moving, moving.getCount() - placed);
			}
		}
		for (int i = from; i < to && !moving.isEmpty(); i++) {
			int target = !equipping && i >= 36 ? i - 36 : i;
			if (!slots[target].isEmpty() || !fits(target, moving)) continue;
			int placed = Math.min(moving.getCount(), room(target, moving));
			slots[target] = counted(moving, placed);
			moving = counted(moving, moving.getCount() - placed);
			break;
		}
		slots[slot] = moving;
	}

	boolean matches(Pockets other) {
		if (!ItemStack.matches(cursor, other.cursor)) return false;
		for (int i = 0; i < SIZE; i++) if (!ItemStack.matches(slots[i], other.slots[i])) return false;
		return true;
	}

	/** Whether the same things are in both, wherever they lie. */
	boolean holdsAsMuchAs(Pockets other) {
		ItemStack[] mine = Arrays.copyOf(slots, SIZE + 1), theirs = Arrays.copyOf(other.slots, SIZE + 1);
		mine[SIZE] = cursor;
		theirs[SIZE] = other.cursor;
		for (ItemStack kind : mine) if (!kind.isEmpty() && count(mine, kind) != count(theirs, kind)) return false;
		for (ItemStack kind : theirs) if (!kind.isEmpty() && count(mine, kind) != count(theirs, kind)) return false;
		return true;
	}

	private static int count(ItemStack[] stacks, ItemStack kind) {
		int count = 0;
		for (ItemStack stack : stacks) if (ItemStack.isSameItemSameComponents(stack, kind)) count += stack.getCount();
		return count;
	}
}
