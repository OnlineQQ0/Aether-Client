package dev.aether.launcher

import kotlin.math.abs
import kotlin.math.sqrt

/** A mod for the search: what it can't run without, and what part of a frame its own code took in the recorded round. */
class Priced(val id: String, val needs: Set<String> = emptySet(), val share: Double = 0.0)

/**
 * What a frame takes with and without some mods, in milliseconds. A cost below nothing means the mods save time. It is
 * [sure] when it stands out from how far the same game drifts from one start to the next.
 */
class Price(val off: Set<String>, val with: Double, val without: Double, val sure: Boolean) {
	val cost: Double get() = with - without

	/** Frames a second gained without them. */
	val gain: Double get() = 1000 / without - 1000 / with
}

/**
 * Finds which mods cost the most frames by measuring the same scene without them. It knows nothing of files and games:
 * [measure] is given the mods to leave out and says how many milliseconds a frame took, or null when the game can't run
 * like that.
 *
 * One start of the game differs from the next by several percent, so a round without a mod is compared with the rounds
 * around it that had everything on, and the drift between those tells how large a difference means anything. The mods
 * whose code took the largest part of a frame are left out one by one. All the others go together, because what the video
 * card or the game itself does for a mod doesn't show in its own code: when that round is faster, it is split in halves.
 */
class FrameSearch(private val mods: List<Priced>, private val keep: Set<String>, private val measure: (Set<String>) -> Double?) {
	private class Round(val at: Int, val off: Set<String>, val ms: Double)

	private val byId = mods.associateBy { it.id }
	private val rounds = ArrayList<Round>()

	/** The round being played, and how many there will be if nothing unexpected turns up. */
	var round = 0
		private set
	var about = 0
		private set

	/** A mod and everything that can't run without it; null when that takes something the search has to keep. */
	private fun with(id: String): Set<String>? {
		val off = hashSetOf(id)
		while (mods.any { it.id !in off && it.needs.any(off::contains) && off.add(it.id) }) Unit
		return off.takeIf { it.none(keep::contains) }
	}

	fun find(): List<Price> {
		val free = mods.filter { it.id !in keep }.mapNotNull { mod -> with(mod.id)?.let { mod to it } }
		// a library goes with the mods that need it; alone it has nothing to do
		val alone = free.sortedByDescending { it.first.share }.filter { it.first.share >= WORTH_A_LOOK }.map { it.second }.distinct().take(MOST_ALONE)
		val rest = free.map { it.second }.filter { off -> alone.none { it.containsAll(off) } }.flatten().toSet()
		about = 2 + alone.size + (if (rest.isEmpty()) 0 else 1) + (alone.size + 1) / EVERY
		if (!all()) return emptyList()
		for (off in alone) without(off)
		if (rest.isNotEmpty()) split(rest, free.map { it.second }.filter { rest.containsAll(it) })
		if (rounds.last().off.isNotEmpty()) all()
		confirm()
		return prices()
	}

	/** Several mods at once; while leaving them out makes the game clearly faster, the half that does it is looked for. */
	private fun split(off: Set<String>, parts: List<Set<String>>) {
		if (rounds.none { it.off == off } && without(off) == null) return
		val price = price(off)
		if (price.cost <= threshold(price.with) || parts.size < 2 || round >= MOST_ROUNDS) return
		about = maxOf(about, round + 3)
		parts.chunked((parts.size + 1) / 2).forEach { half -> split(half.flatten().toSet(), half) }
	}

	/** A difference that only just stands out is measured again, and so is a baseline next to it. */
	private fun confirm() {
		val doubtful = rounds.filter { it.off.isNotEmpty() }.map { it.off }.distinct().map(::price)
			.filter { abs(it.cost) > threshold(it.with) / 2 && abs(it.cost) < threshold(it.with) * 2 }.sortedByDescending { it.cost }.take(MOST_AGAIN)
		if (doubtful.isEmpty()) return
		about = round + doubtful.size + 1
		doubtful.forEach { play(it.off) }
		all()
	}

	private fun all() = play(emptySet()) != null

	private fun without(off: Set<String>): Double? {
		if (rounds.takeLast(EVERY).none { it.off.isEmpty() }) all()
		return play(off)
	}

	private fun play(off: Set<String>): Double? {
		round++
		about = maxOf(about, round)
		return measure(off)?.also { rounds += Round(round, off, it) }
	}

	/** What a frame took with everything on at about that time: between the rounds before and after. */
	private fun baseline(at: Int): Double {
		val before = rounds.lastOrNull { it.off.isEmpty() && it.at <= at }
		val after = rounds.firstOrNull { it.off.isEmpty() && it.at >= at }
		if (before == null || after == null || before === after) return (before ?: after)!!.ms
		return before.ms + (after.ms - before.ms) * (at - before.at) / (after.at - before.at)
	}

	/** The smallest difference that is more than chance. */
	private fun threshold(ms: Double): Double {
		val base = rounds.filter { it.off.isEmpty() }.map { it.ms }
		val mean = base.average()
		val spread = if (base.size < 2) 0.0 else sqrt(base.sumOf { (it - mean) * (it - mean) } / (base.size - 1)) / mean
		return ms * maxOf(LEAST, 2.5 * spread)
	}

	private fun price(off: Set<String>): Price {
		val played = rounds.filter { it.off == off }
		val with = played.map { baseline(it.at) }.average()
		val without = played.map { it.ms }.average()
		return Price(off, with, without, abs(with - without) > threshold(with) / sqrt(played.size.toDouble()))
	}

	/** The mods that make a difference. A set that was split is left out when a smaller one in it already explains it. */
	private fun prices(): List<Price> {
		val all = rounds.filter { it.off.isNotEmpty() }.map { it.off }.distinct().map(::price).filter { it.sure }
		return all.filter { one -> all.none { it.off.size < one.off.size && one.off.containsAll(it.off) } }.sortedByDescending { it.cost }
	}

	private companion object {
		/** Below this part of a frame a mod goes with the rest. */
		const val WORTH_A_LOOK = 0.02
		const val MOST_ALONE = 6
		const val MOST_AGAIN = 3
		/** At least every so many rounds everything is on. */
		const val EVERY = 3
		/** After so many nothing is split any further: many mods that cost a little each would go on for hours. */
		const val MOST_ROUNDS = 20
		const val LEAST = 0.05
	}
}
