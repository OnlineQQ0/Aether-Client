package dev.aether.launcher

/** A mod that may be the one that crashes the game: what it can't run without, and how likely it is to blame. */
class Suspect(val id: String, val needs: Set<String> = emptySet(), val likely: Double = 1.0)

/**
 * One reason of the crash. With one group in it these mods crash the game by themselves, with several only when they are
 * together. A group is one mod, or a few that need each other in a circle and can't be told apart.
 */
data class Cause(val groups: List<Set<String>>) {
	val mods: List<String> get() = groups.flatten()
}

sealed interface Verdict {
	/** shared: a library that all the causes need, so it may be the library's doing. */
	data class Found(val causes: List<Cause>, val shared: String? = null) : Verdict

	/** The rounds contradict each other or didn't get to the end; likely may be empty. */
	data class Unsure(val likely: List<String>) : Verdict

	/** It doesn't crash even with everything on. */
	data object Quiet : Verdict

	/** It crashes with no mods at all. */
	data object Elsewhere : Verdict
}

/**
 * Finds what crashes the game by switching mods off half by half. It knows nothing of files and games: [crashes] is given
 * the mods to have on and says whether the game crashed with them, or null when it can't be started with that set.
 *
 * The mods stand in a line in which everything comes after what it needs, so any beginning of the line can run by itself.
 * The shortest beginning that crashes ends in a guilty mod. If that mod is harmless alone, it needs another one for the
 * crash, and the line before it is searched again with the first one always on.
 *
 * A crash is proof: whatever is to blame was on. A game that ran proves less, since a crash may come only sometimes. So
 * what is found is checked from the other side, and an answer the rounds contradict is given as a guess.
 *
 * The [last] ones (Fabric API, the client) stay on until the crash comes with nothing else left.
 */
class Halving(suspects: List<Suspect>, last: List<Suspect>, private val crashes: (Set<String>) -> Boolean?) {
	private class Group(val mods: Set<String>, val likely: Double)

	private class GaveUp : Exception()

	private val order: List<Group>
	private val lastOrder: List<Group>
	/** Everything a group can't run without and everything that can't run without it, itself included. */
	private val below = HashMap<Group, Set<Group>>()
	private val above = HashMap<Group, MutableSet<Group>>()
	/** What is on in every round. */
	private var always: Set<Group>
	private val answers = HashMap<Set<Group>, Boolean>()
	/** The rounds contradict each other: the crash doesn't come every time. */
	private var unsteady = false
	private val libraries = HashSet<Group>()
	/** The best guess so far, for when no answer comes of it. */
	private var guess: List<Group> = emptyList()
	private val limit: Int

	/** The round being played, and how many there will be if nothing unexpected turns up. */
	var round = 0
		private set
	var about = 0
		private set

	init {
		order = line(suspects)
		lastOrder = line(last)
		always = lastOrder.toSet()
		limit = 10 + 4 * halvings(order.size + 1)
		about = halvings(order.size) + 3
	}

	private fun halvings(n: Int) = if (n <= 1) 0 else 32 - (n - 1).countLeadingZeroBits()

	/** Puts the mods in a line, the likely ones first, each after what it needs. */
	private fun line(mods: List<Suspect>): List<Group> {
		val byId = mods.associateBy { it.id }
		val reach = byId.mapValues { (id, _) ->
			val reached = linkedSetOf(id)
			val open = ArrayDeque(reached)
			while (open.isNotEmpty()) byId.getValue(open.removeFirst()).needs.forEach { if (it in byId && reached.add(it)) open.add(it) }
			reached
		}
		val groupOf = HashMap<String, Group>()
		for (mod in mods) {
			if (mod.id in groupOf) continue
			val circle = reach.getValue(mod.id).filterTo(linkedSetOf()) { mod.id in reach.getValue(it) }
			val group = Group(circle, circle.sumOf { byId.getValue(it).likely })
			circle.forEach { groupOf[it] = group }
		}
		val line = LinkedHashSet<Group>()
		// what a mod needs reaches less far than the mod itself
		for (group in groupOf.values.distinct().sortedByDescending { it.likely }) {
			reach.getValue(group.mods.first()).map(groupOf::getValue).distinct().sortedBy { reach.getValue(it.mods.first()).size }.forEach(line::add)
		}
		for (group in line) {
			val needed = reach.getValue(group.mods.first()).mapTo(HashSet(), groupOf::getValue)
			below[group] = needed
			needed.forEach { above.getOrPut(it) { HashSet() }.add(group) }
		}
		return line.toList()
	}

