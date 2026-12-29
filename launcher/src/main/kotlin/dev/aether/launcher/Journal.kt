package dev.aether.launcher

import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Executors

/** One line of a journal: when, what, and the fields of its kind. file and start say where the line stands. */
class Entry(val at: Long, val type: String, private val fields: JsonObject, val file: String = "", val start: Long = 0) {
	private fun value(name: String) = fields.get(name)?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive

	fun text(name: String): String? = value(name)?.asString?.takeIf { it.isNotBlank() }

	fun number(name: String): Long? = value(name)?.takeIf { it.isNumber }?.asLong

	fun flag(name: String): Boolean = value(name)?.takeIf { it.isBoolean }?.asBoolean == true
}

/**
 * The journal a profile's game keeps in `config/aether/journal`, one JSON object per line and one file per day. The
 * launcher adds what only it knows (starts, crashes, restarts) to a file of its own next to the client's.
 */
object Journal {
	private val writer = Executors.newSingleThreadExecutor { Thread(it, "aether-journal").apply { isDaemon = true } }

	fun folder(game: Path): Path = game.resolve("config").resolve("aether").resolve("journal")

	/** The names of a day's files: the client's and the launcher's. */
	fun filesOf(day: LocalDate) = listOf("$day.jsonl", "$day-launcher.jsonl")

	/** Adds a line about now, in order with the others and off the calling thread; then, once it is on the disk, calls [written]. */
	fun add(game: Path, type: String, vararg fields: Pair<String, Any?>, written: () -> Unit = {}) {
		val at = System.currentTimeMillis()
		writer.execute {
			val line = JsonObject().apply {
				addProperty("at", at)
				addProperty("type", type)
				for ((name, value) in fields) when (value) {
					null -> Unit
					is Number -> addProperty(name, value)
					is Boolean -> addProperty(name, value)
					else -> addProperty(name, value.toString())
				}
			}
			val day = LocalDate.ofInstant(Instant.ofEpochMilli(at), ZoneId.systemDefault())
			try {
				val file = Files.createDirectories(folder(game)).resolve("$day-launcher.jsonl")
				Files.writeString(file, "$line\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND)
			} catch (e: IOException) {
				LauncherState.record(e)
			}
			written()
		}
	}

	/** Null for a line that isn't one: cut off by a power cut, or not written to its end yet. */
	fun parse(line: String, file: String = "", start: Long = 0): Entry? {
		if (line.isBlank()) return null
		return try {
			val fields = JsonParser.parseString(line) as? JsonObject ?: return null
			val at = fields.get("at")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber } ?: return null
			val type = fields.get("type")?.takeIf { it.isJsonPrimitive } ?: return null
			Entry(at.asLong, type.asString, fields, file, start)
		} catch (e: JsonParseException) {
			null
		} catch (e: NumberFormatException) {
			null
		}
	}
}

/** What a thing that happened is about; each kind has its own colour, its own count and its own switch in Telegram. */
enum class Topic { Quiet, Closed, Kick, Ban, Death, Message, Crash, Near }

/** Something that happened, told in one sentence: a kick together with the way back, a crash with the restart after it. */
class Moment(val topic: Topic, val entry: Entry) {
	var after: Entry? = null
	/** The video of a death. */
	var clip: Path? = null

	val lines get() = listOfNotNull(entry, after)

