package dev.aether.launcher

import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.foundation.clickable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.isForwardPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.WindowScope
import kotlinx.coroutines.launch
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTargetDropEvent
import java.io.File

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
	var dropping by remember { mutableStateOf(false) }
	val drop = remember {
		object : DragAndDropTarget {
			override fun onEntered(event: DragAndDropEvent) {
				dropping = true
			}

			override fun onExited(event: DragAndDropEvent) {
				dropping = false
			}

			override fun onEnded(event: DragAndDropEvent) {
				dropping = false
			}

			override fun onDrop(event: DragAndDropEvent): Boolean {
				dropping = false
				// a copy, not a move: the files stay where they were dragged from
				(event.nativeEvent as? DropTargetDropEvent)?.acceptDrop(DnDConstants.ACTION_COPY)
				val files = event.awtTransferable.getTransferData(DataFlavor.javaFileListFlavor) as List<*>
				state.addFiles(files.filterIsInstance<File>().map { it.toPath() })
				return true
			}
		}
	}
	val dropLit by animateFloatAsState(if (dropping) 1f else 0f, tween(150, easing = EaseOut))
	val nav = state.nav
	val reading = nav.project != null || nav.tab != Tab.Play
	val dim by animateFloatAsState(if (reading) 0.8f else 0.42f, tween(300, easing = EaseOut))
	Box(
		Modifier.size(W.dp, H.dp).background(Aether.Bg).alpha(part(0, 260))
			.onPointerEvent(PointerEventType.Press) {
				// back and forward like in a browser: the mouse's side buttons
				if (it.buttons.isBackPressed) state.back() else if (it.buttons.isForwardPressed) state.forward()
			}
			.dragAndDropTarget({ state.installed && !state.busy && it.awtTransferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor) }, drop),
	) {
		val settle = part(0, 2000)
		// the clock is read inside the drawing: only the sky redraws every frame, nothing is composed again
		val sky = skyClock()
		Canvas(Modifier.fillMaxSize().graphicsLayer { scaleX = 1.06f - 0.06f * settle; scaleY = scaleX }) { night(sky.value) }
		Box(Modifier.at(SIDE, 0, PW, H).background(Aether.Ground.copy(alpha = dim)))
		// the sky is brightest along the top, where the profile row and the page headers are: darkened there so the words read
		Box(Modifier.at(SIDE, 0, PW, 230).background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Aether.Ground.copy(alpha = 0.6f), Aether.Ground.copy(alpha = 0.35f), Aether.Ground.copy(alpha = 0f)))))
		WindowDraggableArea(Modifier.at(0, 0, W, TOP)) { Box(Modifier.fillMaxSize()) }
		// the window gathers while the splash fades, not after it: in between only the sky and the rail's line showed,
		// which read as a stall
		Box(Modifier.fillMaxSize().rise(part(SPLASH_MS - 160, 360), x = -20f)) { Sidebar(state) }
		Box(Modifier.at(SIDE, 0, 1, H).background(Color.White.copy(alpha = 16 / 255f)).alpha(part(SPLASH_MS - 160, 360)))
		Box(Modifier.fillMaxSize().rise(part(SPLASH_MS - 100, 320), y = -8f)) {
			Box(Modifier.at(W - 78, 14)) { WindowButton(close = false, onClick = minimise) }
			Box(Modifier.at(W - 44, 14)) { WindowButton(close = true, onClick = close) }
		}

		val drift = with(LocalDensity.current) { 14.dp.roundToPx() }
		AnimatedContent(
			targetState = nav,
			modifier = Modifier.at(SIDE, TOP, PW, PH).rise(part(SPLASH_MS - 60, 380), y = 16f),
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

		val status = if (state.busy && state.status.isEmpty()) tr("Работаю…", "Working…") else state.status
		Label(status, Aether.body(12.5.sp, state.statusColor), Modifier.at(SIDE + 28, H - 36, PW - 56 - if (state.busy) 100 else 0).rise(part(SPLASH_MS - 60, 380), y = 16f))
		if (state.busy) AetherButton(tr("Отменить", "Cancel"), Kind.Glass, Modifier.at(W - 28 - 92, H - 42, 92, 26)) { state.cancel() }
		if (dropLit > 0) Box(Modifier.at(SIDE + 14, TOP - 6, PW - 28, PH - 38).alpha(dropLit).background(Color(0xD91C1F29), RoundedCornerShape(12.dp)).drawBehind { selectedPlate() }, contentAlignment = androidx.compose.ui.Alignment.Center) {
			Text(tr("Добавить в «${state.profileName(state.profile)}»", "Add to ${state.profileName(state.profile)}"), Aether.bold(18.sp))
		}
		val splash = 1 - part(SPLASH_MS - 200, 320)
		if (splash > 0) Splash(opening.value, splash)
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
	val sky = skyClock()
	DisposableEffect(Unit) { onDispose { splashOver() } }
	Box(Modifier.fillMaxSize().alpha(alpha).background(Aether.Bg)) {
		Canvas(Modifier.fillMaxSize()) {
			val settle = at(0, 1400)
			night(
				sky.value,
				// nearer mountains travel further, so the scene gains depth as it settles
				lift = { i -> if (i == 0) 0f else (8f + 14f * i) * (1 - settle) },
				shown = { i -> if (i == 0) 1f else at(i * 120, 700) },
				starsShown = at(0, 600),
			)
			drawRect(Aether.Ground.copy(alpha = 0.5f))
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
					androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Aether.Accent, Color(0xFFB9B1DA)), endX = size.width),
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
		nav.replay != null -> TrimPage(state, nav.replay)
		nav.picture != null -> EditPage(state, nav.picture)
		nav.space -> SpacePage(state)
		nav.frames -> FrameCostPage(state)
		nav.tab == Tab.Mods && nav.versionsOf != null -> VersionsPage(state, nav.versionsOf)
		else -> when (nav.tab) {
			Tab.Play -> PlayPage(state)
			Tab.Mods -> ModsPage(state)
			Tab.Catalog -> CatalogPage(state)
			Tab.Packs -> PacksPage(state)
			Tab.Console -> ConsolePage(state)
			Tab.Report -> ReportPage(state)
			Tab.Load -> LoadPage(state)
			Tab.Settings -> SettingsPage(state)
			Tab.Shaders -> ShadersPage(state)
			Tab.Worlds -> WorldsPage(state)
			Tab.Shots -> ShotsPage(state)
		}
	}
}