	fun find(): Verdict = try {
		search()
	} catch (e: GaveUp) {
		Verdict.Unsure(guess.flatMap { it.mods })
	}

	private fun search(): Verdict {
		if (!crash(order)) return Verdict.Quiet
		val causes = mutableListOf<List<Group>>()
		var pool = order
		while (true) {
			val guilty = narrow(pool)
			if (guilty.isEmpty()) return lastOnes()
			// two mods that seemed to crash only together, and now one of them does it alone
			causes.removeIf { it.containsAll(guilty) }
			causes.add(guilty)
			guess = causes.flatten().distinct()
			if (causes.size > MOST) throw GaveUp()

			val library = if (causes.size > 1) libraryBehind(causes) else null
			if (library != null) {
				causes.clear()
				causes.add(listOf(library))
				libraries.add(library)
			}
			val left = pool.filter { mod -> causes.none { cause -> cause.size == 1 && mod in above.getValue(cause[0]) } }
			// of several that crash together it is enough to take away one, whichever it is
			val without = if (guilty.size == 1) listOf(left) else guilty.map { left - above.getValue(it) }
			expect(without.size)
			val still = without.firstOrNull { it.isNotEmpty() && crash(it) }
			if (still != null) {
				pool = still
				continue
			}
			val narrower = causes.firstNotNullOfOrNull(::doubt) ?: return answer(causes)
			causes.clear()
			pool = narrower
		}
	}

	/**
	 * Looks again at a cause that takes several mods, needed libraries counted. It should crash once more, and none of
	 * its parts should: a rare crash that stayed away at the wrong moment makes a pair out of one mod. Returns the part
	 * that crashed after all.
	 */
	private fun doubt(cause: List<Group>): List<Group>? {
		val whole = together(cause)
		// a library to blame may be fine until something uses it
		if (whole.size == 1 || cause.size > 2 || cause[0] in libraries) return null
		expect(if (cause.size == 1) 2 else cause.size * 2)
		crash(whole, again = true)
		val parts = if (cause.size == 1) listOf(whole - cause[0]) else cause.map { below.getValue(it) }
		// the first mod of several has been on alone before, the others never were
		val looks = parts.flatMapIndexed { i, part -> if (cause.size > 1 && i > 0) listOf(part, part) else listOf(part) }
		return looks.firstOrNull { crash(it, again = true) }?.let { part -> order.filter { it in part } }
	}

	private fun answer(causes: List<List<Group>>): Verdict {
		// a mod that crashed the game with nothing else on is guilty however rarely it does so
		// and three that need each other for it are more often a rare crash of one
		if (causes.any { it.size > 2 } || unsteady && causes.any { together(it).size > 1 }) return Verdict.Unsure(causes.flatten().distinct().flatMap { it.mods })
		val shared = if (causes.size > 1) sharedLibraries(causes).lastOrNull() else null
		return Verdict.Found(causes.map { cause -> Cause(cause.map { it.mods }) }, shared?.mods?.first())
	}

	/** It crashes without a single suspect: now it is the turn of those that were always on. */
	private fun lastOnes(): Verdict {
		guess = lastOrder
		always = emptySet()
		val guilty = narrow(lastOrder)
		return if (guilty.isEmpty()) Verdict.Elsewhere else answer(listOf(guilty))
	}

