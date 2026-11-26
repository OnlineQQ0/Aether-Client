package dev.aether.launcher

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.isForwardPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.WindowScope
import kotlinx.coroutines.launch
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

const val W = 1100
const val H = 640
const val SIDE = 232
const val TOP = 64
const val PW = W - SIDE
const val PH = H - TOP

/** Places a child at fixed coordinates, in the launcher's own units. */
fun Modifier.at(x: Int, y: Int, width: Int? = null, height: Int? = null): Modifier {
	var placed = offset(x.dp, y.dp)
	if (width != null) placed = placed.width(width.dp)
	if (height != null) placed = placed.height(height.dp)
	return placed
}

@Composable
fun Text(text: String, style: TextStyle, modifier: Modifier = Modifier) = BasicText(text, modifier, style = style)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun WindowScope.Shell(state: LauncherState, minimise: () -> Unit, close: () -> Unit) {
	// the opening: one clock, and every part of the window takes its own slice of it
	val opening = remember { Animatable(0f) }
	LaunchedEffect(Unit) {
		// the window reaches the screen a few frames after it is composed; the clock waits for it, or the start is lost
		repeat(3) { androidx.compose.runtime.withFrameNanos { } }
		opening.animateTo(INTRO_MS.toFloat(), tween(INTRO_MS, easing = androidx.compose.animation.core.LinearEasing))
	}
	fun part(delay: Int, ms: Int) = EaseOut.transform(((opening.value - delay) / ms).coerceIn(0f, 1f))
	val nav = state.nav
	val reading = nav.project != null || nav.tab != Tab.Play
	val dim by animateFloatAsState(if (reading) 150 / 255f else 0f, tween(300, easing = EaseOut))
	Box(
		Modifier.size(W.dp, H.dp).alpha(part(0, 260)).clip(RoundedCornerShape(11.dp)).background(Aether.Bg)
			.onPointerEvent(PointerEventType.Press) {
				// back and forward like in a browser: the mouse's side buttons
				if (it.buttons.isBackPressed) state.back() else if (it.buttons.isForwardPressed) state.forward()
			},
	) {
		val settle = part(0, 2000)
		Image(backdrop, null, Modifier.fillMaxSize().graphicsLayer { scaleX = 1.06f - 0.06f * settle; scaleY = scaleX }, contentScale = ContentScale.Crop)
		Box(Modifier.at(SIDE, 0, PW, H).background(Color(8, 9, 14).copy(alpha = dim)))
		WindowDraggableArea(Modifier.at(0, 0, W, TOP)) { Box(Modifier.fillMaxSize()) }
		Box(Modifier.fillMaxSize().rise(part(SPLASH_MS + 40, 360), x = -20f)) { Sidebar(state) }
		Box(Modifier.at(SIDE, 0, 1, H).background(Color.White.copy(alpha = 16 / 255f)).alpha(part(SPLASH_MS, 300)))
		Box(Modifier.fillMaxSize().rise(part(SPLASH_MS + 120, 320), y = -8f)) {
			Tabs(state)
			Box(Modifier.at(W - 78, 14)) { WindowButton(close = false, onClick = minimise) }
			Box(Modifier.at(W - 44, 14)) { WindowButton(close = true, onClick = close) }
		}

		val drift = with(LocalDensity.current) { 14.dp.roundToPx() }
		AnimatedContent(
			targetState = nav,
			modifier = Modifier.at(SIDE, TOP, PW, PH).rise(part(SPLASH_MS + 180, 380), y = 16f),
			transitionSpec = {
				val dir = state.direction
				// the new page fades in from the first frame and drifts into place; the old one is gone within the first
				// third, before the new one is bright enough for the two to show through each other
				(fadeIn(tween(300, easing = EaseOut)) + slideInHorizontally(tween(300, easing = EaseOut)) { dir * drift }) togetherWith
					(fadeOut(tween(100, easing = EaseOut)) + slideOutHorizontally(tween(300, easing = EaseOut)) { -dir * drift / 2 }) using
					SizeTransform(clip = false)
			},
			label = "page",
		) { shown -> Page(state, shown) }

		val status = if (state.busy && state.status.isEmpty()) "Работаю…" else state.status
		Label(status, Aether.body(12.5.sp, state.statusColor), Modifier.at(SIDE + 28, H - 36, PW - 56 - if (state.busy) 100 else 0).rise(part(SPLASH_MS + 180, 380), y = 16f))
		if (state.busy) AetherButton("Отменить", Kind.Glass, Modifier.at(W - 28 - 92, H - 42, 92, 26)) { state.cancel() }
		val splash = 1 - part(SPLASH_MS - 200, 320)
		if (splash > 0) Splash(opening.value, splash)
		Box(Modifier.fillMaxSize().border(1.dp, Color.White.copy(alpha = 28 / 255f), RoundedCornerShape(11.dp)))
	}
}

