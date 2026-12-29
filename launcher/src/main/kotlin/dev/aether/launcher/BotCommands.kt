package dev.aether.launcher

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.io.IOException
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * What the bot's owner can ask of the running games: how they are, a picture, eco mode, another mode of the server,
 * leaving it for a while and closing the game. Nothing here starts a program, writes into a chat or reads a game's files.
 */
class BotCommands(private val state: LauncherState, private val api: BotApi, private val chat: Long) {
	private enum class Command(val word: String, private val ru: String, private val en: String) {
		Status("/status", "Статус", "Status"), Shot("/shot", "Снимок", "Picture"), Mode("/mode", "Режим", "Mode"), Eco("/eco", "Эко", "Eco"),
		Leave("/leave", "Выйти", "Leave"), Stop("/stop", "Стоп", "Stop"), Back("/back", "Вернуться", "Come back");

		val label get() = tr(ru, en)

		fun about(russian: Boolean) = when (this) {
			Status -> if (russian) "Где игра и как она" else "Where the game is and how it does"
			Shot -> if (russian) "Снимок игры" else "A picture of the game"
			Mode -> if (russian) "Перейти в другой режим" else "Go to another mode"
			Eco -> if (russian) "Эко-режим" else "Eco mode"
			Leave -> if (russian) "Выйти с сервера на время" else "Leave the server for a while"
			Stop -> if (russian) "Закрыть игру" else "Close the game"
			Back -> if (russian) "Вернуться на сервер" else "Come back to the server"
		}

		/** The keyboard in the chat may still be in the other language. */
		fun isIn(text: String) = text.substringBefore(' ').substringBefore('@').lowercase() == word || text == ru || text == en
	}

	/**
	 * A button under a message, good for one press within its time. sure: the press is the answer to "Close the game?".
	 * with: what the command needs besides, the seconds of an absence or the name of a mode.
	 */
	private class Button(val command: Command, val profile: String, val sure: Boolean, val until: Long, val with: String? = null)

	/** By message id, the buttons of each question asked. The news come with some as well, from their own thread. */
	private val asked = ConcurrentHashMap<String, Map<String, Button>>()
	/** The game a number typed into the chat is meant for, after "Where to?". */
	private var numberFor: Button? = null

	/** Answers one message of the owner; anything but the commands gets no answer. */
	fun message(text: String) {
		if (text == "/start") return say(tr("Готово. Сюда будут приходить события игр", "Done. What happens in your games will come here"), keyboard())
		val number = numberFor?.takeIf { it.until > uptime() && NUMBER.matches(text.trim()) && state.playing(it.profile) }
		numberFor = null
		if (number != null) return carryOut(Button(Command.Mode, number.profile, true, number.until, text.trim().removePrefix("#")), null)
		val command = Command.entries.firstOrNull { it.isIn(text) } ?: return
		val games = games()
		when {
			games.isEmpty() -> say(tr("Игры не запущены", "No games are running"))
			command == Command.Status -> say(status(games), keyboard())
			games.size > 1 -> say(tr("Какая игра?", "Which game?"), buttons(games.map { Button(command, it, false, expiry()) to nameOf(it) + if (state.eco(it)) tr(" · эко", " · eco") else "" }))
			else -> carryOut(Button(command, games.single(), false, expiry()), null)
		}
	}

	fun button(pressed: String, message: Long, id: String) {
		try {
			api.pressed(id)
		} catch (e: BotRefused) {
			// only the little clock on the button; a press that waited for long can't be confirmed any more
		}
		val question = asked.entries.firstOrNull { pressed in it.value }
		if (question != null) asked.remove(question.key)
		val button = question?.value?.get(pressed)?.takeIf { it.until > uptime() }
		if (button == null) return api.edit(chat, message, tr("Кнопка устарела", "This button has expired"))
		if (!state.playing(button.profile)) return api.edit(chat, message, tr("Игра уже не запущена", "The game isn't running any more"))
		carryOut(button, message)
	}

