package dev.aether.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import java.io.PrintWriter
import java.io.StringWriter
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.concurrent.ConcurrentLinkedQueue
import javax.swing.SwingUtilities
import javax.swing.Timer

class LogLine(val text: String, val color: Color)

/** The game's log as it is written, the launcher's own messages, and what went wrong when something did. */
class ConsoleState(private val state: LauncherState) {
	val lines = mutableStateListOf<LogLine>()
	var problem by mutableStateOf<Problem?>(null)
	private var lastColor = Aether.Log
	private var position = -1L
	private var carry = ""
	private var live = false

	init {
		Timer(400) { tail() }.start()
	}

	private fun append(text: String, color: Color) {
		text.trimEnd('\n').split('\n').forEach { lines.add(LogLine(it.trimEnd(), color)) }
		if (lines.size > MAX_LINES) lines.removeRange(0, lines.size - MAX_LINES + 2_000)
	}

	fun note(text: String) = append(tr("[лаунчер] $text", "[launcher] $text"), Aether.AccentText)

	fun trace(e: Throwable) = append(tr("[лаунчер] ", "[launcher] ") + StringWriter().also { e.printStackTrace(PrintWriter(it)) }, Aether.Bad)

	fun clear() = lines.clear()

	fun text(): String = lines.joinToString("\n") { it.text }

	private fun line(text: String) {
		if (text.startsWith("[")) lastColor = when {
			"/ERROR]" in text || "/FATAL]" in text -> Aether.Bad
			"/WARN]" in text -> Aether.Warn
			else -> Aether.Log
		}
		append(text, lastColor)
	}

	/** Shows everything the game process prints, as it prints it, and looks at how it ended. */
	fun attach(process: Process, profile: String) {
		live = true
		if (problem?.profile == profile) problem = null
		lines.clear()
		lastColor = Aether.Log
		note(tr("Игра запущена (процесс ${process.pid()})", "Game started (process ${process.pid()})"))
		val startedAt = System.currentTimeMillis() - 2000
		val queue = ConcurrentLinkedQueue<String>()
		// the end of the output, for working out what went wrong
		val kept = StringBuilder()
		val drain = {
			var i = 0
			while (i++ < 400) {
				val next = queue.poll() ?: break
				line(next)
				kept.append(next).append('\n')
			}
			if (kept.length > 2_000_000) kept.delete(0, 1_000_000)
		}
		val flush = Timer(120) { drain() }.apply { start() }
		Thread({
			runCatching {
				process.inputStream.bufferedReader(StandardCharsets.UTF_8).useLines { output -> output.forEach { queue.add(it) } }
			}
			val code = runCatching { process.waitFor() }.getOrElse { return@Thread }
			SwingUtilities.invokeLater {
				flush.stop()
				while (queue.isNotEmpty()) drain()
				live = false
				// everything up to here was already shown from the process itself
				position = runCatching { Files.size(logFile()) }.getOrDefault(Long.MAX_VALUE)
				note(tr("Игра завершилась, код выхода $code", "Game ended, exit code $code"))
				state.ended(profile, code, startedAt, kept.toString())
				state.refresh()
			}
		}, "aether-game-output").apply { isDaemon = true }.start()
	}

	private fun logFile() = state.installer.game().resolve("logs").resolve("latest.log")

	/** Without a game of our own running: follows the log file (the end of the last session). */
	private fun tail() {
		if (live) return
		val file = logFile()
		runCatching {
			if (!Files.isRegularFile(file)) return
			val size = Files.size(file)
			if (position < 0) position = maxOf(0, size - 16_000)
			if (size < position) {
				position = 0
				carry = ""
				append(tr("———— новый запуск ————", "———— new start ————"), Aether.AccentText)
			}
			if (size == position) return
			val chunk = Files.newByteChannel(file).use { channel ->
				channel.position(position)
				val buffer = ByteBuffer.allocate(minOf(size - position, 256_000).toInt())
				while (buffer.hasRemaining() && channel.read(buffer) > 0) Unit
				buffer.array().copyOf(buffer.position())
			}
			position += chunk.size
			val text = carry + String(chunk, StandardCharsets.UTF_8)
			val cut = text.lastIndexOf('\n')
			carry = text.substring(cut + 1)
			text.substring(0, cut + 1).split('\n').filter { it.isNotEmpty() }.forEach(::line)
		}
	}

	private companion object {
		const val MAX_LINES = 8_000
	}
}

/** Everything on Modrinth for this game version, most downloaded first; a query narrows it down. */
class CatalogState(private val state: LauncherState) {
	var kind by mutableStateOf("mod")
	var query by mutableStateOf("")
	val hits = mutableStateListOf<Modrinth.Hit>()
	var title by mutableStateOf("")
		private set
	/** Projects already in the game, so the catalog can say so. Looked up again after anything is installed. */
	@Volatile
	var have: Set<String>? = null
		private set
	private var shown: String? = null
	private var offset = 0
	private var loading = false
	private var more = false

	/** Which projects the profile already has, by hashing its files; kept until something is installed. Worker thread. */
	fun lookUpInstalled() {
		if (have != null) return
		val files = state.installer.list().map { it.file }.toMutableList()
		state.installer.packs().mapNotNull { it.file }.filter { Files.isRegularFile(it) }.forEach { files.add(it) }
		state.installer.shaders().filter { Files.isRegularFile(it) }.forEach { files.add(it) }
		have = Modrinth.projectsOf(files)
	}

	fun forget() {
		have = null
		shown = null
	}

	fun open() {
		val key = "$kind|${query.trim()}"
		if (key == shown) return
		shown = key
		fetch(true)
	}

	fun nearEnd() {
		if (more && !loading) fetch(false)
	}

	private fun fetch(reset: Boolean) {
		val key = shown
		val q = query.trim()
		val what = kind
		if (reset) {
			offset = 0
			hits.clear()
			title = tr("Загружаю…", "Loading…")
		}
		loading = true
		val from = offset
		state.load {
			val found = try {
				lookUpInstalled()
				Modrinth.search(q, state.ver.mc, what, from)
			} finally {
				loading = false
			}
			SwingUtilities.invokeLater {
				if (key != shown) return@invokeLater
				if (from == 0) hits.clear()
				hits.addAll(found)
				offset = from + found.size
				more = found.size == Modrinth.PAGE
				title = if (found.isEmpty() && from == 0) tr("Ничего не найдено", "Nothing found") else if (q.isEmpty()) tr("Популярное", "Popular") else ""
			}
		}
	}
}
