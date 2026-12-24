package dev.aether.kits;

import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The shortest clicks found that put things where a kit wants them. Which stack goes where is a set of chains and
 * rings of slots. One with a slot the number keys reach takes a click less than it has slots, always swapping with that
 * slot; the others go through an empty hotbar slot or the cursor. Among stacks that do equally well, those are taken
 * that make more and shorter chains. The result is tried out on paper before anyone clicks.
 */
public final class KitPlan {
	private static final int CURSOR = -1;

	/** Slots in the order things move: what lies in one belongs in the next. In a ring the last one feeds the first. */
	private record Chain(int[] slots, boolean ring) {
	}

	private final KitCheck check;
	private final int[] from;

	private KitPlan(KitCheck check) {
		this.check = check;
		from = check.from.clone();
	}

	/** The clicks, or none when everything lies right already. */
	public static List<Click> clicks(KitCheck check) {
		KitPlan plan = new KitPlan(check);
		plan.chooseAmongEquals();
		List<Click> clicks = new ArrayList<>(check.merges);
		Pockets state = check.now.copy();
		plan.move(state, clicks);
		clicks = shorten(check.before, clicks);
		return holds(check, clicks) ? clicks : List.of();
	}

	/** Tries the plan out: every click works, nothing is lost or gained, and nothing stays on the cursor. */
	private static boolean holds(KitCheck check, List<Click> clicks) {
		Pockets state = check.before.copy();
		for (Click click : clicks) if (!state.apply(click)) return false;
		for (int slot = 0; slot < Pockets.SIZE; slot++) {
			if (check.locked[slot] && !ItemStack.matches(state.slots[slot], check.before.slots[slot])) return false;
		}
		return state.cursor.isEmpty() && state.holdsAsMuchAs(check.before);
	}

	// ------------------------------------------------------------------ which of several equal stacks goes where

	private int worth(int slot, int stack) {
		if (stack < 0) return 0;
		int likeness = check.likeness(slot, stack);
		if (likeness >= Likeness.SAME) return likeness * 1000 + Math.min(check.now.slots[stack].getCount(), check.want[slot].getCount());
		return likeness == Likeness.DIFFERENT ? 1000 - Math.min(900, Likeness.distance(check.want[slot], check.now.slots[stack])) : 0;
	}

	private boolean may(int stack, int slot) {
		return stack < 0 || check.mayGo(stack, slot);
	}

	private void chooseAmongEquals() {
		int cost = cost();
		boolean better = cost > 0;
		while (better) {
			better = false;
			for (int a = 0; a < Pockets.SIZE; a++) {
				if (from[a] < 0 || from[a] == a) continue;
				for (int b = 0; b < Pockets.SIZE; b++) {
					if (a == b || from[b] == b || check.want[b].isEmpty() || from[b] >= 0 && b < a) continue;
					int first = from[a], second = from[b];
					// an unserved slot only takes over from one of the same rank that asks for as much
					if (second < 0 && (Pockets.quick(a) != Pockets.quick(b) || Pockets.armor(a) != Pockets.armor(b) || check.want[a].getCount() != check.want[b].getCount())) continue;
					if (!may(second, a) || !may(first, b)) continue;
					if (second < 0 ? worth(b, first) < worth(a, first) : worth(a, second) < worth(a, first) || worth(b, first) < worth(b, second)) continue;
					from[a] = second;
					from[b] = first;
					int tried = cost();
					if (tried < cost) {
						cost = tried;
						better = true;
						if (second < 0) break;
						continue;
					}
					from[a] = first;
					from[b] = second;
				}
				if (from[a] < 0) continue;
				for (int spare = 0; spare < Pockets.SIZE; spare++) {
					int first = from[a];
					if (spare == first || !free(spare) || check.now.slots[spare].isEmpty() || !may(spare, a) || worth(a, spare) < worth(a, first)) continue;
					from[a] = spare;
					int tried = cost();
					if (tried < cost) {
						cost = tried;
						better = true;
					} else from[a] = first;
				}
			}
		}
	}

	/** Whether nobody has claimed what lies there. */
	private boolean free(int stack) {
		for (int source : from) if (source == stack) return false;
		return true;
	}

	private int cost() {
		int cost = 0;
		boolean loose = false, endsEmpty = false;
		for (Chain chain : chains()) {
			int length = chain.slots.length, end = chain.slots[length - 1];
			boolean empty = check.now.slots[end].isEmpty();
			if (reachable(chain) && (chain.ring || empty || !Pockets.armor(chain.slots[0]))) cost += length - 1;
			else if (chain.ring) cost += length + 1;
			else if (length == 2 && empty && Pockets.armor(end)) cost++;
			else {
				cost += length;
				loose = true;
				endsEmpty |= empty;
			}
		}
		return loose && !endsEmpty ? cost + 1 : cost;
	}

