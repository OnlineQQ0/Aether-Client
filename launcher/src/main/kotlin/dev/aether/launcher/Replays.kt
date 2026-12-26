package dev.aether.launcher

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.Semaphore
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.nameWithoutExtension

/**
 * The clips Instant Replay saves, seen through the same ffmpeg that recorded them. Cutting copies the streams instead of
 * encoding them again, so a clip can only start on a keyframe; the client records one every two seconds.
 */
object Replays {
	/** A clip's length and keyframes in seconds, with a small picture of each keyframe. */
	class Clip(val seconds: Double, val keys: List<Double>, val pictures: List<Path>)

	val folder: Path = Path.of(System.getProperty("user.home"), "Videos", "Aether")
	private val ffmpeg: Path get() = Installer.home().resolve("tools").resolve("ffmpeg").resolve("ffmpeg.exe")
	/** Covers and keyframes; they are made again when they are gone. */
	val cache: Path = Path.of(System.getProperty("java.io.tmpdir"), "aether-launcher-replays")
	/** Each ffmpeg decodes on several threads already, so a page of clips doesn't start them all at once. */
	private val slots = Semaphore(2)

	val canCut get() = ffmpeg.isRegularFile()

	fun list(): List<Path> = runCatching { folder.listDirectoryEntries("*.mp4") }.getOrDefault(emptyList())
		.filter { !it.fileName.toString().endsWith(PART) }
		.sortedByDescending { it.toFile().lastModified() }

	/** A picture from one second in and the clip's length; null when ffmpeg isn't there or can't read the file. */
	fun cover(file: Path): Pair<Path, Double>? {
		if (!canCut) return null
		val picture = cacheOf(file).resolve("cover.jpg")
		val length = cacheOf(file).resolve("length")
		if (!picture.exists() || !length.exists()) {
			val log = run("-y", "-ss", "1", "-i", file.toString(), "-frames:v", "1", "-an", "-vf", "scale=400:-2", picture.toString())
			// a clip shorter than a second has nothing there
			if (!picture.exists()) run("-y", "-i", file.toString(), "-frames:v", "1", "-an", "-vf", "scale=400:-2", picture.toString())
			if (!picture.exists()) return null
			Files.writeString(length, (lengthIn(log) ?: return null).toString())
		}
		return picture to Files.readString(length).toDouble()
	}

	/** Reads the clip for cutting. Only keyframes are decoded, so even five minutes take a moment. */
	fun read(file: Path): Clip {
		val into = cacheOf(file)
		into.listDirectoryEntries("key*.jpg").forEach(Files::deleteIfExists)
		val log = run(
			"-y", "-skip_frame", "nokey", "-i", file.toString(), "-an", "-vf", "scale=160:-2,showinfo", "-fps_mode", "passthrough",
			into.resolve("key%04d.jpg").toString(),
		)
		val keys = Regex("pts_time:([0-9.]+)").findAll(log).map { it.groupValues[1].toDouble() }.toList()
		val pictures = into.listDirectoryEntries("key*.jpg").sorted()
		val seconds = lengthIn(log)
		if (seconds == null || keys.isEmpty() || pictures.isEmpty()) throw IOException(tr("не удалось прочитать ${file.fileName}", "couldn't read ${file.fileName}"))
		return Clip(seconds, keys, pictures)
	}

	/** The picture at a moment of the clip, null past its last frame. */
	fun frame(file: Path, at: Double): ByteArray? {
		val picture = Files.createTempFile(cacheOf(file), "frame", ".jpg")
		try {
			run("-y", "-ss", at.toString(), "-i", file.toString(), "-frames:v", "1", "-an", "-vf", "scale=1200:-2", "-q:v", "3", picture.toString())
			return Files.readAllBytes(picture).takeIf { it.isNotEmpty() }
		} finally {
			Files.deleteIfExists(picture)
		}
	}

	/** Saves the part from a keyframe to a moment as a new clip next to the original, which stays as it is. */
	fun cut(file: Path, from: Double, to: Double): Path {
		val part = file.resolveSibling(file.nameWithoutExtension + PART)
		try {
			// a hair past the keyframe: rounded down, the time would land on the one before it
			run(
				"-y", "-ss", (if (from <= 0.0) 0.0 else from + 0.002).toString(), "-i", file.toString(), "-t", (to - from).toString(),
				"-map", "0:v:0", "-map", "0:a?", "-c", "copy",
				// or the first frame ends up a hair before zero, where players and the next cut skip it
				"-avoid_negative_ts", "make_zero", "-movflags", "+faststart", part.toString(), strict = true,
			)
			// a part of a part is numbered along with the others instead of piling up the word
			val name = file.nameWithoutExtension.replace(Regex(" (отрезок|cut)( \\d+)?$"), "") + tr(" отрезок", " cut")
			val target = generateSequence(1) { it + 1 }.map { file.resolveSibling(if (it == 1) "$name.mp4" else "$name $it.mp4") }.first { !it.exists() }
			return Files.move(part, target, StandardCopyOption.ATOMIC_MOVE)
		} finally {
			Files.deleteIfExists(part)
		}
	}

	private fun cacheOf(file: Path): Path =
		Files.createDirectories(cache.resolve(Integer.toHexString(file.toString().hashCode()) + "-" + file.toFile().lastModified()))

	private fun lengthIn(log: String): Double? {
		val (h, m, s) = Regex("Duration: (\\d+):(\\d+):([0-9.]+)").find(log)?.destructured ?: return null
		return h.toInt() * 3600 + m.toInt() * 60 + s.toDouble()
	}

	/** Runs ffmpeg to its end and returns what it said; [strict] turns a failure into an exception. Interrupting ends ffmpeg too. */
	private fun run(vararg args: String, strict: Boolean = false): String {
		slots.acquire()
		try {
			val log = Files.createTempFile("aether-ffmpeg", ".log")
			val process = ProcessBuilder(listOf(ffmpeg.toString(), "-hide_banner", "-nostdin") + args)
				.redirectErrorStream(true).redirectOutput(log.toFile()).start()
			try {
				val code = process.waitFor()
				val said = String(Files.readAllBytes(log), Charsets.UTF_8)
				if (strict && code != 0) throw IOException(said.lines().lastOrNull { it.isNotBlank() } ?: "ffmpeg: $code")
				return said
			} finally {
				if (process.isAlive) process.destroyForcibly().onExit().join()
				Files.deleteIfExists(log)
			}
		} finally {
			slots.release()
		}
	}

	private const val PART = ".part.mp4"
}
