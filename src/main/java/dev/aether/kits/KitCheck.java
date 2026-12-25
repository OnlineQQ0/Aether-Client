package dev.aether.kits;

import dev.aether.ui.L;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * What a player carries held against a kit: which stack belongs in which slot, and what is short. The hand slots are
 * served first, then what is worn, then the backpack. Partial stacks that make up a full one are put together here on
 * paper, and the clicks that do it are kept for {@link KitPlan}.
 */
public final class KitCheck {
	public enum Grade {MISSING, SHORT, DIFFERENT}

	/** Something the kit asks for and doesn't have: how much is lacking, or in what a stand-in differs. */
	public record Lack(ItemStack want, int amount, Grade grade, String difference) {
	}

	public enum Mark {NONE, MISSING, SHORT, DIFFERENT, AWAY}

	private static final int[] ORDER = {0, 1, 2, 3, 4, 5, 6, 7, 8, 40, 39, 38, 37, 36, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32, 33, 34, 35};

	private static final int BACKPACK = 2;

	final ItemStack[] want;
	final boolean[] locked;
	final Pockets before;
	/** The slots once partial stacks are put together, starting with nothing on the cursor, and the clicks that got there. */
	final Pockets now;
	final List<Click> merges = new ArrayList<>();
	/** The slot whose stack belongs in this one, or -1. */
	final int[] from = new int[Pockets.SIZE];
	/** The {@link Likeness} of what lies in the second slot to what the first one asks for. */
	private final int[][] likeness = new int[Pockets.SIZE][Pockets.SIZE];
	private final boolean[] used = new boolean[Pockets.SIZE], served = new boolean[Pockets.SIZE];

	private final List<Lack> lacks = new ArrayList<>();
	private final Mark[] marks = new Mark[Pockets.SIZE];
	private final String[] notes = new String[Pockets.SIZE];

	/** Locked slots are left as they are: a piece that can't be taken off. */
	public KitCheck(ItemStack[] want, Pockets have, boolean[] locked) {
		this.want = want;
		this.locked = locked;
		before = have;
		now = new Pockets(have.slots);
		for (int slot = 0; slot < Pockets.SIZE; slot++) {
			for (int i = 0; i < Pockets.SIZE; i++) likeness[slot][i] = Likeness.of(want[slot], have.slots[i]);
		}
		Arrays.fill(from, -1);
		// a stand-in in the hand or on the body is worth more than the same thing lying right in the backpack
		serve(false);
		serve(true);
		tally();
		marks();
	}

	private void serve(boolean backpack) {
		for (int slot : ORDER) {
			if (rank(slot) == BACKPACK != backpack) continue;
			int best = bestFor(slot);
			served[slot] = true;
			if (best < 0) continue;
			from[slot] = best;
			used[best] = true;
			fillUp(slot, best);
		}
		for (int slot : ORDER) if (rank(slot) == BACKPACK == backpack && !want[slot].isEmpty() && !locked[slot] && !Pockets.armor(slot)) share(slot);
		for (int slot : ORDER) {
			int standIn = rank(slot) == BACKPACK != backpack || from[slot] >= 0 ? -1 : closestTo(slot);
			if (standIn < 0) continue;
			from[slot] = standIn;
			used[standIn] = true;
		}
	}

	int likeness(int slot, int stack) {
		return likeness[slot][stack];
	}

	boolean unused(int slot) {
		return !used[slot] && !now.slots[slot].isEmpty();
	}

	/** Whether the stack in one slot may go to another at all. */
	boolean mayGo(int stack, int slot) {
		if (stack == slot) return true;
		if (locked[stack] || locked[slot]) return false;
		return !Pockets.armor(slot) || Pockets.fits(slot, now.slots[stack]) && now.slots[stack].getCount() == 1 && (!binds(now.slots[stack]) || binds(want[slot]));
	}

	/** Put on, it can't be taken off again: nobody asked for that when the kit has none. */
	private static boolean binds(ItemStack stack) {
		return EnchantmentHelper.has(stack, EnchantmentEffectComponents.PREVENT_ARMOR_CHANGE);
	}

	private int bestFor(int slot) {
		if (want[slot].isEmpty()) return -1;
		int wanted = want[slot].getCount(), best = -1;
		long bestRank = 0;
		for (int i = 0; i < Pockets.SIZE; i++) {
			ItemStack stack = now.slots[i];
			if (used[i] || stack.isEmpty() || likeness[slot][i] < Likeness.SAME || !mayGo(i, slot) || keeps(i, slot)) continue;
			int count = stack.getCount();
			long rank = Math.min(wanted, count >= wanted ? count : reach(i));
			rank = rank << 1 | (likeness[slot][i] == Likeness.TWIN ? 1 : 0);
			rank = rank << 1 | (count >= wanted ? 1 : 0);
			rank = rank << 1 | (i == slot ? 1 : 0);
			rank = rank << 1 | (atHome(i) ? 0 : 1);
			// of those that are enough the smallest: a big one is of more use where much is asked for
			rank = rank << 8 | (count >= wanted ? 255 - Math.min(count, 254) : Math.min(count, 255));
			if (rank <= bestRank) continue;
			bestRank = rank;
			best = i;
		}
		return best;
	}