	private static boolean reachable(Chain chain) {
		for (int slot : chain.slots) if (Pockets.quick(slot)) return true;
		return false;
	}

	private List<Chain> chains() {
		int[] to = new int[Pockets.SIZE];
		Arrays.fill(to, -1);
		for (int slot = 0; slot < Pockets.SIZE; slot++) if (from[slot] >= 0 && from[slot] != slot) to[from[slot]] = slot;
		boolean[] seen = new boolean[Pockets.SIZE];
		List<Chain> chains = new ArrayList<>();
		int spare = 9;
		for (int slot = 0; slot < Pockets.SIZE; slot++) {
			if (to[slot] < 0 || from[slot] >= 0) continue;
			Chain chain = follow(slot, to, seen, false);
			int[] slots = chain.slots;
			// what comes out at the end goes to where the chain began, but not onto the body or into a hand slot meant for something else
			if ((Pockets.armor(slot) || Pockets.quick(slot) && !check.want[slot].isEmpty()) && !check.now.slots[slots[slots.length - 1]].isEmpty()) {
				while (spare < Pockets.FEET && !(check.now.slots[spare].isEmpty() && from[spare] < 0 && !check.locked[spare])) spare++;
				if (spare < Pockets.FEET) {
					slots = Arrays.copyOf(slots, slots.length + 1);
					slots[slots.length - 1] = spare++;
					chain = new Chain(slots, false);
				}
			}
			chains.add(chain);
		}
		for (int slot = 0; slot < Pockets.SIZE; slot++) if (to[slot] >= 0 && !seen[slot]) chains.add(follow(slot, to, seen, true));
		return chains;
	}

	private static Chain follow(int start, int[] to, boolean[] seen, boolean ring) {
		int[] slots = new int[Pockets.SIZE];
		int length = 0;
		for (int slot = start; slot >= 0 && !seen[slot]; slot = to[slot]) {
			seen[slot] = true;
			slots[length++] = slot;
		}
		return new Chain(Arrays.copyOf(slots, length), ring);
	}

	// ------------------------------------------------------------------ clicks

	private void move(Pockets state, List<Click> clicks) {
		List<Chain> loose = new ArrayList<>(), rings = new ArrayList<>(), awkward = new ArrayList<>();
		for (Chain chain : chains()) {
			boolean endsEmpty = state.slots[chain.slots[chain.slots.length - 1]].isEmpty();
			// what a chain pushes out goes to where it started, and not everything can be worn
			boolean pushesIntoArmor = !chain.ring && !endsEmpty && Pockets.armor(chain.slots[0]);
			if (pushesIntoArmor) awkward.add(chain);
			else if (reachable(chain)) swapAlong(chain, state, clicks);
			else if (chain.ring) rings.add(chain);
			else if (!endsEmpty) loose.add(0, chain);
			else if (chain.slots.length == 2 && Pockets.armor(chain.slots[1]) || Pockets.armor(chain.slots[0])) awkward.add(chain);
			else loose.add(chain);
		}
		if (!loose.isEmpty() && !carry(loose, state, clicks)) for (Chain chain : loose) carry(List.of(chain), state, clicks);
		for (Chain ring : rings) carry(List.of(ring), state, clicks);
		for (Chain chain : awkward) {
			if (carry(List.of(chain), state, clicks) || !Pockets.armor(chain.slots[0]) || chain.slots.length == 2) continue;
			// nowhere to put what comes out at the end: the first piece stays on, the rest still moves up
			Chain rest = new Chain(Arrays.copyOfRange(chain.slots, 1, chain.slots.length), false);
			if (reachable(rest)) swapAlong(rest, state, clicks);
			else carry(List.of(rest), state, clicks);
		}
	}

	/** Every swap with the slot under a number key puts what lies there where it belongs. */
	private static void swapAlong(Chain chain, Pockets state, List<Click> clicks) {
		int[] slots = chain.slots;
		int key = 0;
		while (!Pockets.quick(slots[key])) key++;
		for (int i = 0; i < slots.length; i++) if (slots[i] < 9) key = i;
		for (int step = 1; step < slots.length; step++) {
			Click click = Click.swap(slots[(key + step) % slots.length], slots[key]);
			// what the game would refuse is not clicked either; the rest of the chain stays as it is then
			if (!state.apply(click)) return;
			clicks.add(click);
		}
	}

