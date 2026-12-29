package dev.aether.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** What the Report page shows: a period of the games' journals, or the bot that tells the same in Telegram. */
enum class ReportView(private val ru: String, private val en: String, val hours: Int) {
	Day("Сутки", "Day", 24), Week("Неделя", "Week", 7 * 24), Telegram("Telegram", "Telegram", 0);

	val title get() = tr(ru, en)
}

/** With several profiles each shows this many events, so that all of them fit under each other. */
private const val AT_FIRST = 8

@Composable
fun ReportPage(state: LauncherState) {
	val view = state.reportView
	Box(Modifier.fillMaxSize()) {
		Row(Modifier.at(PW - 28 - 312, 6), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
			ReportView.entries.forEach { choice ->
				AetherButton(choice.title, Kind.Chip, Modifier.size(100.dp, 32.dp), selected = view == choice) { state.reportView = choice }
			}
		}
		if (view == ReportView.Telegram) TelegramSetup(state) else Events(state, view)
	}
}

@Composable
private fun Events(state: LauncherState, view: ReportView) {
	val diaries = remember { Diaries() }
	val reading by produceState<Diaries.Reading?>(null, view, state.revision) {
		while (true) {
			if (state.onScreen) value = withContext(Dispatchers.IO) { diaries.read(value, state.profiles(), state.runningGames().keys, view.hours, state::gameOf) }
			delay(3000)
		}
	}
	var whole by remember(view) { mutableStateOf(emptySet<String>()) }
	val found = reading?.reports ?: return
	PageTitle(if (found.isEmpty()) tr("Пока пусто", "Nothing yet") else tr("Отчёт", "Report"))
	RowList {
		found.forEachIndexed { i, report ->
			item(report.profile, "profile") {
				Box(Modifier.padding(top = if (i == 0) 0.dp else 8.dp)) { ListRow(state.profileName(report.profile), report.summary) { if (report.playing) Dot(Aether.Ok) } }
			}
			timeline(state, report, view, if (found.size == 1 || report.profile in whole) Int.MAX_VALUE else AT_FIRST) { whole = whole + report.profile }
		}
	}
}

private fun LazyListScope.timeline(state: LauncherState, report: Report, view: ReportView, most: Int, more: () -> Unit) {
	val shown = report.shown
	// one hidden event would take the same place as the word about it
	val fits = if (shown.size - 1 <= most) shown.size else most
	// counted from the oldest: what is being read stays in place when something new comes on top
	items(fits, key = { report.profile + "/" + (shown.size - it) }, contentType = { "event" }) { EventRow(state, shown[it], view) }
	if (fits < shown.size) item(report.profile + "/more", "more") {
		Row(Modifier.padding(start = 10.dp, bottom = 10.dp)) { Caption(tr("Ещё ${shown.size - fits}", "${shown.size - fits} more"), more) }
	}
}

private val TIME = DateTimeFormatter.ofPattern("HH:mm")
private val DAY_AND_TIME = DateTimeFormatter.ofPattern("d.MM  HH:mm")

@Composable
private fun EventRow(state: LauncherState, moment: Moment, view: ReportView) {
	val at = remember(moment, view) { (if (view == ReportView.Day) TIME else DAY_AND_TIME).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(moment.entry.at)) }
	Row(Modifier.fillMaxWidth().heightIn(min = 20.dp).padding(start = 16.dp, end = 14.dp), verticalAlignment = Alignment.Top) {
		Text(at, Aether.body(11.5.sp, Aether.Muted), Modifier.width(if (view == ReportView.Day) 46.dp else 82.dp).padding(top = 1.dp))
		Box(Modifier.padding(top = 5.dp, end = 10.dp)) {
			Dot(
				when (moment.topic) {
					Topic.Death, Topic.Ban, Topic.Crash -> Aether.Bad
					Topic.Kick, Topic.Near -> Aether.Warn
					Topic.Message -> Aether.Accent
					Topic.Quiet, Topic.Closed -> Aether.Dim
				},
				6.dp,
			)
		}
		BasicText(moment.text, Modifier.weight(1f), Aether.body(12.5.sp, Aether.Log).copy(lineHeight = 17.sp), overflow = TextOverflow.Ellipsis, maxLines = 3)
		moment.clip?.let { clip -> Caption(tr("Ролик", "Clip")) { state.openClip(clip) } }
	}
}

/** Cutting needs ffmpeg; without it the video simply plays. */
private fun LauncherState.openClip(clip: Path) = if (Replays.canCut) go(Nav(Tab.Report, replay = clip)) else watch(clip)
