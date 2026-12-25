package dev.aether.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.runtime.State
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Shader as SkiaShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeShader
import kotlinx.coroutines.delay
import java.awt.AlphaComposite
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.time.LocalDate
import javax.imageio.ImageIO
import kotlin.math.roundToInt
import kotlin.math.sin

/** Snow on the mountains and in the air, from December to the middle of January; the client's menu has the same. */
object Winter {
	val season = LocalDate.now().let { it.monthValue == 12 || it.monthValue == 1 && it.dayOfMonth <= 15 }
	var wanted by mutableStateOf(true)
	val on get() = season && wanted
}

/**
 * The night behind the window, alive: the sky, an aurora drifting across it in two layers that ripple and shimmer, the
 * three ranges of mountains in front, and twinkling stars. The menu of the client draws the same scene.
 */
private object Night {
	private val names = listOf("sky", "mountains_far", "mountains_mid", "mountains_near")
	/** The pictures as they are and as Skia takes them: sixty megabytes that only the splash and the flattening need. */
	private var originals: List<BufferedImage>? = null
	private var layers: List<ImageBitmap>? = null

	private fun read(name: String) = ImageIO.read(Night::class.java.getResource("/bg/$name.png"))

	private fun originals() = originals ?: names.map { name ->
		read(name).also {
			if (Winter.on && name != "sky") it.createGraphics().apply {
				// the picture of the snow is the lowest part of the mountains' one; softer than in the client, words stand on it here
				val snow = read(name.replace("mountains", "snow"))
				composite = AlphaComposite.SrcOver.derive(0.75f)
				drawImage(snow, 0, it.height - snow.height, null)
				dispose()
			}
		}
	}.also { originals = it }

	fun layers() = layers ?: originals().map { it.toPicture() }.also { layers = it }

	/** Called when the splash is over; the window's own sky is flattened by then. */
	fun splashOver() {
		originals = null
		layers = null
	}

	/** How near a flake is, where it starts across and down, the pace of its sway and where in the sway it starts. */
	class Flake(val near: Float, val x: Float, val y: Float, val pace: Float, val phase: Float)

	/** By how near they are, in a few steps: a step is drawn in one call. */
	val flakes: List<List<Flake>> by lazy {
		val random = java.util.Random(0x5709L)
		List(110) { Flake(random.nextFloat().let { it * it }, random.nextFloat(), random.nextFloat(), 0.4f + 0.6f * random.nextFloat(), random.nextFloat() * 6.28f) }
			.groupBy { (it.near * 4).roundToInt() }.values.toList()
	}

	val stars: List<Triple<Float, Float, Float>> by lazy {
		val random = java.util.Random(0xAE7E4L)
		List(110) { Triple(random.nextFloat(), random.nextFloat() * random.nextFloat() * 0.75f, random.nextFloat() * 6.28f) }
	}

	/**
	 * The sky and everything in front of the aurora, each flattened into one picture the size of the window. Drawing
	 * four 1920 x 1080 layers on every frame of the sky cost more than the frame itself.
	 */
	private var flat: Flat? = null

	private class Flat(val size: IntSize, val winter: Boolean, val sky: ImageBitmap, val front: ImageBitmap)

	fun flattened(width: Int, height: Int): Pair<ImageBitmap, ImageBitmap> {
		val winter = Winter.on
		flat?.takeIf { it.size == IntSize(width, height) && it.winter == winter }?.let { return it.sky to it.front }
		// drawn once more, for winter switched on or off or another size: the splash that shares the pictures is long over
		val again = flat != null
		if (again) splashOver()
		val pictures = originals()
		val sky = paint(width, height, BufferedImage.TYPE_INT_RGB) { draw(pictures[0], width, height) }
		val front = paint(width, height, BufferedImage.TYPE_INT_ARGB) {
			pictures.drop(1).forEach { draw(it, width, height) }
			paint = GradientPaint(0f, height * 0.35f, java.awt.Color(8, 9, 14, 0), 0f, height.toFloat(), java.awt.Color(8, 9, 14, 215))
			fillRect(0, 0, width, height)
		}
		flat = Flat(IntSize(width, height), winter, sky, front)
		if (again) splashOver()
		return sky to front
	}

	private fun paint(width: Int, height: Int, type: Int, block: Graphics2D.() -> Unit): ImageBitmap {
		val image = BufferedImage(maxOf(1, width), maxOf(1, height), type)
		image.createGraphics().apply {
			setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
			block()
			dispose()
		}
		return image.toPicture()
	}

	private fun Graphics2D.draw(layer: BufferedImage, width: Int, height: Int) {
		val scale = maxOf(width.toDouble() / layer.width, height.toDouble() / layer.height)
		val w = Math.ceil(layer.width * scale).toInt()
		val h = Math.ceil(layer.height * scale).toInt()
		drawImage(layer, (width - w) / 2, height - h, w, h, null)
	}
}

/** The splash has faded: its full-size pictures can go. */
fun splashOver() = Night.splashOver()

/** The window's sky clock, for anything else that moves with the sky, like the edge of the main button. */
val LocalSky = compositionLocalOf<State<Float>> { mutableFloatStateOf(0f) }

/**
 * Seconds of sky time, for the slow movements of the sky; read it inside drawing, so only drawing repeats. The sky
 * moves only while the window has focus, and 30 times a second: behind the game or another window it stands still and
 * nothing is drawn at all.
 */
