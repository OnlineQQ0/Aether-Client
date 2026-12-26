package dev.aether.launcher

import androidx.compose.ui.graphics.toArgb
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.Point
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Area
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import javax.imageio.ImageIO
import kotlin.io.path.exists
import kotlin.io.path.nameWithoutExtension

/** Something done to a picture, in its own pixels. */
sealed interface Touch {
	data class Crop(val area: Rectangle) : Touch
	data class Blur(val area: Rectangle) : Touch
	data class Arrow(val from: Point, val to: Point) : Touch
}

/** Puts the touches on a picture, one after another. What the page shows is made here as well, so it is what gets saved. */
object Retouch {
	/** The part to keep, or null for all of it; the last crop counts. */
	fun crop(picture: BufferedImage, touches: List<Touch>): Rectangle? =
		touches.filterIsInstance<Touch.Crop>().lastOrNull()?.area?.intersection(Rectangle(picture.width, picture.height))

	/** Everything but the crop. */
	fun paint(picture: BufferedImage, touches: List<Touch>): BufferedImage {
		val painted = BufferedImage(picture.width, picture.height, BufferedImage.TYPE_INT_RGB)
		val g = painted.createGraphics()
		g.drawImage(picture, 0, 0, null)
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
		// how much larger it is than a full HD one
		val unit = maxOf(picture.width / 1920.0, picture.height / 1080.0)
		for (touch in touches) when (touch) {
			is Touch.Blur -> blur(painted, g, touch.area.intersection(Rectangle(picture.width, picture.height)), maxOf(unit, 1.0))
			is Touch.Arrow -> arrow(g, touch.from, touch.to, unit)
			is Touch.Crop -> {}
		}
		g.dispose()
		return painted
	}

	fun finish(picture: BufferedImage, touches: List<Touch>): BufferedImage {
		val painted = paint(picture, touches)
		val area = crop(picture, touches) ?: return painted
		val cut = BufferedImage(area.width, area.height, BufferedImage.TYPE_INT_RGB)
		cut.createGraphics().apply { drawImage(painted, -area.x, -area.y, null) }.dispose()
		return cut
	}

	/** Saves what became of a screenshot as a new picture next to it. */
	fun save(file: Path, picture: BufferedImage, touches: List<Touch>): Path {
		val part = file.resolveSibling(file.nameWithoutExtension + ".part")
		try {
			ImageIO.write(finish(picture, touches), "png", part.toFile())
			// an edited copy edited again is numbered along with the others instead of piling up the word
			val name = file.nameWithoutExtension.replace(Regex(" (правка|edit)( \\d+)?$"), "") + tr(" правка", " edit")
			val target = generateSequence(1) { it + 1 }.map { file.resolveSibling(if (it == 1) "$name.png" else "$name $it.png") }.first { !it.exists() }
			return Files.move(part, target, StandardCopyOption.ATOMIC_MOVE)
		} finally {
			Files.deleteIfExists(part)
		}
	}

	/**
	 * Leaves only the average colours of large patches and spreads them out again. A usual blur or a fine mosaic keeps
	 * enough of a line of text to work out what it said; here one colour stands for several letters.
	 */
	private fun blur(picture: BufferedImage, g: Graphics2D, area: Rectangle, unit: Double) {
		val patch = minOf(area.width, area.height).coerceIn((24 * unit).toInt(), (64 * unit).toInt())
		val columns = (area.width + patch - 1) / patch
		val rows = (area.height + patch - 1) / patch
		val pixels = picture.getRGB(area.x, area.y, area.width, area.height, null, 0, area.width)
		val patches = BufferedImage(columns, rows, BufferedImage.TYPE_INT_RGB)
		for (row in 0 until rows) for (column in 0 until columns) {
			val x1 = column * area.width / columns
			val x2 = (column + 1) * area.width / columns
			val y1 = row * area.height / rows
			val y2 = (row + 1) * area.height / rows
			var red = 0L
			var green = 0L
			var blue = 0L
			for (y in y1 until y2) for (x in x1 until x2) {
				val rgb = pixels[y * area.width + x]
				red += rgb shr 16 and 255
				green += rgb shr 8 and 255
				blue += rgb and 255
			}
			val count = (x2 - x1) * (y2 - y1)
			patches.setRGB(column, row, ((red / count).toInt() shl 16) or ((green / count).toInt() shl 8) or (blue / count).toInt())
		}
		g.drawImage(patches, area.x, area.y, area.width, area.height, null)
	}

	private fun arrow(g: Graphics2D, from: Point, to: Point, unit: Double) {
		val length = from.distance(to)
		val head = minOf(34 * unit, length * 0.6)
		val half = head * 0.42
		val thick = minOf(4 * unit, half * 0.5)
		// drawn along the x axis with its tip at the end, then turned
		val shape = Path2D.Double().apply {
			moveTo(0.0, -thick)
			lineTo(length - head, -thick)
			lineTo(length - head, -half)
			lineTo(length, 0.0)
			lineTo(length - head, half)
			lineTo(length - head, thick)
			lineTo(0.0, thick)
			closePath()
		}
		val turn = AffineTransform.getTranslateInstance(from.x.toDouble(), from.y.toDouble()).apply { rotate((to.x - from.x).toDouble(), (to.y - from.y).toDouble()) }
		val placed = Area(turn.createTransformedShape(shape))
		g.color = Color.WHITE
		g.stroke = BasicStroke((5 * unit).toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
		g.draw(placed)
		g.color = Color(Aether.Accent.toArgb())
		g.fill(placed)
	}
}