private const val SPLASH_MS = 1700
private const val INTRO_MS = 2700

/**
 * The splash while the launcher opens: the mountains of the backdrop settle in layers under twinkling stars, the mark
 * draws its outline and fills, the wordmark comes in letter by letter over a line filling from violet into blue. Then
 * it fades and the window gathers in its place.
 */
@Composable
private fun Splash(clock: Float, alpha: Float) {
	fun at(delay: Int, ms: Int) = EaseOut.transform(((clock - delay) / ms).coerceIn(0f, 1f))
	Box(Modifier.fillMaxSize().alpha(alpha).background(Aether.Bg)) {
		Canvas(Modifier.fillMaxSize()) {
			val settle = at(0, 1400)
			splashLayers.forEachIndexed { i, layer ->
				// nearer mountains travel further, so the scene gains depth as it settles
				val lift = if (i == 0) 0f else (8f + 14f * i) * (1 - settle) * density
				val scale = maxOf(size.width / layer.width, size.height / layer.height)
				val w = layer.width * scale
				val h = layer.height * scale
				drawImage(
					layer,
					dstOffset = androidx.compose.ui.unit.IntOffset(((size.width - w) / 2).toInt(), (size.height - h + lift).toInt()),
					dstSize = androidx.compose.ui.unit.IntSize(w.toInt() + 1, h.toInt() + 1),
					alpha = if (i == 0) 1f else at(i * 120, 700),
				)
			}
			drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(0.35f to Color(8, 9, 14, 0), 1f to Color(8, 9, 14, 230)))
			drawRect(Color(8, 9, 14).copy(alpha = 0.35f))
			val seconds = clock / 1000f
			splashStars.forEach { (x, y, phase) ->
				val twinkle = 0.45f + 0.55f * kotlin.math.sin(seconds * 2.4f + phase).coerceIn(-1f, 1f).let { (it + 1) / 2 }
				drawCircle(Color.White.copy(alpha = twinkle * 0.8f * at(0, 600)), radius = if (phase > 5.6f) 1.3f * density else 0.8f * density, center = androidx.compose.ui.geometry.Offset(x * size.width, y * size.height))
			}
		}
		androidx.compose.foundation.layout.Column(Modifier.align(androidx.compose.ui.Alignment.Center), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
			Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
				Canvas(Modifier.size(44.dp)) {
					val mark = markPath(size.width)
					val outline = androidx.compose.ui.graphics.Path()
					androidx.compose.ui.graphics.PathMeasure().apply {
						setPath(mark, false)
						getSegment(0f, length * at(100, 520), outline, true)
					}
					drawPath(outline, Aether.Accent, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.6f * density, join = androidx.compose.ui.graphics.StrokeJoin.Round))
					drawPath(mark, Aether.Accent.copy(alpha = at(480, 300)))
				}
				Spacer(Modifier.width(18.dp))
				"AETHER".forEachIndexed { i, letter ->
					Text(letter.toString(), Aether.title(36.sp), Modifier.rise(at(300 + i * 55, 420), y = 10f))
				}
			}
			Spacer(Modifier.height(10.dp))
			Text("L A U N C H E R", Aether.bold(10.sp, Aether.Dim), Modifier.rise(at(700, 400), y = 6f))
			Spacer(Modifier.height(24.dp))
			Canvas(Modifier.size(200.dp, 1.dp).alpha(at(600, 300))) {
				drawRect(Color.White.copy(alpha = 0.12f))
				val filled = EaseSmooth.transform(((clock - 650) / 900).coerceIn(0f, 1f))
				drawRect(
					androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Aether.Accent, Color(0xFF4CC9F0)), endX = size.width),
					size = size.copy(width = size.width * filled),
				)
			}
		}
		Text(
			"Minecraft 1.21.11  ·  Fabric", Aether.body(11.5.sp, Aether.Dim),
			Modifier.align(androidx.compose.ui.Alignment.BottomCenter).padding(bottom = 26.dp).alpha(at(900, 400)),
		)
	}
}

