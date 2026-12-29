package dev.aether.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.gson.JsonObject
import java.io.IOException
import java.security.MessageDigest

/** What is wrong with the bot, in plain words, until the person does something about it. */
enum class Trouble(private val ru: String, private val en: String) {
	NotAKey("Это не ключ бота", "That isn't a bot's key"),
	UnknownKey("Telegram не знает этого ключа", "Telegram doesn't know this key"),
	NoConnection("Нет связи с Telegram", "No connection to Telegram"),
	NotKept("Windows не смогла зашифровать ключ, без этого он не сохраняется", "Windows couldn't encrypt the key, and it isn't kept without that"),
	Locked("Ключ сохранён на другом компьютере или до переустановки Windows. Отключи бота и вставь ключ заново", "The key was saved on another computer or before Windows was reinstalled. Disconnect the bot and paste the key again"),
	Revoked("Ключ бота больше не действует. Отключи бота и вставь новый ключ", "The bot's key no longer works. Disconnect the bot and paste a new key"),
	InUse("Этого бота уже слушает другой лаунчер или программа. Закрой её или сделай отдельного бота", "Another launcher or program is already using this bot. Close it or make a separate bot"),
	Blocked("Бот не может тебе писать: разблокируй его в Telegram", "The bot can't write to you: unblock it in Telegram");

	val text get() = tr(ru, en)
}

/**
 * The person's own Telegram bot: setting it up, listening to it and telling the news. Nothing about it is built in. The
 * bot obeys one person in one private chat, the one who came with the one-time code the Report page made; everybody
 * else gets no answer at all. The key is kept encrypted (see [Secrets]) and never shown or written down again.
 */
class Telegram(private val state: LauncherState) {
	enum class Stage { Off, Checking, Pairing, On }

	/** Whom the bot listens to and writes to. */
	private class Owner(val person: Long, val chat: Long, val since: Long)

	private val prefs get() = state.prefs

	var stage by mutableStateOf(if (prefs.getProperty(KEY) != null) Stage.On else Stage.Off)
		private set
	var bot by mutableStateOf(prefs.getProperty(BOT, ""))
		private set
	var ownerName by mutableStateOf(prefs.getProperty(OWNER_NAME, ""))
		private set
	var trouble by mutableStateOf<Trouble?>(null)
		private set
	/** The connection is gone for now; it is tried again by itself. */
	var offline by mutableStateOf(false)
		private set

	/** The key in use, only ever in here and in Windows' safekeeping. */
	private var key: String? = null
	private var api: BotApi? = null
	@Volatile
	private var owner: Owner? = null
	/** What the person has to send to the bot, while the page waits for it. */
	private var code: String? = null
	private var listener: Thread? = null
	private var teller: Thread? = null
	@Volatile
	private var news: BotNews? = null
	@Volatile
	private var commands: BotCommands? = null
	/** When the bot began to listen to its owner, by [uptime]. */
	@Volatile
	private var listening = 0L
	/** The first message from Telegram that hasn't been dealt with yet. */
	@Volatile
	private var offset = 0L

	val address get() = "https://t.me/$bot"

	/** Takes up a bot set up earlier, off the UI thread: opening the key loads a library of Windows. */
	@Synchronized
	fun start() {
		val sealed = prefs.getProperty(KEY) ?: return
		fun number(name: String) = prefs.getProperty(name, "").toLongOrNull()
		val saved = Owner(number(PERSON) ?: return say(Trouble.Locked), number(CHAT) ?: return say(Trouble.Locked), minOf(number(SINCE) ?: 0, System.currentTimeMillis()))
		thread("aether-telegram-start") {
			val opened = Secrets.open(sealed, PURPOSE)
			synchronized(this) {
				if (opened == null) return@synchronized say(Trouble.Locked)
				if (stage != Stage.On || api != null) return@synchronized
				key = opened
				serve(BotApi(opened), saved)
			}
		}
	}

	/** Checks a pasted key; the page then shows the bot it belongs to. */
	fun offer(text: String) {
		if (stage != Stage.Off) return
		val pasted = BotApi.keyIn(text)
		trouble = if (pasted == null) Trouble.NotAKey else null
		if (pasted == null) return
		stage = Stage.Checking
		thread("aether-telegram-check") {
			val asked = BotApi(pasted)
			val problem = try {
				val name = asked.me().get("username").asString
				synchronized(this) {
					key = pasted
					api = asked
					offset = 0
				}
				state.ui {
					bot = name
					stage = Stage.Pairing
				}
				return@thread
			} catch (e: BotRefused) {
				if (e.code == 401 || e.code == 404) Trouble.UnknownKey else Trouble.NoConnection
			} catch (e: IOException) {
				LauncherState.note(e.message ?: "Telegram")
				Trouble.NoConnection
			} catch (e: RuntimeException) {
				// something in between answered instead of Telegram
				LauncherState.record(e)
				Trouble.NoConnection
			}
			state.ui {
				trouble = problem
				stage = Stage.Off
			}
		}
	}