/** The sections down the side panel in groups, a thin line between groups; null is a line. */
private val SECTIONS = listOf(
	Tab.Play, null, Tab.Mods, Tab.Catalog, Tab.Packs, Tab.Shaders, null, Tab.Worlds, Tab.Shots, null, Tab.Console, Tab.Report, Tab.Load, Tab.Settings,
)
private const val SECTIONS_Y = 190
private const val ROW = 32
private const val GAP = 11

/** Where each section's row is, from the top of the window. */
private val sectionY: Map<Tab, Int> = buildMap {
	var y = SECTIONS_Y
	SECTIONS.forEach { tab ->
		if (tab == null) y += GAP else {
			put(tab, y)
			y += ROW
		}
	}
}

/** The sections as a list down the side panel; the light behind the chosen one slides to the next instead of jumping. */
@Composable
private fun Sections(state: LauncherState) {
	val current = state.nav.tab
	val target = sectionY.getValue(current).toFloat()
	val y = remember { Animatable(target) }
	LaunchedEffect(target) { y.animateTo(target, tween(280, easing = EaseSmooth)) }
	Canvas(Modifier.offset(14.dp, y.value.dp).size((SIDE - 28).dp, 30.dp)) { selectedPlate() }
	var line = SECTIONS_Y
	SECTIONS.forEach { tab ->
		if (tab == null) {
			Box(Modifier.at(24, line + 5, SIDE - 48, 1).background(Color.White.copy(alpha = 14 / 255f)))
			line += GAP
			return@forEach
		}
		SectionRow(tab.title, Modifier.at(14, line, SIDE - 28, 30), tab == Tab.Play || state.installed, tab == current) { state.go(Nav(tab)) }
		line += ROW
	}
}

