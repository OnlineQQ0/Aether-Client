package dev.aether.launcher

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.io.IOException
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * The four things the bot's owner can ask of the running games: how they are, a picture, eco mode and closing one.
 * Nothing here starts a program, types into a game or reads its files.
 */
class BotCommands(private val state: LauncherState, private val api: BotApi, private val chat: Long) {
	private enum class Command(val word: String, private val ru: String, private val en: String) {
		Status("/status", "Статус", "Status"), Shot("/shot", "Снимок", "Picture"), Eco("/eco", "Эко", "Eco"), Stop("/stop", "Стоп", "Stop");

		val label get() = tr(ru, en)

		/** The keyboard in the chat may still be in the other language. */
		fun isIn(text: String) = text.substringBefore(' ').substringBefore('@').lowercase() == word || text == ru || text == en
	}

	/** A button under a message, good for one press within a minute. sure: the press is the answer to "Close the game?". */
	private class Button(val command: Command, val profile: String, val sure: Boolean, val until: Long)

	/** By message id, the buttons of each question asked. */
	private val asked = HashMap<String, Map<String, Button>>()

	/** Answers one message of the owner; anything but the commands gets no answer. */
	fun message(text: String) {
		if (text == "/start") return say(tr("Готово. Сюда будут приходить события игр", "Done. What happens in your games will come here"), keyboard())
		val command = Command.entries.firstOrNull { it.isIn(text) } ?: return
		val games = games()
		when {
			games.isEmpty() -> say(tr("Игры не запущены", "No games are running"))
			command == Command.Status -> say(status(games), keyboard())
			games.size > 1 -> say(tr("Какая игра?", "Which game?"), buttons(games.map { Button(command, it, false, expiry()) to nameOf(it) + if (state.eco(it)) tr(" · эко", " · eco") else "" }))
			else -> carryOut(command, games.single(), false, null)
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
		val button = question?.value?.get(pressed)?.takeIf { it.until > System.currentTimeMillis() }
		if (button == null) return api.edit(chat, message, tr("Кнопка устарела", "This button has expired"))
		if (!state.playing(button.profile)) return api.edit(chat, message, tr("Игра уже не запущена", "The game isn't running any more"))
		carryOut(button.command, button.profile, button.sure, message)
	}

	/** Answers in place of [message], the question whose button was pressed, or with a new one. */
	private fun carryOut(command: Command, profile: String, sure: Boolean, message: Long?) {
		fun answer(text: String, keyboard: JsonObject? = null) = if (message == null) say(text, keyboard) else api.edit(chat, message, text, keyboard)
		when (command) {
			Command.Status -> Unit
			Command.Shot -> {
				if (message != null) answer(nameOf(profile))
				val picture = Questions.shot(state.gameOf(profile))
				if (picture == null) say(state.naming(profile, tr("Игра не отвечает", "The game doesn't answer")))
				else patiently { api.photo(chat, picture, if (state.profiles().size > 1) nameOf(profile) else "") }
			}
			Command.Eco -> {
				val on = !state.eco(profile)
				state.setEco(on, profile)
				answer(state.naming(profile, if (on) tr("Эко-режим включён", "Eco mode is on") else tr("Эко-режим выключен", "Eco mode is off")))
			}
			Command.Stop -> {
				if (!sure) return answer(tr("Закрыть игру «${nameOf(profile)}»?", "Close the game ${nameOf(profile)}?"), buttons(listOf(Button(Command.Stop, profile, true, expiry()) to tr("Остановить", "Stop"))))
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
		val server = text("name")?.takeIf { it.isNotBlank() } ?: text("server")
		if (text("inWorld") != "true") {
			val where = when (text("screen")) {
				"menu" -> tr("В меню", "In the menu")
				"connecting" -> tr("Подключается", "Connecting")
				"disconnected" -> tr("Отключён от сервера", "Disconnected")
				else -> tr("Не в мире", "Not in a world")
			}
			return listOfNotNull(where, server, eco).joinToString(" · ")
		}
		val there = number("since")?.toLong()?.takeIf { it > 0 }?.let { span(System.currentTimeMillis() - it) }
		val place = listOfNotNull(server ?: tr("Одиночный мир", "Singleplayer"), there).joinToString(" · ")
		val health = number("health")?.let { tr("Здоровье ", "Health ") + short(it) + (number("maxHealth")?.let { most -> tr(" из ", " of ") + short(most) } ?: "") }
		val ping = number("ping")?.let { tr("пинг ${it.toInt()} мс", "ping ${it.toInt()} ms") }
		return place + "\n" + listOfNotNull(health, ping, eco).joinToString(" · ")
	}

	private fun short(value: Double) = if (value % 1 == 0.0) value.toInt().toString() else String.format(Lang.locale, "%.1f", value)

	private fun games(): List<String> = state.runningGames().keys.let { running -> state.profiles().filter { it in running } }

	private fun nameOf(profile: String) = state.profileName(profile)

	private fun expiry() = System.currentTimeMillis() + GOOD_FOR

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

	private fun buttons(choices: List<Pair<Button, String>>): JsonObject {
		asked.values.removeIf { question -> question.values.all { it.until < System.currentTimeMillis() } }
		val marked = choices.associate { (button, label) -> token() to (button to label) }
		asked[token()] = marked.mapValues { it.value.first }
		return JsonObject().apply {
			add("inline_keyboard", JsonArray().apply {
				for ((mark, choice) in marked) add(JsonArray().apply {
					add(JsonObject().apply {
						addProperty("text", choice.second)
						addProperty("callback_data", mark)
					})
				})
			})
		}
	}

	companion object {
		private const val GOOD_FOR = 60_000L
		/** The launcher ends a game that doesn't close by itself after 20 seconds. */
		private const val CLOSING = 30L
		private val random = SecureRandom()

		/** Not to be guessed: a mark of a button, or the one-time code of the pairing. */
		fun token(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(24).also(random::nextBytes))

		/** The four commands under the input line. */
		fun keyboard() = JsonObject().apply {
			add("keyboard", JsonArray().apply {
				Command.entries.chunked(2).forEach { row -> add(JsonArray().apply { row.forEach { add(JsonObject().apply { addProperty("text", it.label) }) } }) }
			})
			addProperty("resize_keyboard", true)
			addProperty("is_persistent", true)
		}
	}
}