/** The backdrop's layers apart, so the splash can move them separately; their final places match the backdrop. */
private val splashLayers: List<ImageBitmap> by lazy {
	listOf("sky", "mountains_far", "mountains_mid", "mountains_near").mapNotNull { layer ->
		runCatching { ImageIO.read(LauncherState::class.java.getResource("/bg/$layer.png")).toComposeImageBitmap() }.getOrNull()
	}
}

private val splashStars: List<Triple<Float, Float, Float>> by lazy {
	val random = java.util.Random(0xAE7E4L)
	List(110) { Triple(random.nextFloat(), random.nextFloat() * random.nextFloat() * 0.75f, random.nextFloat() * 6.28f) }
}

/** Fades in while moving the last few units into place from (x, y). */
private fun Modifier.rise(progress: Float, x: Float = 0f, y: Float = 0f) = graphicsLayer {
	alpha = progress
	translationX = x * (1 - progress) * density
	translationY = y * (1 - progress) * density
}

@Composable
private fun Page(state: LauncherState, nav: Nav) {
	when {
		nav.project != null -> DetailPage(state, nav.project)
		nav.tab == Tab.Mods && nav.versionsOf != null -> VersionsPage(state, nav.versionsOf)
		else -> when (nav.tab) {
			Tab.Play -> PlayPage(state)
			Tab.Mods -> ModsPage(state)
			Tab.Catalog -> CatalogPage(state)
			Tab.Packs -> PacksPage(state)
			Tab.Console -> ConsolePage(state)
			Tab.Settings -> SettingsPage(state)
			Tab.Shaders -> ShadersPage(state)
			Tab.Worlds -> WorldsPage(state)
			Tab.Shots -> ShotsPage(state)
		}
	}
}

/** The tabs along the top; the light behind the chosen one slides to the next instead of jumping. */
@Composable
private fun Tabs(state: LauncherState) {
	val places = remember { mutableStateMapOf<Tab, Pair<Float, Float>>() }
	val current = state.nav.tab
	val x = remember { Animatable(-1f) }
	val width = remember { Animatable(0f) }
	val target = places[current]
	LaunchedEffect(current, target) {
		if (target == null) return@LaunchedEffect
		if (x.value < 0) {
			x.snapTo(target.first)
			width.snapTo(target.second)
			return@LaunchedEffect
		}
		launch { x.animateTo(target.first, tween(280, easing = EaseSmooth)) }
		launch { width.animateTo(target.second, tween(280, easing = EaseSmooth)) }
	}
	val density = LocalDensity.current
	Box(Modifier.at(SIDE + 14, 18, null, 30)) {
		if (x.value >= 0) {
			with(density) {
				Box(Modifier.offset(x.value.toDp()).size(width.value.toDp(), 30.dp).background(Color.White.copy(alpha = 30 / 255f), RoundedCornerShape(50)))
			}
		}
		Row {
			Tab.entries.forEach { tab ->
				AetherButton(
					tab.title, Kind.Tab,
					Modifier.height(30.dp).padding(end = 2.dp).onGloballyPositioned { places[tab] = it.positionInParent().x to it.size.width.toFloat() },
					enabled = tab == Tab.Play || state.installed,
					selected = tab == current,
				) { state.go(Nav(tab)) }
			}
		}
	}
}

