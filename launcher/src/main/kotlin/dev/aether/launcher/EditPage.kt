package dev.aether.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.awt.Cursor
import java.awt.Point
import java.awt.Rectangle
import java.awt.image.BufferedImage
import java.io.IOException
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.math.roundToInt

private const val VIEW_W = PW - 56
private const val VIEW_H = 426
private const val VIEW_Y = 48
/** In the picture's own pixels: less than this was a click and not a drag. */
private const val SMALLEST = 8

private enum class Tool(private val ru: String, private val en: String) {
	Crop("Обрезать", "Crop"), Blur("Замазать", "Blur"), Arrow("Стрелка", "Arrow");

	val title get() = tr(ru, en)
}

/** A screenshot with parts of it cut off, blurred or pointed at, saved as a picture of its own. */
@Composable
fun EditPage(state: LauncherState, file: Path) {
	var failed by remember(file) { mutableStateOf(false) }
	val picture by produceState<BufferedImage?>(null, file) {
		try {
			value = runInterruptible(Dispatchers.IO) { ImageIO.read(file.toFile()) ?: throw IOException("Not a picture: $file") }
		} catch (e: IOException) {
			failed = true
			state.fail(tr("Скриншот не открылся", "The screenshot didn't open"), e)
		}
	}
	Box(Modifier.fillMaxSize()) {
		AetherButton(tr("Назад", "Back"), Kind.Glass, Modifier.at(28, 4, 90, 36)) { state.back() }
		val read = picture
		if (read != null) Editor(state, file, read)
		else if (!failed) Text(tr("Открываю…", "Opening…"), Aether.body(12.5.sp, Aether.Muted), Modifier.at(30, 60))
	}
}

@Composable
private fun Editor(state: LauncherState, file: Path, picture: BufferedImage) {
	val touches = remember { mutableStateListOf<Touch>() }
	var tool by remember { mutableStateOf(Tool.Crop) }
	var dragged by remember { mutableStateOf<Pair<Point, Point>?>(null) }
	val painted by produceState<ImageBitmap?>(null, touches.toList()) {
		value = runInterruptible(Dispatchers.Default) { Retouch.paint(picture, touches.toList()).toPicture() }
	}

	Row(Modifier.at(PW - 28 - 326, 6), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
		Tool.entries.forEach { AetherButton(it.title, Kind.Chip, Modifier.size(106.dp, 32.dp), selected = tool == it) { tool = it } }
	}

	val scale = minOf(VIEW_W / picture.width.toFloat(), VIEW_H / picture.height.toFloat())
	val wide = (picture.width * scale).roundToInt()
	val high = (picture.height * scale).roundToInt()
	Box(
		Modifier.at(28 + (VIEW_W - wide) / 2, VIEW_Y + (VIEW_H - high) / 2, wide, high).clip(RoundedCornerShape(10.dp))
			.pointerHoverIcon(PointerIcon(Cursor(Cursor.CROSSHAIR_CURSOR)))
			.pointerInput(picture) {
				fun pixel(at: Offset) = Point(
					(at.x / size.width * picture.width).roundToInt().coerceIn(0, picture.width),
					(at.y / size.height * picture.height).roundToInt().coerceIn(0, picture.height),
				)
				awaitEachGesture {
					val down = awaitFirstDown()
					val from = pixel(down.position)
					val finished = drag(down.id) {
						dragged = from to pixel(it.position)
						it.consume()
					}
					val to = dragged?.second
					dragged = null
					if (finished && to != null) touch(tool, from, to)?.let(touches::add)
				}
			},
	) {
		painted?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.High) }
		Canvas(Modifier.fillMaxSize()) {
			val now = dragged
			val crop = if (now != null && tool == Tool.Crop) between(now.first, now.second) else Retouch.crop(picture, touches)
			val unit = size.width / picture.width
			if (crop != null) keep(crop, unit)
			if (now == null || tool == Tool.Crop) return@Canvas
			val (from, to) = now
			if (tool == Tool.Arrow) drawLine(Aether.Accent, Offset(from.x * unit, from.y * unit), Offset(to.x * unit, to.y * unit), 3.dp.toPx(), StrokeCap.Round)
			else between(from, to).let { drawRect(Aether.Accent, Offset(it.x * unit, it.y * unit), Size(it.width * unit, it.height * unit), style = Stroke(1.5.dp.toPx())) }
		}
	}

	val size = Retouch.crop(picture, touches) ?: Rectangle(picture.width, picture.height)
	Row(Modifier.at(28, VIEW_Y + VIEW_H + 10, PW - 56).height(40.dp), verticalAlignment = Alignment.CenterVertically) {
		if (touches.isNotEmpty()) AetherButton(tr("Отменить", "Undo"), Kind.Glass, Modifier.padding(end = 12.dp).size(110.dp, 36.dp)) { touches.removeLast() }
		Text("${size.width} × ${size.height}", Aether.body(12.5.sp, Aether.Muted), Modifier.weight(1f))
		AetherButton(tr("Копировать", "Copy"), Kind.Glass, Modifier.padding(end = 10.dp).size(120.dp, 36.dp)) {
			val done = touches.toList()
			state.load { state.putOnClipboard(Retouch.finish(picture, done)) }
		}
		AetherButton(tr("Сохранить копию", "Save a copy"), Kind.Primary, Modifier.size(180.dp, 40.dp), touches.isNotEmpty() && !state.busy) { state.savePicture(file, picture, touches.toList()) }
	}
}

/** The part that stays, framed like the kept part of a replay; the rest is darkened. */
private fun DrawScope.keep(area: Rectangle, unit: Float) {
	val left = area.x * unit
	val top = area.y * unit
	val right = left + area.width * unit
	val bottom = top + area.height * unit
	val away = Color(8, 9, 14, 190)
	drawRect(away, size = Size(size.width, top))
	drawRect(away, Offset(0f, bottom), Size(size.width, size.height - bottom))
	drawRect(away, Offset(0f, top), Size(left, bottom - top))
	drawRect(away, Offset(right, top), Size(size.width - right, bottom - top))
	val line = 2.dp.toPx()
	drawRect(Aether.Accent, Offset(left + line / 2, top + line / 2), Size(right - left - line, bottom - top - line), style = Stroke(line))
}

private fun between(a: Point, b: Point) = Rectangle(a).apply { add(b) }

private fun touch(tool: Tool, from: Point, to: Point): Touch? {
	if (tool == Tool.Arrow) return if (from.distance(to) < SMALLEST) null else Touch.Arrow(from, to)
	val area = between(from, to)
	if (area.width < SMALLEST || area.height < SMALLEST) return null
	return if (tool == Tool.Crop) Touch.Crop(area) else Touch.Blur(area)
}
