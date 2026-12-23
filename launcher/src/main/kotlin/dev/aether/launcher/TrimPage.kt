package dev.aether.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import org.jetbrains.skia.Image as SkiaImage
import java.awt.Desktop
import java.io.IOException
import java.nio.file.Path
import kotlin.math.abs
import kotlin.math.roundToInt

private const val PREVIEW_W = 640
private const val PREVIEW_H = 360
private const val STRIP_Y = 422
private const val STRIP_H = 52
private const val PICTURES = 10
private const val SHORTEST = 1.0

/** Cutting a replay: the frame under the handle being moved, the whole clip as a strip, and the part to keep on it. */
@Composable
fun TrimPage(state: LauncherState, file: Path) {
	var failed by remember(file) { mutableStateOf(false) }
	val clip by produceState<Replays.Clip?>(null, file) {
		try {
			value = runInterruptible(Dispatchers.IO) { Replays.read(file) }
		} catch (e: IOException) {
			failed = true
			state.fail(tr("Повтор не открылся", "The replay didn't open"), e)
		}
	}
	Box(Modifier.fillMaxSize()) {
		AetherButton(tr("Назад", "Back"), Kind.Glass, Modifier.at(28, 4, 90, 36)) { state.back() }
		Label(replayName(file), Aether.bold(13.sp, Aether.Muted), Modifier.at(134, 14, PW - 134 - 28))
		val read = clip
		if (read != null) Trimmer(state, file, read)
		else if (!failed) Text(tr("Читаю повтор…", "Reading the replay…"), Aether.body(12.5.sp, Aether.Muted), Modifier.at(30, 60))
	}
}

@Composable
private fun Trimmer(state: LauncherState, file: Path, clip: Replays.Clip) {
	var from by remember { mutableDoubleStateOf(clip.keys.first()) }
	var to by remember { mutableDoubleStateOf(clip.seconds) }
	var shown by remember { mutableDoubleStateOf(clip.keys.first()) }
	var preview by remember { mutableStateOf<ImageBitmap?>(null) }
	LaunchedEffect(shown) {
		// a dragged handle passes dozens of moments a second; only where it slows down is worth a picture
		delay(60)
		// the clip's very end has no frame of its own
		val picture = runCatching { runInterruptible(Dispatchers.IO) { Replays.frame(file, minOf(shown, clip.seconds - 0.1).coerceAtLeast(0.0)) } }.getOrNull()
		if (picture != null) preview = SkiaImage.makeFromEncoded(picture).toComposeImageBitmap()
	}

	Box(Modifier.at((PW - PREVIEW_W) / 2, 48, PREVIEW_W, PREVIEW_H).clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.55f))) {
		preview?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
	}

	fun move(start: Boolean, at: Double) {
		if (start) {
			from = clip.keys.filter { it <= to - SHORTEST }.minByOrNull { abs(it - at) } ?: clip.keys.first()
			shown = from
		} else {
			to = at.coerceIn(minOf(from + SHORTEST, clip.seconds), clip.seconds)
			shown = to
		}
	}
	Box(
		Modifier.at(28, STRIP_Y, PW - 56, STRIP_H).pointerHoverIcon(PointerIcon.Hand).pointerInput(clip) {
			fun moment(x: Float) = (x / size.width).coerceIn(0f, 1f) * clip.seconds
			awaitEachGesture {
				val down = awaitFirstDown()
				val at = moment(down.position.x)
				val start = abs(at - from) < abs(at - to)
				move(start, at)
				drag(down.id) {
					move(start, moment(it.position.x))
					it.consume()
				}
			}
		},
	) {
		Row(Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(Color.Black)) {
			val nearest = remember(clip) {
				List(PICTURES) { i ->
					val moment = clip.seconds * (i + 0.5) / PICTURES
					clip.pictures.indices.minBy { abs(clip.keys.getOrElse(it) { clip.seconds } - moment) }
				}
			}
			// a short clip repeats its pictures, and a picture tells only the first one asking that it has loaded
			val pictures = nearest.distinct().associateWith { remoteBitmap(clip.pictures[it].toUri().toString(), 82, STRIP_H) }
			nearest.forEach { i ->
				Box(Modifier.weight(1f).fillMaxHeight()) {
					pictures[i]?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
				}
			}
		}
		Canvas(Modifier.fillMaxSize()) {
			val left = (from / clip.seconds).toFloat() * size.width
			val right = (to / clip.seconds).toFloat() * size.width
			val away = Color(8, 9, 14, 190)
			val radius = CornerRadius(10.dp.toPx())
			drawRoundRect(away, size = Size(left, size.height), cornerRadius = radius)
			drawRoundRect(away, Offset(right, 0f), Size(size.width - right, size.height), radius)
			val line = 2.dp.toPx()
			drawRoundRect(Aether.Accent, Offset(left + line / 2, line / 2), Size(right - left - line, size.height - line), radius, style = Stroke(line))
			val grip = Size(4.dp.toPx(), 22.dp.toPx())
			for (x in listOf(left + 5.dp.toPx(), right - 5.dp.toPx() - grip.width)) {
				drawRoundRect(Color.White, Offset(x, (size.height - grip.height) / 2), grip, CornerRadius(grip.width / 2))
			}
		}
	}

	val whole = from <= clip.keys.first() && to >= clip.seconds
	Row(Modifier.at(28, STRIP_Y + STRIP_H + 10, PW - 56).fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
		Text("${clock(from)} – ${clock(to)}", Aether.bold(13.sp))
		Text(tr("${(to - from).roundToInt()} с", "${(to - from).roundToInt()} s"), Aether.body(12.5.sp, Aether.Muted), Modifier.padding(start = 12.dp).weight(1f))
		AetherButton(tr("Смотреть", "Watch"), Kind.Glass, Modifier.padding(end = 10.dp).at(0, 0, 110, 36)) { state.watch(file) }
		AetherButton(tr("Сохранить отрезок", "Save the part"), Kind.Primary, Modifier.at(0, 0, 190, 40), !whole && !state.busy) { state.cutReplay(file, from, to) }
	}
}

/** 1:05 for a minute and five seconds. */
fun clock(seconds: Double): String = seconds.roundToInt().let { "%d:%02d".format(it / 60, it % 60) }

fun LauncherState.watch(file: Path) {
	runCatching { Desktop.getDesktop().open(file.toFile()) }.onFailure { say(tr("Не удалось открыть ${file.fileName}", "Couldn't open ${file.fileName}"), Aether.Bad) }
}
