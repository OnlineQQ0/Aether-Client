package dev.aether.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import java.awt.Toolkit
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import kotlin.io.path.createDirectories
import kotlin.io.path.isRegularFile
import kotlin.math.abs
import kotlin.math.roundToInt

/** A mod that makes a difference, with what can't run without it, or several that weren't told apart. change: what part of the frame rate it adds, below nothing when it takes. */
class FrameCostOf(val mods: List<String>, val change: Double)

/** What the mods of a profile cost. own: the same for the client's own modules. */
class FrameCosts(val at: Long, val own: Double, val list: List<FrameCostOf>)

/** The measuring under way. */
class FrameRun(val profile: String) {
	var round by mutableIntStateOf(0)
	var about by mutableIntStateOf(0)
	var minutesLeft by mutableStateOf<Int?>(null)
}

/** What the client writes at the end of a round (its FrameTest). */
private class Measured(json: JsonObject) {
	val from = json.get("from").asLong
	val to = json.get("to").asLong
	val ms = median(json.getAsJsonArray("windows"))
	val bare = json.getAsJsonArray("bare")?.let(::median)

	private fun median(windows: JsonArray) = windows.map { it.asJsonObject.get("ms").asDouble }.sorted().let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }
}

private const val RESULT = "aether-frames.json"
private const val RECORDING = "logs/aether-frames.jfr"
private const val WORLD = "aether-frames"
private const val USUAL_ROUNDS = 20

private fun costsFile(game: Path) = game.resolve("config").resolve("aether").resolve("frame-costs.json")

private fun costsOf(game: Path): FrameCosts? = runCatching { Gson().fromJson(Files.readString(costsFile(game)), FrameCosts::class.java) }.getOrNull()

/** Measures the chosen profile's game with and without its mods, starting it again and again without showing it. */
fun LauncherState.measureFrames() {
	if (!canSwitch(profile)) return
	val now = FrameRun(profile)
	frameRun = now
	run {
		try {
			val costs = measure(now)
			val file = costsFile(installerOf(now.profile).game())
			file.parent.createDirectories()
			Files.writeString(file, Gson().toJson(costs))
			// if the mods couldn't be put back, that is what the status line has to say
			if (Started.read() == null) say(tr("Готово", "Done"), Aether.Ok)
		} finally {
			SwingUtilities.invokeLater { frameRun = null }
			refresh()
		}
	}
}

private fun LauncherState.measure(now: FrameRun): FrameCosts {
	val own = installerOf(now.profile)
	own.syncClient()
	val ready = prepareGame { say(it, Aether.Muted) }
	val set = ModSet.of(own)
	val options = own.game().resolve("options.txt")
	val started = Started(now.profile, set.files.values.flatten(), options.takeIf { it.isRegularFile() }?.let(Files::readString), played = false)
	val recording = own.game().resolve(RECORDING).also { it.parent.createDirectories() }
	val beganAt = System.currentTimeMillis()
	fun tell(round: Int, about: Int) {
		// the first round makes the world and takes longer than the others
		val left = if (round < 3) null else ((System.currentTimeMillis() - beganAt) / (round - 1.0) * (about - round + 1) / 60_000).roundToInt().coerceAtLeast(1)
		SwingUtilities.invokeLater {
			now.round = round
			now.about = about
			now.minutesLeft = left
		}
		say(tr("Замер $round из ~$about", "Round $round of about $about"), Aether.Muted)
	}
	started.write()
	try {
		if (started.options != null && Files.isWritable(options)) Installer.setOptions(options, mapOf("fullscreen" to "false"))
		tell(1, USUAL_ROUNDS)
		// the first one also makes the world, records whose code runs, and measures without the client's modules
		val first = playMeasured(own, ready, started, "-Daether.frames.bare=true", recording) ?: throw IOException(tr("игра не дошла до замера", "the game didn't get as far as measuring"))
		val shares = frameShares(recording, Owners(set.mods.mapValues { it.value.file }), first.from, first.to)
		lateinit var search: FrameSearch
		search = FrameSearch(set.needs.map { (id, needs) -> Priced(id, needs, shares[id] ?: 0.0) }, LAST + Installer.PERFORMANCE.values + FASTER) { off ->
			tell(search.round + 1, search.about + 1)
			set.leaveOn(own.mods(), set.files.keys - off)
			playMeasured(own, ready, started)?.ms
		}
		val prices = search.find()
		return FrameCosts(
			System.currentTimeMillis(), first.bare?.let { it / first.ms - 1 } ?: 0.0,
			// the mod itself first, then what had to go with it
			prices.map { price -> FrameCostOf(price.off.sortedByDescending { withDependents(setOf(it), set.needs).size }, price.without / price.with - 1) },
		)
	} finally {
		val interrupted = Thread.interrupted()
		restore(own, started, "")
		clearFrames(own)
		if (interrupted) Thread.currentThread().interrupt()
	}
}

