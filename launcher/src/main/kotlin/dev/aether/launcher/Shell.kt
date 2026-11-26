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
	val appear = remember { Animatable(0f) }
	LaunchedEffect(Unit) { appear.animateTo(1f, tween(320, easing = EaseSmooth)) }
	val nav = state.nav
	val reading = nav.project != null || nav.tab != Tab.Play
	val dim by animateFloatAsState(if (reading) 150 / 255f else 0f, tween(300, easing = EaseOut))
	Box(
		Modifier.size(W.dp, H.dp).alpha(appear.value).clip(RoundedCornerShape(11.dp)).background(Aether.Bg)
			.onPointerEvent(PointerEventType.Press) {
				// back and forward like in a browser: the mouse's side buttons
				if (it.buttons.isBackPressed) state.back() else if (it.buttons.isForwardPressed) state.forward()
			},
	) {
		Image(backdrop, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
		Box(Modifier.at(SIDE, 0, PW, H).background(Color(8, 9, 14).copy(alpha = dim)))
		WindowDraggableArea(Modifier.at(0, 0, W, TOP)) { Box(Modifier.fillMaxSize()) }
		Sidebar(state)
		Box(Modifier.at(SIDE, 0, 1, H).background(Color.White.copy(alpha = 16 / 255f)))
		Tabs(state)
		Box(Modifier.at(W - 78, 14)) { WindowButton(close = false, onClick = minimise) }
		Box(Modifier.at(W - 44, 14)) { WindowButton(close = true, onClick = close) }

		val drift = with(LocalDensity.current) { 14.dp.roundToPx() }
		AnimatedContent(
			targetState = nav,
			modifier = Modifier.at(SIDE, TOP, PW, PH),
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
		Label(status, Aether.body(12.5.sp, state.statusColor), Modifier.at(SIDE + 28, H - 36, PW - 56))
		Box(Modifier.fillMaxSize().border(1.dp, Color.White.copy(alpha = 28 / 255f), RoundedCornerShape(11.dp)))
	}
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
