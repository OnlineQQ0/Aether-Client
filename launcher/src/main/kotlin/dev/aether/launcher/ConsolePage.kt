package dev.aether.launcher

import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

@Composable
fun ConsolePage(state: LauncherState) {
	val console = state.console
	val problem = console.problem
	val hunt = state.hunt
	Box(Modifier.fillMaxSize()) {
		AetherButton(tr("Копировать всё", "Copy all"), Kind.Glass, Modifier.at(28, 4, 150, 36)) {
			Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(console.text()), null)
			state.say(tr("Лог скопирован", "Log copied"), Aether.Muted)
		}
		AetherButton(tr("Очистить", "Clear"), Kind.Glass, Modifier.at(186, 4, 110, 36)) { console.clear() }
		AetherButton(tr("Папка логов", "Logs folder"), Kind.Glass, Modifier.at(304, 4, 130, 36)) { state.open(state.installer.game().resolve("logs")) }
		if (hunt != null) HuntCard(state, hunt) else if (problem != null) ProblemCard(state, problem)

		val top = if (hunt != null || problem != null) 180 else 48
		val list = rememberLazyListState()
		val atBottom by remember { derivedStateOf { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= list.layoutInfo.totalItemsCount - 3 } ?: true } }
		LaunchedEffect(console.lines.size) { if (atBottom && console.lines.isNotEmpty()) list.scrollToItem(console.lines.size - 1) }
		// the log sits on a plate of its own
		Box(Modifier.at(28, top, PW - 48, PH - top - 44).drawBehind { glassPlate(0f) }.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp)) {
			SelectionContainer {
				LazyColumn(Modifier.fillMaxSize().padding(end = 14.dp), list) {
					items(console.lines.size) { i ->
						val line = console.lines[i]
						BasicText(line.text, style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = line.color, lineHeight = 16.sp))
					}
				}
			}
			CompositionLocalProvider(LocalScrollbarStyle provides SlimScrollbar) {
				VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
			}
		}
	}
}

@Composable
private fun ProblemCard(state: LauncherState, problem: Problem) {
	val shape = RoundedCornerShape(8.dp)
	Box(Modifier.at(28, 48, PW - 56, 122).clip(shape).background(Color(0xFF3A1620)).border(1.dp, Aether.Bad.copy(alpha = 150 / 255f), shape)) {
		Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp)) {
			Label(if (problem.profile == state.profile) problem.title else state.profileName(problem.profile) + "  ·  " + problem.title, Aether.bold(14.5.sp))
			BasicText(problem.detail, style = Aether.body(12.5.sp, Color(0xFFE3C6CC)), maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
		}
		Row(Modifier.at(16, 76)) {
			problem.suspect?.let { mod ->
				AetherButton(tr("Выключить «${mod.name}»", "Turn off ${mod.name}"), Kind.Primary, Modifier.size(280.dp, 34.dp).padding(end = 10.dp), !state.busy) {
					try {
						Installer.toggle(mod)
						state.say(tr("Мод «${mod.name}» выключен. Попробуй запустить игру снова", "${mod.name} is off. Try starting the game again"), Aether.Ok)
					} catch (e: Exception) {
						state.fail(tr("Не удалось выключить мод", "Couldn't turn the mod off"), e)
					}
					state.console.problem = null
				}
			}
			if (problem.unsure) {
				AetherButton(tr("Найти сломанный мод", "Find the broken mod"), if (problem.suspect == null) Kind.Primary else Kind.Glass, Modifier.size(214.dp, 34.dp).padding(end = 10.dp), !state.busy) { state.findBroken(problem) }
			}
			problem.file?.let { file ->
				AetherButton(tr("Открыть отчёт", "Open report"), Kind.Glass, Modifier.size(160.dp, 34.dp).padding(end = 10.dp)) { state.open(file) }
			}
			AetherButton(tr("Скрыть", "Hide"), Kind.Glass, Modifier.size(100.dp, 34.dp)) { state.console.problem = null }
		}
	}
}