	val text: String
		get() = when (entry.type) {
			"kick" -> sentences(kicked(), after?.let { tr("Возврат через ", "Back after ") + span(backAfter(it)) } ?: if (entry.flag("again")) tr("Возврата пока нет", "Not back yet") else null)
			"back" -> tr("Снова на сервере через ", "Back on the server after ") + span(backAfter(entry))
			"death" -> listOfNotNull(killed(), place()).joinToString("  ·  ")
			"whisper" -> (entry.text("from")?.let { tr("$it пишет: ", "$it writes: ") } ?: tr("Личное сообщение: ", "Private message: ")) + entry.text("text").orEmpty()
			"mention" -> (entry.text("from")?.let { tr("$it в чате: ", "$it in chat: ") } ?: tr("В чате: ", "In chat: ")) + entry.text("text").orEmpty()
			"exit" -> if (topic == Topic.Closed) closed() else sentences(entry.text("why") ?: tr("Игра вылетела", "The game crashed"), after?.let { tr("Перезапущена", "Started again") })
			"restart" -> tr("Игра перезапущена", "The game was started again")
			"closed", "stop" -> closed()
			"launch", "start" -> tr("Запуск", "Started")
			"join" -> tr("Вход на ", "Joined ") + (entry.text("name") ?: entry.text("server") ?: tr("сервер", "a server"))
			"mode" -> tr("Вход в ", "Got into ") + (entry.text("route") ?: tr("режим", "the mode"))
			"stuck" -> tr("Не вышло попасть в ", "Couldn't get into ") + (entry.text("route") ?: tr("режим", "the mode"))
			"hub" -> tr("Выкинуло в хаб", "Sent back to the hub")
			"near" -> tr("Рядом ", "") + (entry.text("name") ?: tr("игрок", "A player")) + tr("", " is near") + (entry.number("distance")?.let { ", " + count(it.toInt(), "блок", "блока", "блоков", "block", "blocks") } ?: "")
			"away" -> sentences(tr("Выход с сервера", "Left the server"), after?.let { tr("Возврат через ", "Back after ") + span(backAfter(it)) } ?: entry.number("seconds")?.let { tr("Возврат через ", "Back in ") + span(it * 1000L) })
			"left" -> tr("Выход с сервера", "Left the server")
			else -> entry.type
		}

	private fun closed() = tr("Игра закрыта", "The game was closed")

	private fun kicked(): String {
		val what = when (entry.text("kind")) {
			"ban" -> tr("Бан", "Banned")
			"elsewhere" -> tr("Вход с другого места", "Logged in from elsewhere")
			"pack" -> tr("Кик за ресурспак", "Kicked over the resource pack")
			else -> tr("Кик", "Kicked")
		}
		return entry.text("reason")?.let { "$what: $it" } ?: what
	}

	private fun backAfter(back: Entry) = (back.number("seconds") ?: 0) * 1000

	private fun killed(): String {
		val name = entry.text("killer")
		val weapon = entry.text("weapon")?.let { tr(", «$it»", " with $it") } ?: ""
		return when {
			entry.text("killerKind") == "self" -> tr("Смерть от своей руки", "Killed by yourself")
			entry.text("killerKind") == "player" && name != null -> tr("Тебя убил ", "Killed by ") + name + weapon
			name != null -> tr("Смерть: ", "Killed by ") + name + weapon
			else -> CAUSES[entry.text("cause")]?.let { (ru, en) -> tr("Смерть: $ru", "Died: $en") }
				?: entry.text("message") ?: tr("Смерть", "Died")
		}
	}

	private fun place(): String? {
		val (x, y, z) = listOf("x", "y", "z").map { entry.number(it) ?: return null }
		val world = when (entry.text("dimension")) {
			"minecraft:the_nether" -> tr(", Незер", ", the Nether")
			"minecraft:the_end" -> tr(", Край", ", the End")
			else -> ""
		}
		return "$x $y $z$world"
	}

	private companion object {
		/** Deaths nobody else had a hand in, by the game's name of the damage. */
		val CAUSES = mapOf(
			"fall" to ("падение" to "a fall"), "fly_into_wall" to ("врезался в стену" to "flew into a wall"), "lava" to ("лава" to "lava"),
			"in_fire" to ("огонь" to "fire"), "on_fire" to ("огонь" to "fire"), "campfire" to ("огонь" to "fire"), "hot_floor" to ("магма" to "magma"),
			"drown" to ("утонул" to "drowned"), "starve" to ("голод" to "hunger"), "in_wall" to ("задохнулся в стене" to "suffocated in a wall"),
			"cramming" to ("давка" to "crushed in a crowd"), "out_of_world" to ("пустота" to "the void"), "outside_border" to ("граница мира" to "the world border"),
			"explosion" to ("взрыв" to "an explosion"), "bad_respawn_point" to ("взрыв" to "an explosion"), "lightning_bolt" to ("молния" to "lightning"),
			"cactus" to ("кактус" to "a cactus"), "sweet_berry_bush" to ("куст ягод" to "a berry bush"), "freeze" to ("замёрз" to "froze"),
			"magic" to ("зелье" to "a potion"), "indirect_magic" to ("зелье" to "a potion"), "wither" to ("иссушение" to "withering"),
			"stalagmite" to ("сталагмит" to "a stalagmite"), "falling_block" to ("упавший блок" to "a falling block"), "falling_anvil" to ("наковальня" to "an anvil"),
			"falling_stalactite" to ("сталактит" to "a stalactite"),
		)
	}
}