/** One section's row: the hover only, the chosen plate is drawn by the list, which slides it. */
@Composable
private fun SectionRow(text: String, modifier: Modifier, enabled: Boolean, selected: Boolean, onClick: () -> Unit) {
	val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
	val hovered by source.collectIsHoveredAsState()
	val hover by animateFloatAsState(if (hovered && enabled) 1f else 0f, tween(200, easing = EaseOut))
	val chosen by animateFloatAsState(if (selected) 1f else 0f, tween(150, easing = EaseOut))
	Box(
		modifier.alpha(if (enabled) 1f else 0.45f)
			.drawBehind { if (hover * (1 - chosen) > 0f) glassPlate(0f, fade = hover * (1 - chosen)) }
			.hoverable(source)
			.clickable(source, indication = null, enabled = enabled, onClick = onClick)
			.pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default),
		contentAlignment = androidx.compose.ui.Alignment.CenterStart,
	) {
		Text(text, Aether.bold(13.sp, lerp(lerp(Aether.Muted, Aether.Text, hover), Aether.Text, chosen)), Modifier.padding(start = 14.dp))
	}
}

@Composable
private fun Sidebar(state: LauncherState) {
	Box(Modifier.at(0, 0, SIDE, H).background(Aether.Bg.copy(alpha = 218 / 255f)))
	Canvas(Modifier.at(24, 22, 22, 22)) { drawPath(markPath(size.width), Aether.Accent) }
	Text("AETHER", Aether.title(19.sp), Modifier.at(56, 20))
	Text("L A U N C H E R", Aether.bold(9.5.sp, Aether.Dim), Modifier.at(57, 44))
	Text(tr("В Е Р С И И", "V E R S I O N S"), Aether.bold(9.5.sp, Aether.Dim), Modifier.at(24, 90))

	val installed = state.installed
	Box(
		// the one version there is, shown as chosen
		Modifier.at(14, 112, SIDE - 28, 56).drawBehind { selectedPlate() },
	) {
		Text(state.ver.mc, Aether.bold(15.sp), Modifier.at(14, 10))
		Row(Modifier.at(14, 33), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
			Dot(if (installed) Aether.Ok else Aether.Dim)
			Spacer(Modifier.width(6.dp))
			Text(if (installed) tr("установлена", "installed") else tr("не установлена", "not installed"), Aether.body(11.5.sp, Aether.Muted))
		}
	}

	Sections(state)

	val update = state.update
	if (update != null) {
		AetherButton(tr("Обновить до ${update.version}", "Update to ${update.version}"), Kind.Chip, Modifier.at(14, H - 48, SIDE - 28, 32), enabled = !state.busy, selected = true) { state.installUpdate() }
		return
	}
	val games = remember(state.revision) { state.playingCount }
	Row(Modifier.at(24, H - 38), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
		Dot(if (games > 0) Aether.Ok else Aether.Dim)
		Spacer(Modifier.width(7.dp))
		Text(
			when (games) {
				0 -> tr("Свой запуск  ·  Java ${Runtime.version().feature()}", "Own runtime  ·  Java ${Runtime.version().feature()}")
				1 -> tr("Игра запущена", "Game running")
				else -> tr("Запущено игр: $games", "Games running: $games")
			},
			Aether.body(11.5.sp, Aether.Muted),
		)
	}
}

@Composable
fun Dot(color: Color, size: Dp = 7.dp) = Box(Modifier.size(size).background(color, CircleShape))

