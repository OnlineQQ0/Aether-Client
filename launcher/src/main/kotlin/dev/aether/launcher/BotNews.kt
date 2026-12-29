package dev.aether.launcher

import com.google.gson.JsonObject
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.EnumMap
import java.util.Properties
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** What the bot reports by itself, each with a switch of its own. */
enum class News(val pref: String, private val ru: String, private val en: String) {
	Kicks("telegramKicks", "Кики и возвраты", "Kicks and returns"),
	Deaths("telegramDeaths", "Смерти", "Deaths"),
	Messages("telegramMessages", "Сообщения мне", "Messages to me"),
	Near("telegramNear", "Игроки рядом", "Players nearby"),
	Crashes("telegramCrashes", "Вылеты и баны", "Crashes and bans");

	val title get() = tr(ru, en)

	companion object {
		fun of(line: Entry): News? = when (line.type) {
			"kick" -> if (line.text("kind") == "ban") Crashes else Kicks
			"back" -> Kicks
			"death" -> Deaths
			"whisper", "mention" -> Messages
			"near" -> Near
			// only what somebody asked for from here and waits to hear about
			"mode" -> if (line.flag("asked")) Kicks else null
			"stuck" -> Kicks
			"away" -> if (line.flag("later")) Kicks else null
			"exit" -> if (line.flag("crashed")) Crashes else null
			"restart" -> Crashes
			else -> null
		}
	}
}

/**
 * Tells the bot's owner what happens in the running games, by reading what their journals gained since the last look.
 * How far each file has been read is kept next to it, together with the lines read but not told yet, so nothing is told
 * twice or lost when the launcher is closed in between.
 */
class BotNews(private val state: LauncherState, private val api: BotApi, private val chat: Long, private val since: Long, private val wayOut: (String) -> JsonObject, private val sent: (IOException?) -> Unit) {
	private val nudges = LinkedBlockingQueue<String>()
	private val feeds = HashMap<String, Feed>()
	private var retryAt = uptime()
	private var pause = 1L
	/** Something couldn't be sent for a while, so what waits may be old by now. */
	private var cutOff = false

	/** The launcher wrote something down about this profile's game, or it has just started. */
	fun look(profile: String) {
		nudges.add(profile)
	}

	/** Until the thread is interrupted. Without running games and with nothing left to tell it sleeps until the next [look]. */
	fun run() {
		var asked = state.profiles().toSet()
		while (true) {
			val running = state.runningGames().keys
			try {
				feeds.values.removeIf { !Files.isDirectory(it.folder) }
				for (profile in asked + running) {
					val folder = Journal.folder(state.gameOf(profile))
					if (Files.isDirectory(folder)) feeds.getOrPut(profile) { Feed(profile, folder) }.read()
				}
				tell()
			} catch (e: RuntimeException) {
				// one bad look must not end the watch for the whole night
				LauncherState.record(e)
				Thread.sleep(60_000)
			}
			val quiet = running.isEmpty() && feeds.values.all { it.waiting.isEmpty() }
			val first = if (quiet) nudges.take() else nudges.poll(LOOK_SECONDS, TimeUnit.SECONDS)
			asked = generateSequence(first) { nudges.poll() }.toSet()
		}
	}

	private fun wanted(line: Entry): Boolean {
		val news = News.of(line) ?: return false
		return line.at >= since && line.at > System.currentTimeMillis() - FORGET && state.flag(news.pref, true)
	}