	/** While the page shows the bot, it waits for its owner. Returns the link that brings the code along. */
	@Synchronized
	fun awaitOwner(): String {
		val fresh = BotCommands.token()
		code = fresh
		val api = api
		if (api != null && listener == null) listener = thread("aether-telegram") { listen(api) }
		return "$address?start=$fresh"
	}

	@Synchronized
	fun stopAwaiting() {
		code = null
		if (owner != null) return
		listener?.interrupt()
		listener = null
	}

	/** Starts over with another key, or forgets the bot altogether. */
	@Synchronized
	fun disconnect() {
		listOfNotNull(listener, teller).forEach { it.interrupt() }
		listener = null
		teller = null
		news = null
		commands = null
		key = null
		api = null
		owner = null
		code = null
		if (listOf(KEY, BOT, PERSON, CHAT, OWNER_NAME, SINCE).count { prefs.remove(it) != null } > 0) state.storePrefs()
		bot = ""
		ownerName = ""
		trouble = null
		offline = false
		stage = Stage.Off
	}

	/** After "in use elsewhere": the person says the other one is closed. */
	@Synchronized
	fun retry() {
		val api = api ?: return
		trouble = null
		if (listener == null) listener = thread("aether-telegram") { listen(api) }
	}

	/** Gives the bot the client's look: name, face, what it says of itself, and the list of its commands. */
	fun dress() {
		val api = synchronized(this) { api } ?: return
		state.load {
			try {
				dress(api, true)
				state.say(tr("Бот оформлен", "The bot has its new look"), Aether.Ok)
			} catch (e: BotRefused) {
				LauncherState.note(e.message ?: "Telegram")
				state.say(if (e.code == 429) tr("Telegram просит подождать, попробуй позже", "Telegram asks to wait, try later") else tr("Telegram не принял оформление", "Telegram didn't take the new look"), Aether.Bad)
			} catch (e: IOException) {
				state.say(Trouble.NoConnection.text, Aether.Bad)
			}
		}
	}

	private fun dress(api: BotApi, whole: Boolean) {
		for (russian in listOf(false, true)) {
			val language = if (russian) "ru" else null
			api.commands(BotCommands.menu(russian), language)
			api.describe("setMyShortDescription", "short_description", if (russian) "Следит за играми Aether и слушается только хозяина" else "Watches your Aether games and obeys only you", language)
			api.describe("setMyDescription", "description", if (russian) "Пишет, что случилось в игре: кики, смерти, сообщения, игроки рядом. Покажет, где ты, пришлёт снимок, сменит режим, выйдет с сервера и вернётся." else "Tells what happens in your game: kicks, deaths, messages, players nearby. Shows where you are, sends a picture, goes to another mode, leaves the server and comes back.", language)
		}
		if (!whole) return
		api.describe("setMyName", "name", "Aether", null)
		Telegram::class.java.getResourceAsStream("/bot.jpg")!!.use { api.face(it.readBytes()) }
	}

	/** A bot that has just been made has neither face nor words; one its owner has furnished keeps what it has, besides the commands. */
	private fun furnish(api: BotApi) = state.load {
		try {
			dress(api, !api.hasFace(api.me().get("id").asLong))
		} catch (e: IOException) {
			// it works without as well, and the page has a button for it
			LauncherState.note(e.message ?: "Telegram")
		}
	}

	fun test() {
		val (api, chat) = synchronized(this) { (api ?: return) to (owner ?: return).chat }
		state.load {
			try {
				api.send(chat, tr("Проверка: бот на связи", "A test: the bot is connected"), BotCommands.keyboard())
				state.say(tr("Сообщение отправлено", "Message sent"), Aether.Ok)
				sent(null)
			} catch (e: BotRefused) {
				sent(e)
				state.say(tr("Telegram не принял сообщение", "Telegram didn't take the message"), Aether.Bad)
			} catch (e: IOException) {
				state.say(Trouble.NoConnection.text, Aether.Bad)
			}
		}
	}

	/** Something was written down about this profile's game. */
	fun look(profile: String) {
		news?.look(profile)
	}

	/** The bot is set up: from here on it listens and tells. Called with the lock held. */
	private fun serve(api: BotApi, owner: Owner) {
		this.api = api
		this.owner = owner
		listening = uptime()
		val commands = BotCommands(state, api, owner.chat)
		this.commands = commands
		val news = BotNews(state, api, owner.chat, owner.since, commands::wayOut, ::sent)
		this.news = news
		teller = thread("aether-telegram-news") { news.run() }
		if (listener == null) listener = thread("aether-telegram") { listen(api) }
	}

	private fun thread(name: String, work: () -> Unit) = Thread({
		try {
			work()
		} catch (e: InterruptedException) {
			// the bot was disconnected, or nobody waits for its owner any more
		}
	}, name).apply {
		isDaemon = true
		start()
	}

	// ---- listening