	/**
	 * Moves chains without a slot the number keys reach, one after another, through an empty hotbar slot, another hotbar
	 * slot or the cursor, whichever takes the fewest clicks. The cursor comes last: a plan interrupted halfway should
	 * leave nothing hanging on it.
	 */
	private boolean carry(List<Chain> chains, Pockets state, List<Click> clicks) {
		List<Integer> carriers = new ArrayList<>();
		for (int i = 0; i < 9; i++) if (state.slots[i].isEmpty() && !check.locked[i]) carriers.add(i);
		for (int i = 8; i >= 0; i--) if (!state.slots[i].isEmpty() && !check.locked[i]) carriers.add(i);
		carriers.add(CURSOR);
		List<Click> best = null;
		Pockets after = null;
		for (int carrier : carriers) {
			Pockets tried = state.copy();
			List<Click> path = new ArrayList<>();
			if (!carryWith(carrier, chains, tried, path) || best != null && path.size() >= best.size()) continue;
			best = path;
			after = tried;
		}
		if (best == null) return false;
		clicks.addAll(best);
		System.arraycopy(after.slots, 0, state.slots, 0, Pockets.SIZE);
		return true;
	}

	private boolean carryWith(int carrier, List<Chain> chains, Pockets state, List<Click> path) {
		ItemStack own = carrier == CURSOR ? ItemStack.EMPTY : state.slots[carrier];
		for (Chain chain : chains) {
			int start = 0;
			if (chain.ring) while (start < chain.slots.length - 1 && Pockets.armor(chain.slots[start])) start++;
			for (int i = 0; i < chain.slots.length; i++) if (!exchange(chain.slots[(start + i) % chain.slots.length], carrier, state, path)) return false;
			if (chain.ring && !exchange(chain.slots[start], carrier, state, path)) return false;
		}
		ItemStack left = carrier == CURSOR ? state.cursor : state.slots[carrier];
		if (left == own || left.isEmpty() && own.isEmpty()) return true;
		int first = chains.get(0).slots[0];
		// the start of the first chain keeps what the carrier held, or is empty
		if (chains.get(0).ring || Pockets.armor(first) && !left.isEmpty()) first = own.isEmpty() ? emptySlot(state) : -1;
		return first >= 0 && exchange(first, carrier, state, path);
	}

	private boolean exchange(int slot, int carrier, Pockets state, List<Click> path) {
		if (carrier == CURSOR && !state.cursor.isEmpty() && !state.slots[slot].isEmpty()
				&& (ItemStack.isSameItemSameComponents(state.cursor, state.slots[slot]) || state.cursor.getItem() instanceof BundleItem)) return false;
		Click click = carrier == CURSOR ? Click.take(slot) : Click.swap(slot, carrier);
		path.add(click);
		return state.apply(click);
	}

	private int emptySlot(Pockets state) {
		for (int i = 9; i < Pockets.FEET; i++) if (state.slots[i].isEmpty() && !check.locked[i]) return i;
		for (int i = 0; i < 9; i++) if (state.slots[i].isEmpty() && !check.locked[i]) return i;
		return -1;
	}

	private static boolean idle(Pockets state, Click first, Click second) {
		Pockets tried = state.copy();
		return tried.apply(first) && tried.apply(second) && tried.matches(state);
	}

	/** Leaves out putting something down only to take it up again, and lets one shift-click do what two or three clicks do. */
	private static List<Click> shorten(Pockets before, List<Click> clicks) {
		List<Click> shorter = new ArrayList<>();
		Pockets state = before.copy();
		for (int i = 0; i < clicks.size(); i++) {
			if (i + 1 < clicks.size() && idle(state, clicks.get(i), clicks.get(i + 1))) {
				i++;
				continue;
			}
			Click shift = Click.shift(clicks.get(i).slot());
			int saved = 0;
			for (int length = 3; length >= 2 && saved == 0; length--) {
				if (!state.cursor.isEmpty() || i + length > clicks.size()) continue;
				Pockets theirs = state.copy(), ours = state.copy();
				boolean works = ours.apply(shift);
				for (int step = i; step < i + length && works; step++) works = theirs.apply(clicks.get(step));
				if (works && ours.matches(theirs)) saved = length;
			}
			Click click = saved > 0 ? shift : clicks.get(i);
			state.apply(click);
			shorter.add(click);
			if (saved > 0) i += saved - 1;
		}
		return shorter;
	}
}
