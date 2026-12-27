package dev.aether.launcher

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Duration

/** What one game costs the computer: share of the whole processor, of the busiest video card engine, and its memory. */
data class Load(val cpu: Double, val gpu: Double?, val ramMb: Long)

/**
 * Measures the running games while the page is open: processor time from Java itself, memory and the video card from
 * Windows' own counters, the ones Task Manager shows.
 */
class LoadMeter : AutoCloseable {
	private class Seen(val cpu: Duration, val at: Long)

	private val previous = HashMap<Long, Seen>()
	private val engines = runCatching { GpuEngines() }.getOrNull()

	/** The load of each game since the last call; a game seen for the first time has no processor share yet. */
	fun sample(games: Map<String, ProcessHandle>): Map<String, Load> {
		val now = System.nanoTime()
		val cores = Runtime.getRuntime().availableProcessors()
		val gpu = engines?.busiest(games.values.mapTo(HashSet()) { it.pid() })
		return buildMap {
			for ((name, process) in games) {
				val pid = process.pid()
				val cpu = process.info().totalCpuDuration().orElse(null) ?: continue
				val before = previous.put(pid, Seen(cpu, now)) ?: continue
				val share = (cpu - before.cpu).toNanos().toDouble() / (now - before.at) / cores * 100
				put(name, Load(share.coerceIn(0.0, 100.0), gpu?.let { it[pid] ?: 0.0 }, workingSet(pid) shr 20))
			}
		}
	}

	override fun close() {
		engines?.close()
	}
}

private interface Pdh : Library {
	fun PdhOpenQueryW(source: Pointer?, user: Pointer?, query: PointerByReference): Int
	fun PdhAddEnglishCounterW(query: Pointer, path: WString, user: Pointer?, counter: PointerByReference): Int
	fun PdhCollectQueryData(query: Pointer): Int
	fun PdhGetFormattedCounterArrayW(counter: Pointer, format: Int, bytes: IntByReference, items: IntByReference, buffer: Pointer?): Int
	fun PdhCloseQuery(query: Pointer): Int
}

/** How busy each process keeps the video card, from the performance counter "GPU Engine". */
private class GpuEngines : AutoCloseable {
	private val pdh = Native.load("pdh", Pdh::class.java)
	private val query = PointerByReference().also { check(pdh.PdhOpenQueryW(null, null, it) == 0) }.value
	private val counter = PointerByReference().also {
		check(pdh.PdhAddEnglishCounterW(query, WString("\\GPU Engine(*)\\Utilization Percentage"), null, it) == 0)
		// a share of time needs two readings; this is the first
		pdh.PdhCollectQueryData(query)
	}.value

	/** The load of the busiest kind of engine (3D, video encoding, copying) for each of the processes. */
	fun busiest(pids: Set<Long>): Map<Long, Double> {
		if (pdh.PdhCollectQueryData(query) != 0) return emptyMap()
		val bytes = IntByReference(0)
		val items = IntByReference(0)
		if (pdh.PdhGetFormattedCounterArrayW(counter, AS_DOUBLE, bytes, items, null) != MORE_DATA) return emptyMap()
		val buffer = Memory(bytes.value.toLong())
		if (pdh.PdhGetFormattedCounterArrayW(counter, AS_DOUBLE, bytes, items, buffer) != 0) return emptyMap()
		val byKind = HashMap<Pair<Long, String>, Double>()
		for (i in 0 until items.value) {
			val at = i * ITEM_BYTES
			// pid_1234_luid_0x00000000_0x0000D1F2_phys_0_eng_0_engtype_3D
			val name = buffer.getPointer(at).getWideString(0)
			val pid = name.substringAfter("pid_").substringBefore('_').toLongOrNull() ?: continue
			if (pid in pids) byKind.merge(pid to name.substringAfter("engtype_"), buffer.getDouble(at + 16), Double::plus)
		}
		return byKind.entries.groupingBy { it.key.first }.fold(0.0) { most, engine -> maxOf(most, engine.value) }
	}

	override fun close() {
		pdh.PdhCloseQuery(query)
	}

	private companion object {
		const val AS_DOUBLE = 0x200
		const val MORE_DATA = 0x800007D2.toInt()
		/** A name's address, a status and the value. */
		const val ITEM_BYTES = 24L
	}
}

private fun percent(value: Double) = if (value >= 10) "${value.toInt()}%" else String.format(Lang.locale, "%.1f%%", value)

private fun describe(load: Load?) = when (load) {
	null -> tr("Замеряю…", "Measuring…")
	else -> buildString {
		append(tr("Процессор ${percent(load.cpu)}", "Processor ${percent(load.cpu)}"))
		load.gpu?.let { append(tr("  ·  видеокарта ${percent(it)}", "  ·  video card ${percent(it)}")) }
		if (load.ramMb > 0) append(tr("  ·  память ", "  ·  memory ") + String.format(Lang.locale, "%.1f", load.ramMb / 1024.0) + tr(" ГБ", " GB"))
	}
}

@Composable
fun LoadPage(state: LauncherState) {
	val games = remember(state.revision) { state.profiles().filter { state.playing(it) } }
	val eco = remember(state.revision) { games.associateWith { state.eco(it) } }
	val loads by produceState(emptyMap<String, Load>()) {
		LoadMeter().use { meter ->
			while (true) {
				value = withContext(Dispatchers.IO) { meter.sample(state.runningGames()) }
				delay(2000)
			}
		}
	}
	Box(Modifier.fillMaxSize()) {
		AetherButton(tr("Что съедает FPS", "What eats FPS"), Kind.Glass, Modifier.at(28, 4, 168, 36)) { state.go(Nav(Tab.Load, frames = true)) }
		PageTitle(if (games.isEmpty()) tr("Игры не запущены", "No games running") else tr("Нагрузка  ·  ${games.size}", "Load  ·  ${games.size}"))
		RowList {
			if (games.size > 1) item {
				val all = games.mapNotNull { loads[it] }
				val total = if (all.size == games.size) Load(all.sumOf { it.cpu }, all.mapNotNull { it.gpu }.takeIf { it.isNotEmpty() }?.sum(), all.sumOf { it.ramMb }) else null
				val allEco = games.all { eco[it] == true }
				ListRow(tr("Все игры", "All games"), describe(total)) {
					Text(tr("Эко", "Eco"), Aether.body(12.5.sp, Aether.Muted))
					Toggle(allEco) { state.setEcoAll(it) }
				}
			}
			items(games.size, key = { games[it] }) { i ->
				val name = games[i]
				ListRow(state.profileName(name), describe(loads[name])) {
					Text(tr("Эко", "Eco"), Aether.body(12.5.sp, Aether.Muted))
					Toggle(eco[name] == true) { state.setEco(it, name) }
				}
			}
		}
	}
}
