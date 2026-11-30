package dev.aether.launcher

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Duration

/** What one game costs the computer: share of the whole processor, of the busiest video card engine, and its memory. */
data class Load(val cpu: Double, val gpu: Double?, val ramMb: Long)

/**
 * Measures the running games while the page is open. Processor time comes from Java itself; memory and the video card
 * from one PowerShell process (Windows' own performance counters, the ones Task Manager shows), which quits when it is
 * closed or when the launcher is gone.
 */
class LoadMeter : AutoCloseable {
	private class Seen(val cpu: Duration, val at: Long)

	private val previous = HashMap<Long, Seen>()
	@Volatile
	private var counters: Map<Long, Pair<Long, Double>> = emptyMap()
	private val watcher: Process? = runCatching {
		ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-Command", script(ProcessHandle.current().pid()))
			.redirectErrorStream(true).start()
	}.getOrNull()

	init {
		val watcher = watcher
		if (watcher != null) Thread({
			val batch = HashMap<Long, Pair<Long, Double>>()
			watcher.inputStream.bufferedReader().forEachLine { line ->
				if (line == "end") {
					counters = HashMap(batch)
					batch.clear()
					return@forEachLine
				}
				val parts = line.trim().split(' ')
				val pid = parts.getOrNull(0)?.toLongOrNull() ?: return@forEachLine
				batch[pid] = (parts.getOrNull(1)?.toLongOrNull() ?: 0L) to (parts.getOrNull(2)?.toDoubleOrNull() ?: 0.0)
			}
		}, "load-meter").apply { isDaemon = true }.start()
	}

	/** The load of each game since the last call; a game seen for the first time has no processor share yet. */
	fun sample(games: Map<String, Process>): Map<String, Load> {
		val now = System.nanoTime()
		val cores = Runtime.getRuntime().availableProcessors()
		val seen = counters
		return buildMap {
			for ((name, process) in games) {
				val pid = process.pid()
				val cpu = process.toHandle().info().totalCpuDuration().orElse(null) ?: continue
				val before = previous.put(pid, Seen(cpu, now)) ?: continue
				val share = (cpu - before.cpu).toNanos().toDouble() / (now - before.at) / cores * 100
				val counted = seen[pid]
				put(name, Load(share.coerceIn(0.0, 100.0), counted?.second, (counted?.first ?: 0L) shr 20))
			}
		}
	}

	override fun close() {
		watcher?.destroy()
	}

	private companion object {
		/** Every javaw: its working set and its busiest video card engine, one line each, then "end"; once a second. */
		fun script(launcher: Long) = """
			${'$'}ErrorActionPreference = 'SilentlyContinue'
			while (Get-Process -Id $launcher) {
				${'$'}engines = @{}
				(Get-Counter '\GPU Engine(*)\Utilization Percentage').CounterSamples | ForEach-Object {
					if (${'$'}_.InstanceName -match 'pid_(\d+)_.*engtype_(.+)$') { ${'$'}engines[${'$'}matches[1] + ' ' + ${'$'}matches[2]] += ${'$'}_.CookedValue }
				}
				${'$'}busiest = @{}
				foreach (${'$'}key in ${'$'}engines.Keys) {
					${'$'}id = ${'$'}key.Split(' ')[0]
					if (${'$'}engines[${'$'}key] -gt ${'$'}busiest[${'$'}id]) { ${'$'}busiest[${'$'}id] = ${'$'}engines[${'$'}key] }
				}
				foreach (${'$'}p in Get-Process javaw) {
					[Console]::Out.WriteLine([string]::Format([Globalization.CultureInfo]::InvariantCulture, '{0} {1} {2:F2}', ${'$'}p.Id, ${'$'}p.WorkingSet64, [double]${'$'}busiest["${'$'}(${'$'}p.Id)"]))
				}
				[Console]::Out.WriteLine('end')
				[Console]::Out.Flush()
				Start-Sleep -Seconds 1
			}
		""".trimIndent()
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