/** What a round leaves in the game folder. */
internal fun clearFrames(own: Installer) {
	listOf(RECORDING, RESULT).forEach { runCatching { Files.deleteIfExists(own.game().resolve(it)) } }
	runCatching { Installer.deleteTree(own.game().resolve("saves").resolve(WORLD)) }
}

/** These are there to make the game faster, and the player knows what they are for. */
private val FASTER = setOf("sodium-extra", "zakoopt", "moreculling", "krypton", "modernfix", "scalablelux", "c2me", "badoptimizations", "nvidium")

private const val ROUND_MINUTES = 6L

/** One start of the game that measures the scene and closes itself. Null when it ended without an answer: it can't run with these mods. */
private fun LauncherState.playMeasured(own: Installer, ready: Game.Ready, started: Started, extra: String = "", recordTo: Path? = null): Measured? {
	val result = own.game().resolve(RESULT)
	Files.deleteIfExists(result)
	val (process, run) = launchTrial(started.profile, ready, windowed = true, "-Daether.frames=$RESULT $extra", recordTo, Toolkit.getDefaultToolkit().screenSize)
	// a launcher closed in the middle would leave this game measuring for nobody
	val quitting = Thread { run.handle.destroyForcibly() }
	Runtime.getRuntime().addShutdownHook(quitting)
	try {
		started.copy(game = "${process.pid()} ${run.startedAt}").write()
		// read and thrown away: a pipe nobody empties would stop the game
		Thread({ runCatching { process.inputStream.transferTo(java.io.OutputStream.nullOutputStream()) } }, "aether-round-output").apply { isDaemon = true }.start()
		if (!process.waitFor(ROUND_MINUTES, TimeUnit.MINUTES)) return null
		return JsonParser.parseString(Files.readString(result)).asJsonObject.let(::Measured)
	} catch (e: IOException) {
		return null
	} catch (e: JsonParseException) {
		return null
	} finally {
		// cancelled here or while the game was ending, and nobody says it twice
		var interrupted = Thread.interrupted()
		run.handle.destroyForcibly()
		runCatching { run.exit.get(10, TimeUnit.SECONDS) }.onFailure { if (it is InterruptedException) interrupted = true }
		if (quitting.state == Thread.State.NEW) Runtime.getRuntime().removeShutdownHook(quitting)
		if (interrupted) throw InterruptedException()
	}
}

private val DAY = DateTimeFormatter.ofPattern("d.MM  HH:mm")