/** The sentences one after another, whatever full stops the first already had. */
private fun sentences(first: String, second: String?) = if (second == null) first else first.trimEnd('.', ' ') + ". " + second

/** What happened, oldest first, put together from the lines in the order of their time. */
fun moments(lines: List<Entry>): List<Moment> {
	val told = ArrayList<Moment>()
	val clips = HashMap<Long, String>()
	var kick: Moment? = null
	var crash: Moment? = null
	// a game's end is written down by the client, by the launcher and by the button, and told once
	var over: Moment? = null
	var launched = false
	fun tell(topic: Topic, line: Entry) = Moment(topic, line).also { told += it }
	for (line in lines) when (line.type) {
		"kick" -> if (line.text("kind") == "ban") tell(Topic.Ban, line) else kick = tell(Topic.Kick, line)
		"back" -> {
			val from = kick
			if (from != null && from.after == null) from.after = line else tell(Topic.Kick, line)
		}
		// left on purpose: the way back belongs to it as well
		"away" -> kick = tell(Topic.Quiet, line)
		"near" -> tell(Topic.Near, line)
		"death" -> tell(Topic.Death, line)
		"replay" -> line.number("death")?.let { at -> line.text("file")?.let { clips[at] = it } }
		"whisper", "mention" -> tell(Topic.Message, line)
		"exit" -> if (line.flag("crashed")) crash = tell(Topic.Crash, line) else if (over == null) over = tell(Topic.Closed, line)
		"stop", "closed" -> if (over == null) over = tell(Topic.Closed, line)
		"restart" -> {
			val from = crash
			if (from != null && from.after == null) from.after = line else tell(Topic.Crash, line)
		}
		"launch", "start" -> {
			if (line.type == "launch" || !launched) tell(Topic.Quiet, line)
			launched = line.type == "launch"
			kick = null
			over = null
		}
		"join", "mode", "hub", "left", "stuck" -> tell(Topic.Quiet, line)
	}
	if (clips.isNotEmpty()) for (moment in told) {
		if (moment.topic == Topic.Death) moment.clip = clips[moment.entry.at]?.takeIf { it.endsWith(".mp4") }?.let { runCatching { Path.of(it) }.getOrNull() }
	}
	return told
}

/** How often things happened, without the ones that didn't: "3 kicks, 3 returns", "2 deaths". */
fun tally(moments: List<Moment>): List<String> {
	val kicks = moments.count { it.topic == Topic.Kick && it.entry.type == "kick" }
	val returns = moments.count { it.topic == Topic.Kick && (it.after ?: it.entry).type == "back" }
	val bans = moments.count { it.topic == Topic.Ban }
	val deaths = moments.count { it.topic == Topic.Death }
	val crashes = moments.count { it.topic == Topic.Crash && it.entry.type == "exit" }
	val near = moments.count { it.topic == Topic.Near }
	return listOfNotNull(
		listOfNotNull(
			if (kicks > 0) count(kicks, "кик", "кика", "киков", "kick", "kicks") else null,
			if (returns > 0) count(returns, "возврат", "возврата", "возвратов", "return", "returns") else null,
		).joinToString(", ").ifEmpty { null },
		if (bans > 0) count(bans, "бан", "бана", "банов", "ban", "bans") else null,
		if (deaths > 0) count(deaths, "смерть", "смерти", "смертей", "death", "deaths") else null,
		if (crashes > 0) count(crashes, "вылет", "вылета", "вылетов", "crash", "crashes") else null,
		if (near > 0) count(near, "игрок рядом", "игрока рядом", "игроков рядом", "player nearby", "players nearby") else null,
	)
}