	/** Answers in place of [message], the question whose button was pressed, or with a new one. */
	private fun carryOut(button: Button, message: Long?) {
		val profile = button.profile
		fun answer(text: String, keyboard: JsonObject? = null) = if (message == null) say(text, keyboard) else api.edit(chat, message, text, keyboard)
		when (button.command) {
			Command.Status -> Unit
			Command.Shot -> {
				if (message != null) answer(nameOf(profile))
				val picture = Questions.shot(state.gameOf(profile))
				if (picture == null) say(state.naming(profile, tr("Игра не отвечает", "The game doesn't answer")))
				else patiently { api.photo(chat, picture, if (state.profiles().size > 1) nameOf(profile) else "") }
			}
			Command.Mode -> mode(button, ::answer)
			Command.Leave -> leave(button, ::answer)
			Command.Back -> answer(state.naming(profile, when (Questions.order(state.gameOf(profile), "back")?.get("result")?.asString) {
				"back" -> tr("Захожу обратно", "Coming back")
				"nowhere" -> tr("Возвращаться неоткуда", "Not away")
				else -> tr("Игра не отвечает", "The game doesn't answer")
			}))
			Command.Eco -> {
				val on = !state.eco(profile)
				state.setEco(on, profile)
				answer(state.naming(profile, if (on) tr("Эко-режим включён", "Eco mode is on") else tr("Эко-режим выключен", "Eco mode is off")))
			}
			Command.Stop -> {
				if (!button.sure) return answer(tr("Закрыть игру «${nameOf(profile)}»?", "Close the game ${nameOf(profile)}?"), buttons(listOf(Button(Command.Stop, profile, true, expiry()) to tr("Остановить", "Stop"))))
				answer(state.naming(profile, tr("Закрываю…", "Closing…")))
				val closed = try {
					state.stopGame(profile)?.get(CLOSING, TimeUnit.SECONDS)
					true
				} catch (e: TimeoutException) {
					false
				}
				answer(state.naming(profile, if (closed) tr("Игра закрыта", "The game is closed") else tr("Игра не закрывается", "The game isn't closing")))
			}
		}
	}

	/** For the news of somebody near: the button that asks for how long to leave. It has to wait until the phone is looked at. */
	fun wayOut(profile: String) = buttons(listOf(Button(Command.Leave, profile, false, uptime() + NEWS_GOOD_FOR) to tr("Выйти с сервера", "Leave the server")))

	private fun mode(button: Button, answer: (String, JsonObject?) -> Unit) {
		val profile = button.profile
		fun told(text: String, keyboard: JsonObject? = null) = answer(state.naming(profile, text), keyboard)
		if (button.with == null) {
			val said = Questions.order(state.gameOf(profile), "places") ?: return told(tr("Игра не отвечает", "The game doesn't answer"))
			if (said.get("result")?.asString != "places") return told(tr("Не на сервере", "Not on a server"))
			val places = said.getAsJsonArray("places")?.map { it.asString }.orEmpty()
			val numbered = said.get("numbered")?.asBoolean == true
			if (places.isEmpty()) return told(tr("Для этого сервера нет ярлыков: запиши один в клиенте", "No shortcuts for this server: record one in the client"))
			if (numbered) numberFor = Button(Command.Mode, profile, true, expiry())
			val here = said.get("mode")?.asString?.let { tr("Сейчас $it. ", "Now $it. ") }.orEmpty()
			return told(here + (if (numbered) tr("Куда? Можно написать номер", "Where to? A number will do") else tr("Куда?", "Where to?")), buttons(places.take(MOST_PLACES).map { Button(Command.Mode, profile, true, expiry(), it) to it }))
		}
		when (Questions.order(state.gameOf(profile), "go ${button.with}")?.get("result")?.asString) {
			"going" -> told(tr("Перехожу: ${button.with}", "On the way: ${button.with}"))
			"fight" -> told(tr("Сейчас бой, не перехожу", "In a fight, staying"))
			"unknown" -> told(tr("Не знаю дороги: ${button.with}", "Don't know the way: ${button.with}"))
			"nowhere" -> told(tr("Не на сервере", "Not on a server"))
			else -> told(tr("Игра не отвечает", "The game doesn't answer"))
		}
	}