	/** One profile's journals: how far they are read, and what waits to be told. */
	private inner class Feed(val profile: String, val folder: Path) {
		val waiting = ArrayList<Entry>()
		/** Everything up to this moment comes as one summary. */
		var oldUntil = 0L
		private val flows = EnumMap<Topic, Flow>(Topic::class.java)
		private val seenFile = folder.resolve("telegram.properties")
		private val seen = Properties().apply { runCatching { Files.newInputStream(seenFile).use { load(it) } } }
		private val read = HashMap<String, Long>()
		private var saved: Map<Any, Any> = HashMap(seen)

		fun flow(topic: Topic) = flows.getOrPut(topic) { if (topic == Topic.Message) Flow(5, 60_000, 60_000) else Flow(3, 10 * 60_000, 60 * 60_000) }

		fun read() {
			val today = LocalDate.now()
			for (name in Journal.filesOf(today.minusDays(1)) + Journal.filesOf(today)) {
				val file = folder.resolve(name)
				val length = file.toFile().length()
				val from = read.getOrPut(name) { takeUp(name, file) }
				if (length > from) read[name] = follow(name, file, from, length)
				// someone cleared the file: what it gains from here on is new
				else if (length < from) read[name] = length
			}
			waiting.sortBy { it.at }
			// a flood of messages makes room first, so that a ban in the middle of it isn't lost
			while (waiting.size > MOST_WAITING) waiting.remove(waiting.firstOrNull { News.of(it) == News.Messages } ?: waiting.first())
			save()
		}

		/** Where the last launcher stopped reading this file; the lines it hadn't told come back. */
		private fun takeUp(name: String, file: Path): Long {
			val numbers = seen.getProperty(name)?.split(' ')?.mapNotNull { it.toLongOrNull() } ?: return 0
			val left = numbers.drop(1).toSet()
			if (left.isNotEmpty()) lines(name, file, left.min(), numbers[0]).first.filter { it.start in left }.forEach(::take)
			return numbers.firstOrNull() ?: 0
		}

		private fun follow(name: String, file: Path, from: Long, to: Long): Long {
			val (lines, end) = lines(name, file, from, to)
			lines.forEach(::take)
			return end
		}

		private fun take(line: Entry) {
			if (!wanted(line)) return
			waiting += line
			if (line.at < System.currentTimeMillis() - OLD) oldUntil = maxOf(oldUntil, line.at)
		}

		/** The whole lines of a part of the file, and where the last of them ends: one still being written is left for the next look. */
		private fun lines(name: String, file: Path, from: Long, to: Long): Pair<List<Entry>, Long> {
			val start = maxOf(from, to - MOST_BYTES)
			val bytes = ByteArray((to - start).toInt())
			try {
				RandomAccessFile(file.toFile(), "r").use {
					it.seek(start)
					it.readFully(bytes)
				}
			} catch (e: IOException) {
				return emptyList<Entry>() to from
			}
			val lines = ArrayList<Entry>()
			var begin = 0
			for (i in bytes.indices) if (bytes[i] == '\n'.code.toByte()) {
				Journal.parse(String(bytes, begin, i - begin, Charsets.UTF_8), name, start + begin)?.let { lines += it }
				begin = i + 1
			}
			return lines to start + begin
		}

		fun told(moments: List<Moment>) {
			waiting.removeAll(moments.flatMapTo(HashSet()) { it.lines })
			save()
		}

		private fun save() {
			seen.clear()
			for ((name, end) in read) if (end > 0) seen.setProperty(name, (listOf(end) + waiting.filter { it.file == name }.map { it.start }).joinToString(" "))
			val now = HashMap(seen)
			if (now == saved) return
			try {
				seen.save(seenFile, null)
				saved = now
			} catch (e: IOException) {
				LauncherState.record(e)
			}
		}

		fun forgetOldDays() {
			val yesterday = LocalDate.now().minusDays(1).toString()
			read.keys.removeIf { it < yesterday }
		}
	}

	/** How much of one kind has been told lately. More than a few in a row wait and come as one message, less and less often. */
	private class Flow(private val most: Int, private val window: Long, private val longest: Long) {
		private val told = ArrayDeque<Long>()
		private var storm = 0

		/** How many of the ones ready to tell go out now: none, one by itself, or all in one message. */
		fun now(ready: Int): Int {
			val now = uptime()
			val last = told.lastOrNull() ?: now
			if (storm > 0) return if (now - last < minOf(window shl (storm - 1), longest)) 0 else ready
			val lately = told.count { now - it < window }
			if (lately + ready <= most) return 1
			if (lately == 0) return ready
			storm = 1
			return 0
		}

		fun told(count: Int) {
			told.addLast(uptime())
			while (told.size > most) told.removeFirst()
			if (storm > 0) storm = if (count > 1) minOf(storm + 1, 10) else 0
		}
	}

	private class Message(val text: String, val about: List<Moment>, val flow: Flow?, val keyboard: JsonObject? = null)

	private fun tell() {
		if (uptime() < maxOf(retryAt, api.quietUntil)) return
		for (feed in feeds.values) {
			feed.forgetOldDays()
			feed.waiting.removeIf { !wanted(it) }
			if (cutOff) feed.oldUntil = maxOf(feed.oldUntil, System.currentTimeMillis() - OLD)
			while (feed.waiting.isNotEmpty()) {
				val message = next(feed) ?: break
				if (!send(message)) return
				message.flow?.told(message.about.size)
				feed.told(message.about)
			}
		}
		cutOff = false
	}

