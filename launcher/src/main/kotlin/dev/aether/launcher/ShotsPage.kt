package dev.aether.launcher

import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.imageio.ImageIO

private const val SHOT_W = 190
private const val SHOT_H = 107

/** Screenshots of every profile and saved replays as pictures: a click opens one, the caption turns into actions on hover. */
@Composable
fun ShotsPage(state: LauncherState) {
	val shots = remember(state.revision) { Installer.screenshots() }
	val replays = remember(state.revision) { Replays.list() }
	val files = if (state.replaysShown) replays else shots
	Box(Modifier.fillMaxSize()) {
		AetherButton(tr("Папка", "Folder"), Kind.Glass, Modifier.at(28, 4, 90, 36)) {
			val folder = if (state.replaysShown) Replays.folder else state.installer.game().resolve("screenshots")
			runCatching { Files.createDirectories(folder) }
			state.open(folder)
		}
		AetherButton(tr("Обновить", "Refresh"), Kind.Glass, Modifier.at(126, 4, 110, 36)) { state.refresh() }
		Row(Modifier.at(PW - 28 - 292, 6), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
			AetherButton(tr("Скриншоты", "Screenshots"), Kind.Chip, Modifier.size(144.dp, 32.dp), selected = !state.replaysShown) { state.replaysShown = false }
			AetherButton(tr("Повторы", "Replays"), Kind.Chip, Modifier.size(144.dp, 32.dp), selected = state.replaysShown) { state.replaysShown = true }
		}
		PageTitle(
			if (files.isEmpty()) tr("Пока пусто", "Nothing yet")
			else if (state.replaysShown) tr("Повторы  ·  ${files.size}", "Replays  ·  ${files.size}")
			else tr("Скриншоты  ·  ${files.size}", "Screenshots  ·  ${files.size}"),
		)
		val grid = remember(state.replaysShown) { LazyGridState() }
		Box(Modifier.at(28, LIST_Y, PW - 48, PH - LIST_Y - 44)) {
			LazyVerticalGrid(
				GridCells.Fixed(4), Modifier.fillMaxSize().padding(end = 14.dp), grid,
				horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
			) {
				items(files.size, key = { files[it].toString() }) { if (state.replaysShown) Replay(state, files[it]) else Shot(state, files[it]) }
			}
			CompositionLocalProvider(LocalScrollbarStyle provides SlimScrollbar) {
				VerticalScrollbar(rememberScrollbarAdapter(grid), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
			}
		}
	}
}

@Composable
private fun Shot(state: LauncherState, file: Path) {
	val source = remember { MutableInteractionSource() }
	val over by source.collectIsHoveredAsState()
	val shape = RoundedCornerShape(7.dp)
	val picture = remoteBitmap(file.toUri().toString(), SHOT_W, SHOT_H)
	val lit by animateFloatAsState(if (over) 0.7f else 0f, tween(150, easing = EaseOut))
	Column(Modifier.fillMaxWidth().drawBehind { glassPlate(lit) }.clip(shape).hoverable(source)) {
		Box(
			Modifier.fillMaxWidth().height(SHOT_H.dp).clip(shape).pointerHoverIcon(PointerIcon.Hand)
				.clickable(source, indication = null) {
					runCatching { Desktop.getDesktop().open(file.toFile()) }.onFailure { state.say(tr("Не удалось открыть ${file.fileName}", "Couldn't open ${file.fileName}"), Aether.Bad) }
				},
		) {
			if (picture != null) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
		}
		Row(Modifier.fillMaxWidth().height(34.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
			if (over) {
				Spacer(Modifier.weight(1f))
				Caption(tr("Копия", "Copy")) { copy(state, file) }
				Caption(tr("Правка", "Edit")) { state.go(Nav(Tab.Shots, picture = file)) }
				Caption(tr("Удалить", "Delete")) { trash(state, file) }
			} else {
				Label(captionOf(file), Aether.body(11.5.sp, Aether.Muted), Modifier.weight(1f))
			}
		}
	}
}

@Composable
private fun Replay(state: LauncherState, file: Path) {
	val source = remember { MutableInteractionSource() }
	val over by source.collectIsHoveredAsState()
	val shape = RoundedCornerShape(7.dp)
	val cover by produceState<Pair<Path, Double>?>(null, file, state.revision) {
		value = runCatching { runInterruptible(Dispatchers.IO) { Replays.cover(file) } }.getOrNull()
	}
	val picture = remoteBitmap(cover?.first?.toUri()?.toString(), SHOT_W, SHOT_H)
	val lit by animateFloatAsState(if (over) 0.7f else 0f, tween(150, easing = EaseOut))
	Column(Modifier.fillMaxWidth().drawBehind { glassPlate(lit) }.clip(shape).hoverable(source)) {
		Box(
			Modifier.fillMaxWidth().height(SHOT_H.dp).clip(shape).pointerHoverIcon(PointerIcon.Hand).clickable(source, indication = null) { state.watch(file) },
		) {
			if (picture != null) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
			cover?.let { (_, seconds) ->
				Text(
					clock(seconds), Aether.bold(11.sp),
					Modifier.align(Alignment.BottomEnd).padding(6.dp).background(Color(8, 9, 14, 200), RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
				)
			}
		}
		Row(Modifier.fillMaxWidth().height(34.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
			if (over) {
				Spacer(Modifier.weight(1f))
				Caption(tr("Копия", "Copy")) { copyFile(state, file) }
				if (cover != null) Caption(tr("Обрезать", "Trim")) { state.go(Nav(Tab.Shots, replay = file)) }
				Caption(tr("Удалить", "Delete")) { trash(state, file) }
			} else {
				Label(replayName(file), Aether.body(11.5.sp, Aether.Muted), Modifier.weight(1f))
			}
		}
	}
}

/** When it was recorded, from the name the client gives it; any other video goes by its own name. */
fun replayName(file: Path): String {
	val name = file.fileName.toString().removeSuffix(".mp4")
	val (kind, month, day, hour, minute, rest) = Regex("(Replay|Death) \\d{4}-(\\d\\d)-(\\d\\d) (\\d\\d)(\\d\\d)\\d\\d(.*)").matchEntire(name)?.destructured ?: return name
	return "${day.toInt()}.$month, $hour:$minute" + (if (kind == "Death") tr("  ·  смерть", "  ·  death") else "") + if (rest.isBlank()) "" else "  ·  ${rest.trim()}"
}

@Composable
internal fun Caption(text: String, onClick: () -> Unit) {
	Text(
		text, Aether.body(11.5.sp),
		Modifier.padding(start = 6.dp).pointerHoverIcon(PointerIcon.Hand).clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick),
	)
}

private fun captionOf(file: Path): String {
	val time = LocalDateTime.ofInstant(Instant.ofEpochMilli(file.toFile().lastModified()), ZoneId.systemDefault())
	val profile = file.parent.parent.fileName.toString()
	return DateTimeFormatter.ofPattern("d.MM, HH:mm").format(time) + "  ·  " + if (profile == "1.21.11") tr("Основной", "Main") else profile
}

private fun copy(state: LauncherState, file: Path) = state.load { state.putOnClipboard(ImageIO.read(file.toFile())) }

/** The picture itself, for any program that takes one. */
fun LauncherState.putOnClipboard(image: java.awt.Image) {
	Toolkit.getDefaultToolkit().systemClipboard.setContents(object : Transferable {
		override fun getTransferDataFlavors() = arrayOf(DataFlavor.imageFlavor)
		override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == DataFlavor.imageFlavor
		override fun getTransferData(flavor: DataFlavor) = image
	}, null)
	say(tr("Скриншот скопирован: вставляй в Discord или куда угодно", "Screenshot copied: paste it into Discord or anywhere"), Aether.Ok)
}

/** The file itself on the clipboard, the way Explorer copies one: Discord and folders take it as is. */
private fun copyFile(state: LauncherState, file: Path) = state.load {
	Toolkit.getDefaultToolkit().systemClipboard.setContents(object : Transferable {
		override fun getTransferDataFlavors() = arrayOf(DataFlavor.javaFileListFlavor)
		override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == DataFlavor.javaFileListFlavor
		override fun getTransferData(flavor: DataFlavor) = listOf(file.toFile())
	}, null)
	state.say(tr("Повтор скопирован", "Replay copied"), Aether.Ok)
}

private fun trash(state: LauncherState, file: Path) {
	val ok = Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.MOVE_TO_TRASH) && Desktop.getDesktop().moveToTrash(file.toFile())
	state.say(if (ok) tr("${file.fileName} в корзине", "${file.fileName} moved to the Recycle Bin") else tr("Не удалось убрать ${file.fileName}", "Couldn't remove ${file.fileName}"), if (ok) Aether.Ok else Aether.Bad)
	state.refresh()
}