	private fun leave(button: Button, answer: (String, JsonObject?) -> Unit) {
		val profile = button.profile
		fun told(text: String, keyboard: JsonObject? = null) = answer(state.naming(profile, text), keyboard)
		val seconds = button.with?.toLong()
			?: return told(tr("На сколько выйти?", "Leave for how long?"), buttons(ABSENCES.map { Button(Command.Leave, profile, false, expiry(), "$it") to if (it == 0L) tr("Без возврата", "For good") else span(it * 1000) }, 3))
		when (Questions.order(state.gameOf(profile), "leave $seconds" + if (button.sure) " after" else "")?.get("result")?.asString) {
			"left" -> told(
				if (seconds == 0L) tr("Вышел с сервера", "Left the server") else tr("Вышел с сервера, вернусь в ${clock(System.currentTimeMillis() + seconds * 1000)}", "Left the server, back at ${clock(System.currentTimeMillis() + seconds * 1000)}"),
				buttons(listOf(Button(Command.Back, profile, true, uptime() + if (seconds == 0L) DAY else seconds * 1000) to tr("Вернуться сейчас", "Come back now"))),
			)
			"fight" -> told(tr("Сейчас бой, не выхожу", "In a fight, not leaving"), buttons(listOf(Button(Command.Leave, profile, true, uptime() + NEWS_GOOD_FOR, "$seconds") to tr("Выйти после боя", "Leave after the fight"))))
			"waiting" -> told(tr("Выйду, когда бой закончится", "Leaving when the fight is over"))
			"nowhere" -> told(tr("Не на сервере", "Not on a server"))
			else -> told(tr("Игра не отвечает", "The game doesn't answer"))
		}
	}