	/** False when it has to be tried again later; what Telegram refuses for good counts as sent. */
	private fun send(message: Message): Boolean {
		try {
			api.send(chat, message.text.replace("  ·  ", " · "), message.keyboard)
			pause = 1
			sent(null)
			return true
		} catch (e: IOException) {
			val refused = (e as? BotRefused)?.code
			if (refused != 429) sent(e)
			if (refused in 400..499 && refused != 429 && refused != 401) return true
		}
		cutOff = true
		retryAt = uptime() + pause * 1000
		pause = minOf(pause * 2, 60)
		return false
	}

	private fun next(feed: Feed): Message? {
		val moments = moments(feed.waiting)
		val old = moments.filter { it.entry.at <= feed.oldUntil }
		if (old.isNotEmpty()) return Message(state.naming(feed.profile, summary(old)), old, null)
		// a game that is over adds nothing more, so nothing is worth waiting for
		val over = !state.playing(feed.profile)
		for ((topic, all) in moments.groupBy { it.topic }) {
			val ready = all.filterIndexed { i, moment -> i < all.lastIndex || !hopeful(feed, moment, over) }
			if (ready.isEmpty()) continue
			val flow = feed.flow(topic)
			when (if (over) ready.size else flow.now(ready.size)) {
				0 -> continue
				1 -> return Message(state.naming(feed.profile, text(ready.first())), ready.take(1), flow, leaving(feed, topic))
				else -> return Message(state.naming(feed.profile, joined(topic, ready)), ready, flow, leaving(feed, topic))
			}
		}
		return null
	}

	/** Under the news of somebody near stands the way out. */
	private fun leaving(feed: Feed, topic: Topic) = if (topic == Topic.Near && state.playing(feed.profile)) wayOut(feed.profile) else null

	/** Whether the good end of it may still come: a kick and the way back are one message, so are a crash and the restart. */
	private fun hopeful(feed: Feed, moment: Moment, over: Boolean): Boolean {
		// later than now: the clock was put back since
		if (moment.after != null || System.currentTimeMillis() - moment.entry.at !in 0..HOPE) return false
		return moment.entry.type == "kick" && moment.entry.flag("again") && !over || moment.entry.type == "exit" && state.guarded(feed.profile)
	}

	private fun text(moment: Moment) = if (moment.topic == Topic.Death && moment.entry.text("killer") != null) "⚔ ${moment.text}" else moment.text

	/** Many of one kind in one message. */
	private fun joined(topic: Topic, all: List<Moment>): String {
		if (topic == Topic.Message) {
			var room = 3500
			val fitting = all.map { it.text }.takeLastWhile { line ->
				room -= line.length + 1
				room > 0
			}
			val left = all.size - fitting.size
			return (if (left > 0) tr("Ещё $left\n", "$left more\n") else "") + fitting.joinToString("\n")
		}
		val times = tally(all).joinToString(", ").ifEmpty { return all.last().text }
		val length = span(maxOf(60_000, all.last().entry.at - all.first().entry.at))
		return times + tr(" за $length. В последний раз: ", " in $length. Last: ") + all.last().text
	}

	/** What happened while nobody could tell it: only the counts, except for the bans. */
	private fun summary(old: List<Moment>): String {
		val from = clockOf(old.first())
		if (old.size == 1) return "$from  ·  ${text(old.first())}"
		val messages = old.count { it.topic == Topic.Message }
		val counts = (tally(old) + if (messages > 0) listOf(count(messages, "сообщение", "сообщения", "сообщений", "message", "messages")) else emptyList())
			.ifEmpty { listOf(old.last().text) }
		val bans = old.filter { it.topic == Topic.Ban }.takeLast(3).joinToString("") { "\n" + it.text }
		return tr("С $from до ${clockOf(old.last())}: ", "From $from to ${clockOf(old.last())}: ") + counts.joinToString("  ·  ") + bans
	}

	private fun clockOf(moment: Moment): String {
		val at = Instant.ofEpochMilli(moment.entry.at).atZone(ZoneId.systemDefault())
		return DateTimeFormatter.ofPattern(if (at.toLocalDate() == LocalDate.now()) "HH:mm" else "d.MM HH:mm").format(at)
	}

	private companion object {
		const val LOOK_SECONDS = 2L
		/** Older than this isn't news any more and comes as a summary; after a day it isn't told at all. */
		const val OLD = 5 * 60_000L
		const val FORGET = 24 * 3_600_000L
		const val HOPE = 60_000L
		const val MOST_WAITING = 2000
		const val MOST_BYTES = 8_000_000L
	}
}
