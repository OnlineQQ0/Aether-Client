package dev.aether.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.JsonArray
import com.google.gson.JsonParser

/** What each release changed, from `changes.json` in the launcher's own jar, so it needs no network after an update. */
object Changes {
	data class Entry(val version: String, val ru: List<String>, val en: List<String>)

	private val all: List<Entry> by lazy {
		val text = Changes::class.java.getResourceAsStream("/changes.json")!!.use { String(it.readAllBytes(), Charsets.UTF_8) }
		JsonParser.parseString(text).asJsonArray.map { it.asJsonObject }.map {
			Entry(it.get("version").asString, it.getAsJsonArray("ru").strings(), it.getAsJsonArray("en").strings())
		}
	}

	private fun JsonArray.strings() = map { it.asString }

	/** The releases after [seen] up to [current], newest first; without a [seen] version only the current one. */
	fun since(seen: String?, current: String): List<Entry> = all.filter {
		if (seen == null) it.version == current else Updater.newer(it.version, seen) && !Updater.newer(it.version, current)
	}
}

/** Shown on the Play page after an update until it is closed. */
@Composable
fun ChangesCard(entries: List<Changes.Entry>, modifier: Modifier, close: () -> Unit) {
	val lines = entries.flatMap { if (Lang.english) it.en else it.ru }.take(5)
	Column(modifier.drawBehind { glassPlate(0f) }.padding(horizontal = 16.dp, vertical = 13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
		Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
			Text(tr("Новое в ${entries.first().version}", "New in ${entries.first().version}"), Aether.bold(13.sp), Modifier.weight(1f))
			Caption(tr("Закрыть", "Close"), close)
		}
		lines.forEach { Label("·  $it", Aether.body(12.5.sp, Aether.Log)) }
	}
}
