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
		val answers = games.mapValues { (_, game) -> answer(game, "status.json") }
		ask(games.values, answers.values, "status")
		wait(games.values, answers.values, 5)
		return buildMap {
			for ((name, file) in answers) {
				val said = try {
					JsonParser.parseString(Files.readString(file)) as? JsonObject
				} catch (e: IOException) {
					null
				} catch (e: JsonParseException) {
					null
				}
				if (said != null) put(name, said)
			}
		}
	}

	/** A picture of the game as JPEG, or null when it doesn't answer. One that saves power needs a few seconds to draw it. */
	fun shot(game: Path): ByteArray? {
		val file = answer(game, "shot.png")
		ask(listOf(game), listOf(file), "shot")
		wait(listOf(game), listOf(file), 10)
		if (!Files.isRegularFile(file)) return null
		val picture = ImageIO.read(file.toFile()) ?: return null
		Files.deleteIfExists(file)
		return jpeg(picture)
	}

	private fun answer(game: Path, name: String): Path = game.resolve("config").resolve("aether").resolve("answer").resolve(name)

	private fun ask(games: Collection<Path>, answers: Collection<Path>, word: String) {
		// what an earlier question left behind isn't the answer to this one
		answers.forEach { Files.deleteIfExists(it) }
		for (game in games) {
			val aside = game.resolve("$QUESTION.tmp")
			try {
				Files.writeString(aside, word)
				Files.move(aside, game.resolve(QUESTION), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
			} catch (e: IOException) {
				// not asked, so it won't answer
				LauncherState.record(e)
			}
		}
	}

	private fun wait(games: Collection<Path>, answers: Collection<Path>, seconds: Int) {
		val until = System.nanoTime() + seconds * 1_000_000_000L
		while (System.nanoTime() < until && !answers.all { Files.isRegularFile(it) }) Thread.sleep(100)
		// a game that never read it must not find it on its next start
		games.forEach { Files.deleteIfExists(it.resolve(QUESTION)) }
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
