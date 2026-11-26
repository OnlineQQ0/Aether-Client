package dev.aether.launcher

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/**
 * A status in Discord ("Rich Presence") through the channel the Discord app opens on this computer (the named pipe
 * discord-ipc-0..9 on Windows). Nothing goes over the network from here: Discord itself shows the status. Every call is
 * made from one background thread; when Discord isn't running, it quietly tries again later.
 */
class DiscordIpc(private val log: (String) -> Unit) {
	/** What to show; null clears the status. */
	data class Activity(val details: String?, val state: String?, val startSeconds: Long, val largeText: String)

	private var lastEvent = ""
	private var pipe: RandomAccessFile? = null
	private var nextTry = 0L
	private var shown: Activity? = null
	private var shownSent = false

	private fun event(text: String) {
		if (text == lastEvent) return
		lastEvent = text
		log(text)
	}

	private fun connect(): RandomAccessFile? {
		pipe?.let { return it }
		if (System.currentTimeMillis() < nextTry) return null
		nextTry = System.currentTimeMillis() + 15_000
		for (i in 0 until 10) {
			try {
				val opened = RandomAccessFile("\\\\.\\pipe\\discord-ipc-$i", "rw")
				write(opened, HANDSHAKE, JsonObject().apply {
					addProperty("v", 1)
					addProperty("client_id", APP_ID)
				})
				read(opened)
				pipe = opened
				shownSent = false
				event("connected to Discord (discord-ipc-$i)")
				return opened
			} catch (e: IOException) {
				if (i == 0) event("Discord isn't reachable: ${e.message}")
			}
		}
		return null
	}

	/** Shows the activity if it differs from what Discord shows now. Call it again and again: it reconnects as needed. */
	@Synchronized
	fun show(activity: Activity?) {
		if (shownSent && activity == shown) return
		val channel = connect() ?: return
		val args = JsonObject().apply { addProperty("pid", ProcessHandle.current().pid()) }
		if (activity != null) args.add("activity", JsonObject().apply {
			activity.details?.let { addProperty("details", it) }
			activity.state?.let { addProperty("state", it) }
			if (activity.startSeconds > 0) add("timestamps", JsonObject().apply { addProperty("start", activity.startSeconds) })
			add("assets", JsonObject().apply {
				addProperty("large_image", "logo")
				addProperty("large_text", activity.largeText)
			})
		})
		val command = JsonObject().apply {
			addProperty("cmd", "SET_ACTIVITY")
			add("args", args)
			addProperty("nonce", UUID.randomUUID().toString())
		}
		try {
			write(channel, FRAME, command)
			val answer = read(channel)
			// Discord answers a wrong request with an ERROR event instead of the activity
			if (answer.has("evt") && !answer.get("evt").isJsonNull && answer.get("evt").asString == "ERROR") {
				event("Discord refused the status: ${answer.get("data")}")
				nextTry = System.currentTimeMillis() + 30_000
				return
			}
			shown = activity
			shownSent = true
			event(if (activity == null) "status cleared" else "status sent: ${activity.state}")
		} catch (e: IOException) {
			event("lost the Discord connection: ${e.message}")
			close()
		}
	}

	@Synchronized
	fun close() {
		runCatching { pipe?.close() }
		pipe = null
		shownSent = false
	}

	private companion object {
		const val APP_ID = "1571888870146965554"
		const val HANDSHAKE = 0
		const val FRAME = 1

		fun write(pipe: RandomAccessFile, op: Int, body: JsonObject) {
			val json = body.toString().toByteArray(Charsets.UTF_8)
			val frame = ByteBuffer.allocate(8 + json.size).order(ByteOrder.LITTLE_ENDIAN)
			frame.putInt(op).putInt(json.size).put(json)
			pipe.write(frame.array())
		}

		fun read(pipe: RandomAccessFile): JsonObject {
			val head = ByteArray(8)
			pipe.readFully(head)
			val length = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN).getInt(4)
			if (length < 0 || length > 1 shl 20) throw IOException("bad frame")
			val body = ByteArray(length)
			pipe.readFully(body)
			return JsonParser.parseString(String(body, Charsets.UTF_8)).asJsonObject
		}
	}
}
