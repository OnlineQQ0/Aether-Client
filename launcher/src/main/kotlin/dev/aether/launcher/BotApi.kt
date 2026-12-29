package dev.aether.launcher

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Milliseconds on a clock that nobody sets, for waiting: the computer's own may jump by hours when it is put right. */
fun uptime() = System.nanoTime() / 1_000_000

/** Telegram's answer "no": its code (401 for a revoked key, 409 for a bot in use elsewhere, 429 for too much) and the wait it asks for. */
class BotRefused(val code: Int, val waitSeconds: Long, message: String) : IOException(message)

/**
 * One person's bot, through Telegram's Bot API. The key stands in every address, so nothing Java says about a failed
 * request leaves this class as it is: errors are told anew without the address and without the errors behind them.
 */
class BotApi(private val key: String) {
	/** Telegram's clock minus this computer's, in milliseconds: the age of a command doesn't depend on a clock that is wrong. */
	@Volatile
	private var ahead = 0L
	private var lastSent = 0L
	/** Telegram asked to be left alone until then, by [uptime]. */
	@Volatile
	var quietUntil = uptime()
		private set

	fun now() = System.currentTimeMillis() + ahead

	/** The bot's own account. */
	fun me(): JsonObject = call("getMe", JsonObject()).asJsonObject

	/** What came in after [offset], waiting for it up to [seconds]. */
	fun updates(offset: Long, seconds: Int): JsonArray = call("getUpdates", JsonObject().apply {
		addProperty("offset", offset)
		addProperty("timeout", seconds)
		add("allowed_updates", JsonArray().apply { add("message"); add("callback_query") })
	}, seconds + 15L).asJsonArray

	/** Plain text, never markup: names and reasons come from servers and players. Longer than one message holds, it goes out in parts. */
	fun send(chat: Long, text: String, keyboard: JsonObject? = null) {
		val parts = parts(text)
		parts.forEachIndexed { i, part ->
			pace()
			call("sendMessage", JsonObject().apply {
				addProperty("chat_id", chat)
				addProperty("text", part)
				add("link_preview_options", JsonObject().apply { addProperty("is_disabled", true) })
				if (keyboard != null && i == parts.lastIndex) add("reply_markup", keyboard)
			})
		}
	}

	/** Puts another text in the place of a message with buttons, which takes the buttons away unless there are new ones. */
	fun edit(chat: Long, message: Long, text: String, keyboard: JsonObject? = null) {
		call("editMessageText", JsonObject().apply {
			addProperty("chat_id", chat)
			addProperty("message_id", message)
			addProperty("text", parts(text).first())
			if (keyboard != null) add("reply_markup", keyboard)
		})
	}

	/** Ends the waiting look of a pressed button. */
	fun pressed(id: String) {
		call("answerCallbackQuery", JsonObject().apply { addProperty("callback_query_id", id) })
	}

	fun photo(chat: Long, jpeg: ByteArray, caption: String) {
		pace()
		upload("sendPhoto", listOf("chat_id" to chat.toString(), "caption" to caption.take(CAPTION)).filter { it.second.isNotEmpty() }, "photo", jpeg)
	}

	private fun upload(method: String, fields: List<Pair<String, String>>, name: String, jpeg: ByteArray) {
		val boundary = UUID.randomUUID().toString()
		val body = ByteArrayOutputStream(jpeg.size + 500)
		fun part(head: String, content: ByteArray) {
			body.write("--$boundary\r\nContent-Disposition: form-data; $head\r\n\r\n".toByteArray(Charsets.UTF_8))
			body.write(content)
			body.write("\r\n".toByteArray())
		}
		for ((field, value) in fields) part("name=\"$field\"", value.toByteArray(Charsets.UTF_8))
		part("name=\"$name\"; filename=\"$name.jpg\"\r\nContent-Type: image/jpeg", jpeg)
		body.write("--$boundary--\r\n".toByteArray())
		request(method, "multipart/form-data; boundary=$boundary", body.toByteArray(), 90)
	}

	// ---- how the bot itself looks

	/** Whether its maker gave it a face already. */
	fun hasFace(id: Long): Boolean = call("getUserProfilePhotos", JsonObject().apply {
		addProperty("user_id", id)
		addProperty("limit", 1)
	}).asJsonObject.get("total_count").asInt > 0

	fun face(jpeg: ByteArray) = upload("setMyProfilePhoto", listOf("photo" to """{"type":"static","photo":"attach://face"}"""), "face", jpeg)

	/** A text about the bot for everybody, or for those whose Telegram speaks [language]. method: setMyName, setMyDescription and the like. */
	fun describe(method: String, field: String, text: String, language: String?) {
		call(method, JsonObject().apply {
			addProperty(field, text)
			if (language != null) addProperty("language_code", language)
		})
	}