	private fun clock(at: Long) = CLOCK.format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))

	private fun status(games: List<String>): String {
		val answers = Questions.status(games.associateWith { state.gameOf(it) })
		return games.joinToString("\n\n") { name ->
			val head = if (state.profiles().size > 1) nameOf(name) + "\n" else ""
			head + (answers[name]?.let(::describe) ?: listOfNotNull(
				tr("Игра не отвечает", "The game doesn't answer"),
				state.runningSince(name)?.let { tr("запущена ${span(System.currentTimeMillis() - it)} назад", "started ${span(System.currentTimeMillis() - it)} ago") },
				if (state.eco(name)) tr("эко", "eco") else null,
			).joinToString(" · "))
		}
	}

	private fun describe(said: JsonObject): String {
		fun text(name: String) = said.get(name)?.takeIf { it.isJsonPrimitive }?.asString
		fun number(name: String) = said.get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble
		val eco = if (text("eco") == "true") tr("эко", "eco") else null
		val address = text("server")
		// what the game calls a server nobody gave a name says nothing
		val name = text("name")?.takeIf { it.isNotBlank() && it.lowercase() !in NAMELESS && !it.equals(address, true) }
		val server = listOfNotNull(name, address).joinToString(" · ").ifEmpty { null }
		if (text("inWorld") != "true") {
			val until = number("awayUntil")
			if (until != null) return listOfNotNull(
				if (until > FOREVER) tr("Вышел с сервера", "Left the server") else tr("Вышел с сервера, вернётся в ${clock(until.toLong())}", "Left the server, back at ${clock(until.toLong())}"), server, eco,
			).joinToString("\n")
			val where = when (text("screen")) {
				"menu" -> tr("В меню", "In the menu")
				"connecting" -> tr("Подключается", "Connecting")
				"disconnected" -> tr("Отключён от сервера", "Disconnected")
				else -> tr("Не в мире", "Not in a world")
			}
			return listOfNotNull(where, server, eco).joinToString(" · ")
		}
		val there = number("since")?.toLong()?.takeIf { it > 0 }?.let { span(System.currentTimeMillis() - it) }
		val place = (server ?: tr("Одиночный мир", "Singleplayer")) + "\n" +
			listOfNotNull(text("mode"), there, if (text("fight") == "true") tr("в бою", "in a fight") else null).joinToString(" · ").let { if (it.isEmpty()) "" else it + "\n" }
		val health = number("health")?.let { tr("Здоровье ", "Health ") + short(it) + (number("maxHealth")?.let { most -> tr(" из ", " of ") + short(most) } ?: "") }
		val ping = number("ping")?.let { tr("пинг ${it.toInt()} мс", "ping ${it.toInt()} ms") }
		return place + listOfNotNull(health, ping, eco).joinToString(" · ")
	}

	private fun short(value: Double) = if (value % 1 == 0.0) value.toInt().toString() else String.format(Lang.locale, "%.1f", value)

	private fun games(): List<String> = state.runningGames().keys.let { running -> state.profiles().filter { it in running } }

	private fun nameOf(profile: String) = state.profileName(profile)

	private fun expiry() = uptime() + GOOD_FOR

	private fun say(text: String, keyboard: JsonObject? = null) = patiently { api.send(chat, text, keyboard) }

	/** Telegram may ask for a moment's rest; an answer is worth it. */
	private fun patiently(send: () -> Unit) {
		try {
			send()
		} catch (e: BotRefused) {
			if (e.code != 429 || e.waitSeconds > 60) throw e
			Thread.sleep(e.waitSeconds * 1000)
			send()
		}
	}

	private fun buttons(choices: List<Pair<Button, String>>, inRow: Int = 1): JsonObject {
		asked.values.removeIf { question -> question.values.all { it.until < uptime() } }
		val marked = choices.associate { (button, label) -> token() to (button to label) }
		asked[token()] = marked.mapValues { it.value.first }
		return JsonObject().apply {
			add("inline_keyboard", JsonArray().apply {
				for (row in marked.entries.chunked(inRow)) add(JsonArray().apply {
					for ((mark, choice) in row) add(JsonObject().apply {
						addProperty("text", choice.second)
						addProperty("callback_data", mark)
					})
				})
			})
		}
	}

	companion object {
		private const val GOOD_FOR = 60_000L
		/** Under a message that came by itself. */
		private const val NEWS_GOOD_FOR = 10 * 60_000L
		private const val DAY = 24 * 3_600_000L
		private const val MOST_PLACES = 12
		/** In seconds; 0 is until told otherwise. */
		private val ABSENCES = listOf(300L, 900L, 1800L, 3600L, 3 * 3600L, 0L)
		/** The client's word for an absence that doesn't end by itself. */
		private const val FOREVER = 1e15
		private val NAMELESS = setOf("minecraft server", "сервер minecraft", "сервер майнкрафт")
		private val NUMBER = Regex("#?\\d{1,4}")
		private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")
		/** The launcher ends a game that doesn't close by itself after 20 seconds. */
		private const val CLOSING = 30L
		private val random = SecureRandom()

		/** Not to be guessed: a mark of a button, or the one-time code of the pairing. */
		fun token(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(24).also(random::nextBytes))

		/** What Telegram shows behind its own menu button. */
		fun menu(russian: Boolean) = Command.entries.map { it.word.removePrefix("/") to it.about(russian) }

		/** The commands under the input line; coming back has its button where one leaves. */
		fun keyboard() = JsonObject().apply {
			add("keyboard", JsonArray().apply {
				(Command.entries - Command.Back).chunked(2).forEach { row -> add(JsonArray().apply { row.forEach { add(JsonObject().apply { addProperty("text", it.label) }) } }) }
			})
			addProperty("resize_keyboard", true)
			addProperty("is_persistent", true)
		}
	}
}
