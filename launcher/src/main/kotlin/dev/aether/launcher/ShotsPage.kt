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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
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
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.imageio.ImageIO

private const val SHOT_W = 190
private const val SHOT_H = 107

/** Screenshots of every profile as pictures: a click opens one, the caption turns into copy and delete on hover. */
@Composable
fun ShotsPage(state: LauncherState) {
	val shots = remember(state.revision) { Installer.screenshots() }
	Box(Modifier.fillMaxSize()) {
		AetherButton(tr("Папка", "Folder"), Kind.Glass, Modifier.at(28, 4, 90, 36)) { state.open(state.installer.game().resolve("screenshots")) }
		AetherButton(tr("Обновить", "Refresh"), Kind.Glass, Modifier.at(126, 4, 110, 36)) { state.refresh() }
		PageTitle(if (shots.isEmpty()) tr("Пока пусто", "Nothing yet") else tr("Скриншоты  ·  ${shots.size}", "Screenshots  ·  ${shots.size}"))
		val grid = rememberLazyGridState()
		Box(Modifier.at(28, LIST_Y, PW - 48, PH - LIST_Y - 44)) {
			LazyVerticalGrid(
				GridCells.Fixed(4), Modifier.fillMaxSize().padding(end = 14.dp), grid,
				horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
			) {
				items(shots.size, key = { shots[it].toString() }) { Shot(state, shots[it]) }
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
				Label(captionOf(file), Aether.body(11.5.sp, Aether.Muted), Modifier.weight(1f))
				Caption(tr("Копия", "Copy")) { copy(state, file) }
				Caption(tr("Удалить", "Delete")) { trash(state, file) }
			} else {
				Label(captionOf(file), Aether.body(11.5.sp, Aether.Muted), Modifier.weight(1f))
			}
		}
	}
}

@Composable
private fun Caption(text: String, onClick: () -> Unit) {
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

private fun copy(state: LauncherState, file: Path) = state.load {
	val image = ImageIO.read(file.toFile())
	Toolkit.getDefaultToolkit().systemClipboard.setContents(object : Transferable {
		override fun getTransferDataFlavors() = arrayOf(DataFlavor.imageFlavor)
		override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == DataFlavor.imageFlavor
		override fun getTransferData(flavor: DataFlavor) = image
	}, null)
	state.say(tr("Скриншот скопирован: вставляй в Discord или куда угодно", "Screenshot copied: paste it into Discord or anywhere"), Aether.Ok)
}

private fun trash(state: LauncherState, file: Path) {
	val ok = Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.MOVE_TO_TRASH) && Desktop.getDesktop().moveToTrash(file.toFile())
	state.say(if (ok) tr("${file.fileName} в корзине", "${file.fileName} moved to the Recycle Bin") else tr("Не удалось убрать ${file.fileName}", "Couldn't remove ${file.fileName}"), if (ok) Aether.Ok else Aether.Bad)
	state.refresh()
}