/** Which mods take the frames, the costliest first, each with its switch. Opened from the Load page. */
@Composable
fun FrameCostPage(state: LauncherState) {
	val now = state.frameRun
	val costs = remember(state.revision, state.profile) { costsOf(state.installer.game()) }
	val mods = remember(state.revision, state.profile) { state.installer.list().associateBy { it.id } }
	Box(Modifier.fillMaxSize()) {
		AetherButton(tr("Назад", "Back"), Kind.Glass, Modifier.at(28, 4, 90, 36)) { state.back() }
		if (now == null) AetherButton(tr("Измерить", "Measure"), if (costs == null) Kind.Primary else Kind.Glass, Modifier.at(PW - 28 - 124, 4, 124, 36), !state.busy) { state.measureFrames() }
		PageTitle(
			when {
				now != null -> tr("Что съедает FPS  ·  замер ${maxOf(1, now.round)} из ~${now.about}", "What eats FPS  ·  round ${maxOf(1, now.round)} of about ${now.about}") +
					(now.minutesLeft?.let { tr("  ·  ещё ~$it мин", "  ·  about $it min left") } ?: "")
				costs != null -> tr("Что съедает FPS  ·  ", "What eats FPS  ·  ") + DAY.withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(costs.at))
				else -> tr("Что съедает FPS", "What eats FPS")
			},
		)
		RowList {
			if (now != null || costs == null) item("about") {
				ListRow(
					tr("Игра запустится раз $USUAL_ROUNDS без окна, это до получаса", "The game starts some $USUAL_ROUNDS times without a window, for up to half an hour"),
					tr("Не играй в это время: замер собьётся", "Don't play meanwhile, it would spoil the numbers"),
				)
			}
			if (now != null || costs == null) return@RowList
			val rows = costs.list.filter { row -> row.mods.any(mods::containsKey) }
			items(rows.size, key = { rows[it].mods.joinToString() }) { i ->
				// two that take more than the whole frame between them take the same part of it: they cost that much only together
				val other = rows.firstOrNull { it !== rows[i] && it.change + rows[i].change < -1 }
				CostRow(state, rows[i], mods, other?.mods?.firstNotNullOfOrNull(mods::get))
			}
			item("own") {
				ListRow(tr("Модули Aether Client", "Aether Client's modules")) { Change(costs.own) }
			}
			item("rest") {
				ListRow(if (rows.isEmpty()) tr("Моды", "Mods") else tr("Остальные моды", "The other mods"), tr("Моды для ускорения не проверялись", "Mods that make the game faster weren't checked")) { Change(0.0) }
			}
		}
	}
}

@Composable
private fun CostRow(state: LauncherState, row: FrameCostOf, mods: Map<String?, Installer.Mod>, instead: Installer.Mod?) {
	val known = row.mods.mapNotNull(mods::get)
	val first = known.first()
	val others = known.drop(1)
	val along = when {
		instead != null -> tr("Хватит выключить один: этот или «${instead.name}»", "Turning off one is enough: this or ${instead.name}")
		others.isEmpty() -> ""
		others.size <= 3 -> tr("Вместе с: ", "Along with: ") + others.joinToString { it.name }
		else -> tr("Вместе с: ", "Along with: ") + others.take(2).joinToString { it.name } + tr(" и ещё ${others.size - 2}", " and ${others.size - 2} more")
	}
	ListRow(first.name, along, active = first.enabled) {
		Change(row.change)
		Toggle(first.enabled) {
			if (!state.canSwitch(state.profile)) return@Toggle
			try {
				known.filter { mod -> mod.enabled == first.enabled }.forEach(Installer::toggle)
			} catch (e: IOException) {
				state.fail(tr("Не удалось переключить мод", "Couldn't switch the mod"), e)
			}
			state.refresh()
		}
	}
}

/** What a mod does to the frame rate. */
@Composable
private fun Change(part: Double) {
	val percent = (part * 100).roundToInt()
	Text(
		if (percent == 0) tr("Разницы не видно", "No difference seen") else (if (percent > 0) "+" else "−") + "${abs(percent)}% FPS",
		Aether.bold(13.sp, if (percent < 0) Aether.Warn else if (percent > 0) Aether.Ok else Aether.Dim),
	)
}