	/** Asks for what is new, over and over, each time waiting for it up to 50 seconds. */
	private fun listen(api: BotApi) {
		var pause = 0L
		var refusals = 0
		while (true) {
			try {
				// the first question after a silence is answered at once, and says the connection is back
				val updates = api.updates(offset, if (offline || pause > 0) 0 else LONG_POLL)
				reached(null)
				pause = 0
				refusals = 0
				for (update in updates) {
					val said = update.asJsonObject
					offset = said.get("update_id").asLong + 1
					handle(api, said)
				}
				continue
			} catch (e: BotRefused) {
				when (e.code) {
					401, 404 -> return giveUp(Trouble.Revoked)
					// a launcher that has just quit may still be on the line, so once is no reason yet
					409 -> if (++refusals > 1) return giveUp(Trouble.InUse) else pause = 3
					429 -> pause = maxOf(1, e.waitSeconds)
					else -> pause = longer(pause)
				}
			} catch (e: IOException) {
				reached(e)
				pause = longer(pause)
			} catch (e: RuntimeException) {
				// an answer that isn't what the Bot API promises
				LauncherState.record(e)
				pause = longer(pause)
			}
			Thread.sleep(pause * 1000)
		}
	}

	private fun longer(pause: Long) = (pause * 2).coerceIn(1, 60)

	@Synchronized
	private fun giveUp(why: Trouble) {
		if (Thread.currentThread() !== listener) return
		listener = null
		if (why == Trouble.Revoked) {
			teller?.interrupt()
			news = null
		}
		say(why)
	}

	private fun say(what: Trouble) = state.ui { trouble = what }

	/** How a message to the owner went. */
	private fun sent(problem: IOException?) {
		reached(problem.takeIf { it !is BotRefused })
		when ((problem as? BotRefused ?: return state.ui { if (problem == null && trouble == Trouble.Blocked) trouble = null }).code) {
			401 -> say(Trouble.Revoked)
			403 -> say(Trouble.Blocked)
			else -> LauncherState.note(problem.message ?: "Telegram")
		}
	}

	/** Whether Telegram could be reached at all. */
	private fun reached(problem: IOException?) {
		if (offline == (problem != null)) return
		// said once for a whole outage
		if (problem != null) LauncherState.note("Telegram: ${problem.message}")
		offline = problem != null
	}

	private fun handle(api: BotApi, update: JsonObject) {
		val button = update.getAsJsonObject("callback_query")
		val message = button?.getAsJsonObject("message") ?: update.getAsJsonObject("message") ?: return
		val from = (button ?: message).getAsJsonObject("from") ?: return
		val chat = message.getAsJsonObject("chat") ?: return
		if (chat.get("type")?.asString != "private") return
		val person = from.get("id").asLong
		val owner = owner
		val text = message.get("text")?.asString ?: ""
		if (owner == null) {
			if (button == null) pair(api, person, chat.get("id").asLong, text, from)
			return
		}
		if (person != owner.person || chat.get("id").asLong != owner.chat) return
		val commands = commands ?: return
		try {
			if (button != null) commands.button(button.get("data")?.asString ?: return, message.get("message_id").asLong, button.get("id").asString)
			// asked while the launcher was off, it isn't what the person wants now; or it was carried out right before the
			// launcher was ended. Telegram's time comes in whole seconds
			else if (api.now() - message.get("date").asLong * 1000 < minOf(COMMAND_AGE, uptime() - listening + 1000)) commands.message(text)
		} catch (e: IOException) {
			sent(e)
		}
	}

	/** Takes the person who sent the code as the bot's only owner. */
	private fun pair(api: BotApi, person: Long, chat: Long, text: String, from: JsonObject) {
		if (!text.startsWith("/start ")) return
		val sent = text.removePrefix("/start ").toByteArray()
		synchronized(this) {
			val expected = code ?: return
			if (!MessageDigest.isEqual(sent, expected.toByteArray())) return
			code = null
			val sealed = key?.let { Secrets.seal(it, PURPOSE) }
			if (sealed == null) {
				listener = null
				this.api = null
				key = null
				state.ui {
					trouble = Trouble.NotKept
					stage = Stage.Off
				}
				Thread.currentThread().interrupt()
				return
			}
			val name = listOfNotNull(from.get("first_name")?.asString, from.get("username")?.asString?.let { "@$it" }).joinToString("  ")
			val since = System.currentTimeMillis()
			mapOf(KEY to sealed, BOT to bot, PERSON to person.toString(), CHAT to chat.toString(), OWNER_NAME to name, SINCE to since.toString()).forEach { (k, v) -> prefs.setProperty(k, v) }
			state.storePrefs()
			state.ui {
				ownerName = name
				trouble = null
				stage = Stage.On
			}
			serve(api, Owner(person, chat, since))
		}
		furnish(api)
		try {
			commands?.message("/start")
		} catch (e: IOException) {
			sent(e)
		}
	}

	private companion object {
		const val LONG_POLL = 50
		const val COMMAND_AGE = 120_000L
		const val PURPOSE = "aether-telegram"
		const val KEY = "telegramKey"
		const val BOT = "telegramBot"
		const val PERSON = "telegramPerson"
		const val CHAT = "telegramChat"
		const val OWNER_NAME = "telegramOwner"
		const val SINCE = "telegramSince"
	}
}

/** A sentence about one profile's game, with the profile's name when there is more than one. */
fun LauncherState.naming(profile: String, text: String) = if (profiles().size > 1) "${profileName(profile)} · $text" else text