@Composable
private fun Sidebar(state: LauncherState) {
	Box(Modifier.at(0, 0, SIDE, H).background(Aether.Bg.copy(alpha = 218 / 255f)))
	Canvas(Modifier.at(24, 22, 22, 22)) { drawPath(markPath(size.width), Aether.Accent) }
	Text("AETHER", Aether.title(19.sp), Modifier.at(56, 20))
	Text("L A U N C H E R", Aether.bold(9.5.sp, Aether.Dim), Modifier.at(57, 44))
	Text("В Е Р С И И", Aether.bold(9.5.sp, Aether.Dim), Modifier.at(24, 90))

	val installed = state.installed
	Box(
		Modifier.at(14, 112, SIDE - 28, 56).clip(RoundedCornerShape(8.dp)).background(Aether.Accent.copy(alpha = 38 / 255f))
			.border(1.dp, Aether.Accent.copy(alpha = 130 / 255f), RoundedCornerShape(8.dp)),
	) {
		Text(state.ver.mc, Aether.bold(15.sp), Modifier.at(14, 10))
		Row(Modifier.at(14, 33), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
			Dot(if (installed) Aether.Ok else Aether.Dim)
			Spacer(Modifier.width(6.dp))
			Text(if (installed) "установлена" else "не установлена", Aether.body(11.5.sp, Aether.Muted))
		}
	}

	val games = remember(state.revision) { state.playingCount }
	Row(Modifier.at(24, H - 38), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
		Dot(if (games > 0) Aether.Ok else Aether.Dim)
		Spacer(Modifier.width(7.dp))
		Text(
			when (games) {
				0 -> "Свой запуск  ·  Java ${Runtime.version().feature()}"
				1 -> "Игра запущена"
				else -> "Запущено игр: $games"
			},
			Aether.body(11.5.sp, Aether.Muted),
		)
	}
}

@Composable
fun Dot(color: Color, size: Dp = 7.dp) = Box(Modifier.size(size).background(color, CircleShape))

/** The night behind the window: the client's menu sky, its mountains, and a dark fade at the bottom. */
private val backdrop: ImageBitmap by lazy {
	// twice the window, so it stays sharp on scaled displays
	val scale = 2
	val out = BufferedImage(W * scale, H * scale, BufferedImage.TYPE_INT_RGB)
	val g = out.createGraphics()
	g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
	g.color = java.awt.Color(0x0E1016)
	g.fillRect(0, 0, out.width, out.height)
	for (layer in listOf("sky", "mountains_far", "mountains_mid", "mountains_near")) {
		val img = runCatching { ImageIO.read(LauncherState::class.java.getResource("/bg/$layer.png")) }.getOrNull() ?: continue
		val s = maxOf(out.width.toDouble() / img.width, out.height.toDouble() / img.height)
		val w = Math.ceil(img.width * s).toInt()
		val h = Math.ceil(img.height * s).toInt()
		g.drawImage(img, (out.width - w) / 2, out.height - h, w, h, null)
	}
	g.paint = GradientPaint(0f, out.height * 0.35f, java.awt.Color(8, 9, 14, 0), 0f, out.height.toFloat(), java.awt.Color(8, 9, 14, 215))
	g.fillRect(0, 0, out.width, out.height)
	g.dispose()
	out.toComposeImageBitmap()
}
