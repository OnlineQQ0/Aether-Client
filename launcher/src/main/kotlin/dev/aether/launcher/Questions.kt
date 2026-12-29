package dev.aether.launcher

import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.roundToInt

/**
 * Asks running games about themselves. The question is a file in the game folder with a word per line, the client looks
 * for it once a second and answers with files in `config/aether/answer`.
 */
object Questions {
	private const val QUESTION = "aether-ask"
	/** Wider pictures are made smaller by Telegram all the same. */
	private const val WIDEST = 2560

	/** Where each game is and how its player does; a game that doesn't answer in time is left out. */
	fun status(games: Map<String, Path>): Map<String, JsonObject> {
		val asked = ask(games.values, "status.json", "status")
		wait(asked, 5)
		return buildMap {
			for ((name, game) in games) {
				asked[game]?.let(::read)?.let { put(name, it) }
			}
		}
	}

	/** A picture of the game as JPEG, or null when it doesn't answer. One that saves power needs a few seconds to draw it. */
	fun shot(game: Path): ByteArray? {
		val asked = ask(listOf(game), "shot.png", "shot")
		wait(asked, 10)
		val file = asked[game]?.takeIf { Files.isRegularFile(it) } ?: return null
		val picture = try {
			ImageIO.read(file.toFile())
		} catch (e: IOException) {
			LauncherState.record(e)
			null
		}
		runCatching { Files.deleteIfExists(file) }
		return picture?.let(::jpeg)
	}

	/** Gives a game an order ("leave 900", "go ГРИФ #16") and says what came of it, or null when it doesn't answer. */
	fun order(game: Path, words: String): JsonObject? {
		val asked = ask(listOf(game), "done.json", words)
		wait(asked, 5)
		return asked[game]?.let(::read)
	}

	private fun read(answer: Path): JsonObject? = try {
		JsonParser.parseString(Files.readString(answer)) as? JsonObject
	} catch (e: IOException) {
		null
	} catch (e: JsonParseException) {
		null
	}

	/** Leaves the question with each game. Returns where the answers will be, without the games that couldn't be asked. */
	private fun ask(games: Collection<Path>, name: String, word: String): Map<Path, Path> = games.associateWith { game ->
		game.resolve("config").resolve("aether").resolve("answer").resolve(name)
	}.filter { (game, answer) ->
		val aside = game.resolve("$QUESTION.tmp")
		try {
			// what an earlier question left behind isn't the answer to this one
			Files.deleteIfExists(answer)
			Files.writeString(aside, word)
			Files.move(aside, game.resolve(QUESTION), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
			true
		} catch (e: IOException) {
			LauncherState.record(e)
			false
		}
	}

	private fun wait(asked: Map<Path, Path>, seconds: Int) {
		val until = System.nanoTime() + seconds * 1_000_000_000L
		while (System.nanoTime() < until && !asked.values.all { Files.isRegularFile(it) }) Thread.sleep(100)
		// a game that never read it must not find it on its next start
		asked.keys.forEach { runCatching { Files.deleteIfExists(it.resolve(QUESTION)) } }
	}

	private fun jpeg(picture: BufferedImage): ByteArray {
		val scale = minOf(1.0, WIDEST / picture.width.toDouble())
		val flat = BufferedImage((picture.width * scale).roundToInt(), (picture.height * scale).roundToInt(), BufferedImage.TYPE_INT_RGB)
		flat.createGraphics().apply {
			setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
			drawImage(picture, 0, 0, flat.width, flat.height, Color.BLACK, null)
			dispose()
		}
		val bytes = ByteArrayOutputStream()
		val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
		ImageIO.createImageOutputStream(bytes).use { out ->
			writer.output = out
			writer.write(null, IIOImage(flat, null, null), writer.defaultWriteParam.apply {
				compressionMode = ImageWriteParam.MODE_EXPLICIT
				compressionQuality = 0.9f
			})
		}
		writer.dispose()
		return bytes.toByteArray()
	}
}