	/** How big a stack gets with everything that can be put on it. */
	private int reach(int slot) {
		int count = 0;
		for (int i = 0; i < Pockets.SIZE; i++) {
			if (i == slot || !used[i] && !locked[i] && ItemStack.isSameItemSameComponents(now.slots[i], now.slots[slot])) count += now.slots[i].getCount();
		}
		return Math.min(count, now.slots[slot].getMaxStackSize());
	}

	/** A stack that already lies right in a slot whose turn hasn't come yet: others are taken before it. */
	private boolean atHome(int stack) {
		return !served[stack] && !now.slots[stack].isEmpty() && likeness[stack][stack] >= Likeness.SAME;
	}

	/** Only the hand slots and what is worn take from a slot that is right already; the backpack leaves itself alone. */
	private boolean keeps(int stack, int slot) {
		return stack != slot && atHome(stack) && rank(slot) >= rank(stack);
	}

	private static int rank(int slot) {
		return Pockets.quick(slot) ? 0 : Pockets.armor(slot) ? 1 : BACKPACK;
	}

	private void fillUp(int slot, int stack) {
		// a pumpkin or a head that is worn stays a single one
		if (locked[stack] || Pockets.armor(slot) || Pockets.armor(stack)) return;
		int wanted = Math.min(want[slot].getCount(), now.slots[stack].getMaxStackSize());
		while (now.slots[stack].getCount() < wanted) {
			int feeder = feederFor(slot, stack, wanted);
			if (feeder < 0 || !merge(Click.take(feeder))) return;
			boolean added = merge(Click.take(stack));
			if (!now.cursor.isEmpty()) merge(Click.take(feeder));
			if (!added) return;
		}
	}

	private int feederFor(int slot, int stack, int wanted) {
		int missing = wanted - now.slots[stack].getCount(), room = now.slots[stack].getMaxStackSize() - now.slots[stack].getCount(), best = -1, bestRank = -1;
		for (int i = 0; i < Pockets.SIZE; i++) {
			if (i == stack || used[i] || locked[i] || keeps(i, slot) || !ItemStack.isSameItemSameComponents(now.slots[i], now.slots[stack])) continue;
			int count = now.slots[i].getCount();
			int rank = (atHome(i) ? 0 : 1024) + (count >= missing ? 512 : 0) + (count >= missing && count <= room ? 256 : 0) + Math.min(count, 255);
			if (rank <= bestRank) continue;
			bestRank = rank;
			best = i;
		}
		return best;
	}

	private boolean merge(Click click) {
		if (!now.apply(click)) return false;
		merges.add(click);
		return true;
	}

	/** Half of a stack that holds enough for two goes to a slot that has less than half of what it should. */
	private void share(int slot) {
		int own = from[slot], held = own < 0 ? 0 : now.slots[own].getCount(), enough = (want[slot].getCount() + 1) / 2;
		if (held >= enough || own >= 0 && (locked[own] || Pockets.armor(own))) return;
		for (int other : ORDER) {
			int stack = from[other];
			if (stack < 0 || stack == own || locked[stack] || likeness[slot][stack] < Likeness.SAME) continue;
			int count = now.slots[stack].getCount();
			if (count < 2 || count / 2 < want[other].getCount() || held + (count + 1) / 2 < enough) continue;
			if (own >= 0) {
				if (!ItemStack.isSameItemSameComponents(now.slots[own], now.slots[stack])) continue;
				merge(Click.half(stack));
				merge(Click.take(own));
				if (!now.cursor.isEmpty()) merge(Click.take(stack));
				return;
			}
			int place = now.slots[slot].isEmpty() ? slot : emptySlot();
			if (place < 0) return;
			merge(Click.half(stack));
			merge(Click.take(place));
			for (int i = 0; i < Pockets.SIZE; i++) likeness[i][place] = likeness[i][stack];
			from[slot] = place;
			used[place] = true;
			return;
		}
	}

	private int emptySlot() {
		for (int i = 9; i < Pockets.FEET; i++) if (now.slots[i].isEmpty() && want[i].isEmpty()) return i;
		return -1;
	}