@Composable
fun skyClock(): State<Float> {
	val focused = LocalWindowInfo.current.isWindowFocused
	val seconds = remember { mutableFloatStateOf(0f) }
	LaunchedEffect(focused) {
		if (!focused) return@LaunchedEffect
		// a timer, not a frame callback: waiting for frames would make the window draw every frame, changed or not
		var last = System.nanoTime()
		while (true) {
			delay(33)
			val now = System.nanoTime()
			seconds.floatValue += (now - last) / 1e9f
			last = now
		}
	}
	return seconds
}

/**
 * Draws the scene. lift moves a layer down by that many units (the splash lets the mountains rise into place), shown
 * fades it; layer 0 is the sky, 1 to 3 the mountains, far to near.
 */
fun DrawScope.night(seconds: Float, lift: (Int) -> Float = { 0f }, shown: (Int) -> Float = { 1f }, starsShown: Float = 1f) {
	val settled = (1..3).all { lift(it) == 0f && shown(it) == 1f }
	if (settled) {
		// the usual case: two flat pictures and the aurora between them
		val (sky, front) = Night.flattened(size.width.roundToInt(), size.height.roundToInt())
		drawImage(sky)
		aurora(seconds, 1f)
		drawImage(front)
	} else {
		// the splash moves the mountains one by one, for the second and a half it lasts
		Night.layers().forEachIndexed { i, layer ->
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
	}
	// stars in a few brightness steps, one call each: a call per star cost more than the rest of the sky
	val steps = 6
	val byStep = Night.stars.groupBy { (_, _, phase) -> (((sin(seconds * 2.4f + phase) + 1) / 2) * (steps - 1)).roundToInt() }
	for ((step, stars) in byStep) {
		val twinkle = 0.45f + 0.55f * step / (steps - 1)
		for (big in listOf(false, true)) {
			val points = stars.filter { (it.third > 5.6f) == big }.map { Offset(it.first * size.width, it.second * size.height) }
			if (points.isEmpty()) continue
			drawPoints(points, PointMode.Points, Color.White.copy(alpha = twinkle * 0.75f * starsShown), strokeWidth = (if (big) 2.6f else 1.6f) * density, cap = StrokeCap.Round)
		}
	}
	if (Winter.on) snow(seconds, starsShown)
}

/** Falling snow: nearer flakes are larger, brighter and faster. */
private fun DrawScope.snow(seconds: Float, alpha: Float) {
	for (flakes in Night.flakes) {
		val near = flakes.first().near
		val across = (1.6f + 3.4f * near) * density
		val points = flakes.map {
			val sway = sin(seconds * it.pace + it.phase) * (0.004f + 0.008f * near)
			val x = (it.x + seconds * 0.006f + sway).mod(1f)
			val y = (it.y + seconds * (0.03f + 0.055f * near)).mod(1f)
			Offset(x * (size.width + across) - across / 2, y * (size.height + across) - across / 2)
		}
		drawPoints(points, PointMode.Points, Color(0xFFE8EDFF).copy(alpha = (0.27f + 0.5f * near) * alpha), strokeWidth = across, cap = StrokeCap.Round)
	}
}

/**
 * The aurora band, drawn by the graphics card in one pass: each column is lifted by a slow wave of its own place along
 * the band, so the curtains ripple while the whole band drifts sideways; a second, fainter copy drifts the other way.
 * The band wraps around seamlessly, so it can drift for ever.
 */
private val auroraEffect: RuntimeEffect by lazy {
	RuntimeEffect.makeForShader(
		"""
		uniform shader band;
		uniform float2 size;
		uniform float seconds;
		uniform float speed;
		uniform float phase;
		uniform float strength;

		half4 main(float2 p) {
			float tall = size.y * 0.46;
			float scale = tall / 512.0;
			float u = p.x / scale + seconds * speed + phase;
			float turn = fract(u / 2048.0) * 6.2831853;
			float wave = sin(turn * 3.0 + seconds * 0.35 + phase * 0.0027) * 0.03 + sin(turn * 8.0 - seconds * 0.6) * 0.01;
			float v = (p.y - size.y * 0.01 - wave * size.y) / scale;
			if (v < 0.0 || v >= 512.0) return half4(0.0);
			float shimmer = 0.7 + 0.3 * sin(turn * 13.0 + seconds * 0.9 + phase * 0.0023);
			return band.eval(float2(u, v)) * half(strength * shimmer);
		}
		""".trimIndent(),
	)
}

private val bandShader: SkiaShader by lazy {
	val bytes = Night::class.java.getResourceAsStream("/bg/aurora_band.png")!!.use { it.readAllBytes() }
	SkiaImage.makeFromEncoded(bytes).makeShader(FilterTileMode.REPEAT, FilterTileMode.DECAL, SamplingMode.LINEAR, null)
}

private fun DrawScope.aurora(seconds: Float, alpha: Float) {
	if (alpha <= 0f) return
	for ((speed, phase, strength) in listOf(Triple(7f, 0f, 0.5f), Triple(-4.5f, 731f, 0.26f))) {
		val shader = RuntimeShaderBuilder(auroraEffect).apply {
			child("band", bandShader)
			uniform("size", size.width, size.height)
			uniform("seconds", seconds)
			uniform("speed", speed)
			uniform("phase", phase)
			uniform("strength", strength * alpha)
		}.makeShader()
		drawRect(ShaderBrush(shader.asComposeShader()))
	}
}