	/** The list behind the menu button beside the input line. */
	fun commands(list: List<Pair<String, String>>, language: String?) {
		call("setMyCommands", JsonObject().apply {
			add("commands", JsonArray().apply {
				for ((command, what) in list) add(JsonObject().apply {
					addProperty("command", command)
					addProperty("description", what)
				})
			})
			if (language != null) addProperty("language_code", language)
		})
	}

	/** Telegram takes about one message a second into one chat. */
	@Synchronized
	private fun pace() {
		val wait = lastSent + 1000 - System.currentTimeMillis()
		if (wait in 1..1000) Thread.sleep(wait)
		lastSent = System.currentTimeMillis()
	}

	private fun call(method: String, what: JsonObject, seconds: Long = 30) =
		request(method, "application/json", what.toString().toByteArray(Charsets.UTF_8), seconds)

	private fun request(method: String, type: String, body: ByteArray, seconds: Long): JsonElement {
		val asked = try {
			val request = HttpRequest.newBuilder(URI.create("$SERVER/bot$key/$method"))
				.timeout(Duration.ofSeconds(seconds)).header("Content-Type", type).POST(HttpRequest.BodyPublishers.ofByteArray(body)).build()
			http.sendAsync(request, HttpResponse.BodyHandlers.ofString(Charsets.UTF_8))
		} catch (e: IllegalArgumentException) {
			// an address that can't be one is quoted in full
			throw IOException(clean(e))
		}
		val answer = try {
			// the request's own limit ends with the headers: an answer that stops after them would be waited for for ever
			asked.get(seconds + 5, TimeUnit.SECONDS)
		} catch (e: ExecutionException) {
			throw IOException(clean(e.cause ?: e))
		} catch (e: TimeoutException) {
			throw IOException("the answer to $method broke off")
		} finally {
			asked.cancel(true)
		}
		answer.headers().firstValue("Date").ifPresent { date ->
			runCatching { ZonedDateTime.parse(date, DateTimeFormatter.RFC_1123_DATE_TIME) }
				.onSuccess { ahead = it.toInstant().toEpochMilli() - System.currentTimeMillis() }
		}
		val said = try {
			JsonParser.parseString(answer.body()) as? JsonObject
		} catch (e: JsonParseException) {
			null
		}
		val result = said?.get("result")
		if (said?.get("ok")?.asBoolean == true && result != null) return result
		// a page of the provider or a proxy in between has no code of Telegram's own
		val code = said?.get("error_code")?.asInt ?: throw IOException("Telegram: HTTP ${answer.statusCode()}")
		val wait = said.getAsJsonObject("parameters")?.get("retry_after")?.asLong ?: 0
		if (code == 429) quietUntil = uptime() + maxOf(1, wait) * 1000
		throw BotRefused(code, wait, "Telegram: $code " + (said.get("description")?.asString ?: "").replace(key, "…"))
	}

	/** An error in one line, down to what caused it, without the key. */
	private fun clean(e: Throwable) = generateSequence(e) { it.cause }.take(5)
		.joinToString(": ") { it.javaClass.simpleName + (it.message?.let { said -> " $said" } ?: "") }
		.replace(key, "…")

	companion object {
		/** A key as @BotFather gives it, wherever it stands in the pasted text. */
		private val KEY = Regex("(?<!\\d)\\d{5,16}:[A-Za-z0-9_-]{35}(?![A-Za-z0-9_-])")
		private const val MESSAGE = 4096
		private const val CAPTION = 1024
		/** A flood of text is cut after so many messages. */
		private const val PARTS = 3

		/** Tests bring a server of their own, which can only be on this computer. */
		private val SERVER = System.getProperty("aether.telegram")?.let { runCatching { URI.create(it) }.getOrNull() }
			?.takeIf { it.scheme == "http" && it.host in setOf("127.0.0.1", "localhost", "[::1]") && it.port > 0 }
			?.let { "http://${it.host}:${it.port}" } ?: "https://api.telegram.org"

		/** One for all: it keeps two threads of its own, and only once a bot is there. */
		private val http by lazy { HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(15)).build() }

		fun keyIn(text: String) = KEY.find(text)?.value

		/** Cuts a text at line ends where there are any, and never through a character of two halves. */
		fun parts(text: String): List<String> {
			val parts = ArrayList<String>()
			var rest = text
			while (rest.length > MESSAGE && parts.size < PARTS - 1) {
				var cut = rest.lastIndexOf('\n', MESSAGE).let { if (it < MESSAGE / 2) MESSAGE else it }
				if (rest[cut - 1].isHighSurrogate()) cut--
				parts += rest.substring(0, cut)
				rest = rest.substring(cut).trimStart('\n')
			}
			if (rest.length > MESSAGE) rest = rest.substring(0, if (rest[MESSAGE - 2].isHighSurrogate()) MESSAGE - 2 else MESSAGE - 1) + "…"
			return parts + rest
		}
	}
}