	private int closestTo(int slot) {
		int best = -1, bestDistance = Integer.MAX_VALUE;
		for (int i = 0; i < Pockets.SIZE; i++) {
			if (used[i] || likeness[slot][i] != Likeness.DIFFERENT || !mayGo(i, slot) || atHome(i) && Pockets.armor(i)) continue;
			int distance = Likeness.distance(want[slot], now.slots[i]);
			if (distance > bestDistance || distance == bestDistance && i != slot) continue;
			// it does for the slot it lies in just as well
			if (i != slot && from[i] < 0 && likeness[i][i] == Likeness.DIFFERENT && rank(i) == rank(slot) && Likeness.distance(want[i], now.slots[i]) <= distance) continue;
			bestDistance = distance;
			best = i;
		}
		return best;
	}

	// ------------------------------------------------------------------ what is short

	/** Slots that ask for the same thing count together. */
	private static final class Group {
		final int first;
		int lacking, spare;
		boolean some;

		Group(int first) {
			this.first = first;
		}
	}

	private final Group[] groups = new Group[Pockets.SIZE];

	private void tally() {
		List<Group> found = new ArrayList<>();
		List<Lack> different = new ArrayList<>();
		for (int slot : ORDER) {
			if (want[slot].isEmpty()) continue;
			int stack = from[slot];
			if (stack >= 0 && likeness[slot][stack] == Likeness.DIFFERENT) {
				String difference = Likeness.difference(want[slot], now.slots[stack]);
				different.add(new Lack(want[slot], want[slot].getCount(), Grade.DIFFERENT, difference));
				continue;
			}
			Group group = null;
			for (Group known : found) if (Likeness.of(want[known.first], want[slot]) >= Likeness.SAME) group = known;
			if (group == null) found.add(group = new Group(slot));
			groups[slot] = group;
			int count = stack < 0 ? 0 : now.slots[stack].getCount();
			group.some |= count > 0;
			group.lacking += Math.max(0, want[slot].getCount() - count);
			group.spare += Math.max(0, count - want[slot].getCount());
		}
		for (int i = 0; i < Pockets.SIZE; i++) if (unused(i)) spare(now.slots[i], found);
		// what is held by the cursor right now isn't lost either
		spare(before.cursor, found);
		for (Group group : found) {
			group.lacking = Math.max(0, group.lacking - group.spare);
			if (group.lacking > 0) lacks.add(new Lack(want[group.first], group.lacking, group.some ? Grade.SHORT : Grade.MISSING, null));
		}
		lacks.sort(Comparator.comparing(Lack::grade));
		lacks.addAll(different);
	}

	private void spare(ItemStack stack, List<Group> groups) {
		for (Group group : groups) {
			if (Likeness.of(want[group.first], stack) < Likeness.SAME) continue;
			group.spare += stack.getCount();
			group.some = true;
			return;
		}
	}

	private void marks() {
		Arrays.fill(marks, Mark.NONE);
		for (int slot = 0; slot < Pockets.SIZE; slot++) {
			if (want[slot].isEmpty()) continue;
			int stack = from[slot];
			boolean lacking = groups[slot] != null && groups[slot].lacking > 0;
			ItemStack lying = before.slots[slot];
			if (likeness[slot][slot] >= Likeness.SAME && !lying.isEmpty()) {
				int tooFew = want[slot].getCount() - lying.getCount();
				if (tooFew <= 0 || !lacking) continue;
				marks[slot] = Mark.SHORT;
				notes[slot] = L.tr("aether.kits.short", "%s short", tooFew);
			} else if (stack == slot && !lying.isEmpty()) {
				marks[slot] = Mark.DIFFERENT;
			} else {
				marks[slot] = stack < 0 && lacking ? Mark.MISSING : Mark.AWAY;
				if (!lying.isEmpty()) notes[slot] = L.tr("aether.kits.belongs", "Kit: %s", want[slot].getHoverName().getString());
			}
		}
		for (int slot = 0; slot < Pockets.SIZE; slot++) {
			int stack = from[slot];
			if (stack < 0 || likeness[slot][stack] != Likeness.DIFFERENT) continue;
			// wherever it lies: its own tooltip says why it isn't quite the one
			if (stack == slot || marks[stack] == Mark.NONE) marks[stack] = Mark.DIFFERENT;
			notes[stack] = Likeness.difference(want[slot], now.slots[stack]);
		}
	}

	/** What the kit lacks, the most important first: missing, then short, then different. */
	public List<Lack> lacks() {
		return lacks;
	}

	public Mark mark(int slot) {
		return marks[slot];
	}

	/** One line for the tooltip of what lies in a marked slot, or null. */
	public String note(int slot) {
		return notes[slot];
	}

	public boolean anythingToMove() {
		if (!merges.isEmpty()) return true;
		for (int slot = 0; slot < Pockets.SIZE; slot++) if (from[slot] >= 0 && from[slot] != slot) return true;
		return false;
	}
}