	private fun together(cause: List<Group>): Set<Group> = cause.flatMapTo(HashSet()) { below.getValue(it) }

	private fun sharedLibraries(causes: List<List<Group>>): List<Group> {
		val shared = causes.map(::together).reduce { a, b -> a intersect b } - causes.flatten().toSet()
		return order.filter { it in shared }
	}

	/** The library to blame when mods crash one after another and all need it: one more mod that needs it crashes as well. */
	private fun libraryBehind(causes: List<List<Group>>): Group? {
		if (causes.any { it.size > 1 }) return null
		val known = causes.map { it[0] }.toSet()
		return sharedLibraries(causes).asReversed().firstOrNull { library ->
			val another = order.firstOrNull { it != library && it in above.getValue(library) && below.getValue(it).none(known::contains) }
			another != null && crash(below.getValue(another))
		}
	}

	/**
	 * The fewest mods out of the pool that bring the crash together; what they need isn't listed. The game is known to
	 * crash with the whole pool. Empty when it crashes with none of it.
	 */
	private fun narrow(pool: List<Group>): List<Group> {
		val guilty = mutableListOf<Group>()
		var rest = pool
		while (true) {
			val on = together(guilty)
			if (guilty.isNotEmpty() && crash(on)) return guilty
			if (rest.isEmpty() && guilty.isEmpty()) return emptyList()
			if (rest.isEmpty() || guilty.size == MOST) throw GaveUp()
			// it runs with the first [good] of the rest and crashes with the first [bad]
			var good = 0
			var bad = rest.size
			while (bad - good > 1) {
				expect(halvings(bad - good) + 2)
				if (bad - good <= FEW && guilty.isEmpty()) guess = rest.subList(good, bad)
				val (split, crashed) = halve(rest, good, bad, on)
				if (crashed) bad = split else good = split
			}
			if (bad == 1 && guilty.isEmpty() && crash(emptySet())) return emptyList()
			guilty.add(rest[bad - 1])
			guess = guilty.toList()
			rest = rest.take(bad - 1)
		}
	}

	/** Tries the place that splits the blame in half, then places away from it if the game can't be started with that set. */
	private fun halve(rest: List<Group>, good: Int, bad: Int, on: Set<Group>): Pair<Int, Boolean> {
		val half = (good until bad).sumOf { rest[it].likely } / 2
		var sum = 0.0
		val middle = (good + 1 until bad).minBy {
			sum += rest[it - 1].likely
			kotlin.math.abs(sum - half)
		}
		val others = listOf(4, 8).flatMap { part -> (1 until part).map { good + (bad - good) * it / part } }
		for (split in (listOf(middle) + others + (good + 1) + (bad - 1)).distinct().filter { it in good + 1 until bad }.take(TRIES)) {
			val crashed = tried(on + rest.take(split)) ?: continue
			return split to crashed
		}
		throw GaveUp()
	}

	private fun crash(on: Collection<Group>, again: Boolean = false) = tried(on.toSet(), again) ?: throw GaveUp()

	/** Whether the game crashes with these on; a set tried before isn't tried again unless asked. */
	private fun tried(on: Set<Group>, again: Boolean = false): Boolean? {
		val whole = on + always
		if (!again) answers[whole]?.let { return it }
		if (round == limit) throw GaveUp()
		round++
		about = maxOf(about, round)
		val crashed = crashes(whole.flatMapTo(LinkedHashSet()) { it.mods }) ?: return null
		// it ran with all of these and more, or it crashed with fewer
		if (answers.any { (other, then) -> then != crashed && if (crashed) other.containsAll(whole) else whole.containsAll(other) }) unsteady = true
		answers[whole] = crashed || answers[whole] == true
		return crashed
	}

	private fun expect(more: Int) {
		about = round + more
	}

	private companion object {
		/** More mods that crash only together, or more separate reasons than this, and the rounds are telling a different story. */
		const val MOST = 4
		const val FEW = 3
		const val TRIES = 5
	}
}
