package dev.aether.launcher

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The night behind the window, alive: the sky, an aurora drifting across it in two layers that ripple and shimmer, the
 * three ranges of mountains in front, and twinkling stars. The menu of the client draws the same scene.
 */
private object Night {
	val layers: List<ImageBitmap> by lazy { listOf("sky", "mountains_far", "mountains_mid", "mountains_near").map(::picture) }
	val band: ImageBitmap by lazy { picture("aurora_band") }
	val stars: List<Triple<Float, Float, Float>> by lazy {
		val random = java.util.Random(0xAE7E4L)
		List(110) { Triple(random.nextFloat(), random.nextFloat() * random.nextFloat() * 0.75f, random.nextFloat() * 6.28f) }
	}

	fun picture(name: String): ImageBitmap = ImageIO.read(Night::class.java.getResource("/bg/$name.png")).toComposeImageBitmap()
}

/** Seconds since the window opened, for the slow movements of the sky; read it inside drawing, so only drawing repeats. */
@Composable
fun skyClock(): State<Float> = rememberInfiniteTransition(label = "sky").animateFloat(
	initialValue = 0f, targetValue = 3600f,
	animationSpec = infiniteRepeatable(tween(3_600_000, easing = LinearEasing)), label = "seconds",
)

/**
 * Draws the scene. lift moves a layer down by that many units (the splash lets the mountains rise into place), shown
 * fades it; layer 0 is the sky, 1 to 3 the mountains, far to near.
 */
fun DrawScope.night(seconds: Float, lift: (Int) -> Float = { 0f }, shown: (Int) -> Float = { 1f }, starsShown: Float = 1f) {
	Night.layers.forEachIndexed { i, layer ->
		val scale = maxOf(size.width / layer.width, size.height / layer.height)
		val w = layer.width * scale
		val h = layer.height * scale
		drawImage(
			layer,
			dstOffset = IntOffset(((size.width - w) / 2).roundToInt(), (size.height - h + lift(i) * density).roundToInt()),
			dstSize = IntSize(w.roundToInt() + 1, h.roundToInt() + 1),
			alpha = shown(i),
		)
		if (i == 0) aurora(seconds, shown(1))
	}
	drawRect(Brush.verticalGradient(0.35f to Color(8, 9, 14, 0), 1f to Color(8, 9, 14, 215)))
	Night.stars.forEach { (x, y, phase) ->
		val twinkle = 0.45f + 0.55f * (sin(seconds * 2.4f + phase) + 1) / 2
		drawCircle(
			Color.White.copy(alpha = twinkle * 0.75f * starsShown),
			radius = (if (phase > 5.6f) 1.3f else 0.8f) * density,
			center = Offset(x * size.width, y * size.height),
		)
	}
}

/**
 * The aurora band in narrow upright strips, each lifted by a slow wave of its own place along the band, so the
 * curtains ripple while the whole band drifts sideways; a second, fainter copy drifts the other way. The band wraps
 * around seamlessly, so it can drift for ever.
 */
private fun DrawScope.aurora(seconds: Float, alpha: Float) {
	val band = Night.band
	val top = size.height * 0.01f
	val height = size.height * 0.46f
	val scale = height / band.height
	val strips = 160
	val stripWidth = size.width / strips
	val source = (stripWidth / scale).roundToInt().coerceAtLeast(1)
	for (copy in 0..1) {
		val speed = if (copy == 0) 7f else -4.5f
		val strength = alpha * if (copy == 0) 0.6f else 0.32f
		for (i in 0 until strips) {
			val x = i * stripWidth
			val u = Math.floorMod((x / scale + seconds * speed + copy * 731).roundToInt(), band.width)
			val turn = u.toFloat() / band.width * 2 * PI.toFloat()
			val wave = sin(turn * 3 + seconds * 0.35f + copy * 2f) * 0.03f + sin(turn * 8 - seconds * 0.6f) * 0.01f
			val shimmer = 0.7f + 0.3f * sin(turn * 13 + seconds * 0.9f + copy * 1.7f)
			val y = (top + wave * size.height).roundToInt()
			val first = minOf(source, band.width - u)
			drawImage(band, IntOffset(u, 0), IntSize(first, band.height), IntOffset(x.roundToInt(), y), IntSize((first * scale).roundToInt() + 1, height.roundToInt()), alpha = strength * shimmer)
			if (first < source) {
				drawImage(band, IntOffset(0, 0), IntSize(source - first, band.height), IntOffset((x + first * scale).roundToInt(), y), IntSize(((source - first) * scale).roundToInt() + 1, height.roundToInt()), alpha = strength * shimmer)
			}
		}
	}
}
