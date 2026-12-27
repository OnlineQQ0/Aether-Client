package dev.aether.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import javax.swing.SwingUtilities
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.io.path.name

/** A search for the mod that crashes a profile's game: the round being played, then the answer. */
class Hunt(val profile: String, val played: Boolean) {
	/** How many mods are on in this round, of how many. */
	var on by mutableIntStateOf(0)
	var of by mutableIntStateOf(0)
	var verdict by mutableStateOf<Verdict?>(null)
	/** The mods that were on, by id, and which of them each can't run without. */
	var mods: Map<String, Installer.Mod> = emptyMap()
	var needs: Map<String, Set<String>> = emptyMap()
	/** Newer builds of the ones to blame. */
	var newer by mutableStateOf<Map<Installer.Mod, Modrinth.Version>>(emptyMap())

	fun withDependents(ids: Collection<String>) = withDependents(ids, needs)
}

/** These mods and every one that can't run without them. */
internal fun withDependents(ids: Collection<String>, needs: Map<String, Set<String>>): Set<String> {
	val gone = ids.toMutableSet()
	while (needs.any { (id, needed) -> id !in gone && needed.any(gone::contains) && gone.add(id) }) Unit
	return gone
}

/** The client and what it stands on. They are switched off only when nothing else is left to blame. */
internal val LAST = setOf("aether", "fabric-api", "fabric")

/** A game that reached the menu and stays there this long isn't going to crash at start. */
internal const val STEADY_MS = 20_000L
internal const val START_MINUTES = 10L

/** What the game prints when everything is loaded; a computer without a sound card gets the second one. */
internal val UP = listOf("Sound engine started", "Error starting SoundSystem")

// ---- what the jars say about themselves

/** A mod as its jar describes it, counting the mods packed inside: the ids it brings with their versions and the ids it needs. */
internal class Manifest(val id: String, val brings: Map<String, String>, val needs: Set<String>, val packages: Set<String>, val blocks: Boolean)

private fun manifestOf(file: Path): Manifest? = runCatching {
	ZipFile(file.toFile()).use { zip ->
		fun bytes(entry: String) = zip.getEntry(entry)?.let { zip.getInputStream(it).use { stream -> stream.readBytes() } }
		val own = parse(bytes("fabric.mod.json") ?: return null)
		val brings = HashMap<String, String>()
		val needs = HashSet<String>()
		fun take(json: JsonObject, read: (String) -> ByteArray?) {
			val version = json.get("version")?.asString ?: "0"
			(listOf(json.get("id").asString) + json.getAsJsonArray("provides").orEmpty().map { it.asString }).forEach { brings.merge(it, version) { a, b -> if (Updater.newer(b, a)) b else a } }
			json.getAsJsonObject("depends")?.keySet()?.let(needs::addAll)
			for (inside in json.getAsJsonArray("jars").orEmpty()) {
				val packed = unpack(read(inside.asJsonObject.get("file").asString) ?: continue)
				take(parse(packed["fabric.mod.json"] ?: continue), packed::get)
			}
		}
		take(own, ::bytes)
		val packages = own.getAsJsonObject("entrypoints")?.entrySet().orEmpty().flatMap { it.value.asJsonArray }
			.map { if (it.isJsonObject) it.asJsonObject.get("value").asString else it.asString }
			.map { it.substringBefore("::").substringBeforeLast('.', "") }.filterTo(HashSet()) { '.' in it }
		Manifest(own.get("id").asString, brings, needs - brings.keys, packages, zip.stream().anyMatch { BLOCKS.containsMatchIn(it.name) })
	}
}.getOrNull()

private val BLOCKS = Regex("^assets/[^/]+/blockstates/.")

private fun parse(manifest: ByteArray): JsonObject = JsonParser.parseString(String(manifest, Charsets.UTF_8)).asJsonObject

private fun com.google.gson.JsonArray?.orEmpty(): Iterable<com.google.gson.JsonElement> = this ?: emptyList()

/** The manifest and the packed jars of a jar that is itself packed. */
private fun unpack(jar: ByteArray): Map<String, ByteArray> = ZipInputStream(ByteArrayInputStream(jar)).use { zip ->
	generateSequence { zip.nextEntry }.filter { it.name == "fabric.mod.json" || it.name.endsWith(".jar") }.associate { it.name to zip.readBytes() }
}

/** The mods with what each needs, and how likely each is to blame: half goes to the ones the crash names, then to the ones changed lately. */
private fun suspects(manifests: Map<Installer.Mod, Manifest>, trace: String): List<Suspect> {
	val bringers = HashMap<String, MutableList<Manifest>>()
	manifests.values.forEach { mod -> mod.brings.keys.forEach { bringers.getOrPut(it) { mutableListOf() }.add(mod) } }
	val named = manifests.filter { (mod, manifest) ->
		mod.file.name in trace || "$${manifest.id}$" in trace || "${manifest.id}.mixins" in trace || manifest.packages.any { "at $it." in trace || "/$it." in trace }
	}.keys
	val lately = System.currentTimeMillis() - 3 * 24 * 3_600_000L
	val changed = manifests.keys.filter { it.file.toFile().lastModified() > lately }.toSet()
	return manifests.map { (mod, manifest) ->
		// several can bring the same library: the loader takes the newest one, and the mod of that very name before all
		val needs = manifest.needs.mapNotNull { need ->
			val from = bringers[need] ?: return@mapNotNull null
			from.firstOrNull { it.id == need } ?: from.reduce { a, b -> if (Updater.newer(b.brings.getValue(need), a.brings.getValue(need))) b else a }
		}.mapTo(HashSet()) { it.id }
		Suspect(manifest.id, needs, 0.2 / manifests.size + (if (mod in named) 0.5 / named.size else 0.0) + (if (mod in changed) 0.3 / changed.size else 0.0))
	}
}

/** The mods of a profile that are on and can be switched off: by id, with their files and what each can't run without. */
internal class ModSet private constructor(manifests: Map<Installer.Mod, Manifest>, trace: String, val stuck: List<Installer.Mod>) {
	val suspects = suspects(manifests, trace)
	val mods = manifests.entries.associate { it.value.id to it.key }
	val files = manifests.entries.groupBy({ it.value.id }, { it.key.file.name })
	val needs = suspects.associate { it.id to it.needs }
	/** Mods with blocks of their own. */
	val blocks = manifests.values.filter { it.blocks }.map { it.id }.toSet()

	/** Leaves on exactly these. */
	fun leaveOn(folder: Path, on: Set<String>) = files.forEach { (id, names) -> names.forEach { switch(folder, it, id in on) } }

	companion object {
		fun of(own: Installer, trace: String = ""): ModSet {
			// a mod with a switched-off file of the same name can't be switched off, so it stays on
			val (stuck, mods) = own.list().filter { it.enabled }.partition { own.mods().resolve(it.file.name + ".disabled").exists() }
			return ModSet(mods.mapNotNull { mod -> manifestOf(mod.file)?.let { mod to it } }.toMap(), trace, stuck)
		}
	}
}

// ---- switching

/**
 * A search under way, written down before the first mod is switched: the files that were on, and the game's options,
 * because a game that runs without some of its mods forgets their keys. The launcher may be closed in the middle, and the
 * next one puts everything back by this.
 */
internal data class Started(val profile: String, val on: List<String>, val options: String?, val played: Boolean, val game: String? = null) {
	fun write() {
		val aside = FILE.resolveSibling("${FILE.name}.tmp")
		Files.writeString(aside, Gson().toJson(this))
		Files.move(aside, FILE, StandardCopyOption.ATOMIC_MOVE)
	}

	/** Returns what is left to do when something still holds a file, or null; the other mods are back all the same. */
	fun putBack(own: Installer): Started? {
		val held = on.filter { name ->
			try {
				switch(own.mods(), name, true)
				false
			} catch (e: FileSystemException) {
				true
			}
		}
		try {
			if (held.isNotEmpty()) {
				// the ones that are back are the player's again: the one to blame may be off before the last file is free
				if (held.size < on.size) copy(on = held).write()
				return copy(on = held)
			}
			val file = own.game().resolve("options.txt")
			// the folder may be gone with its profile, and a file the game couldn't change needn't be written
			if (options != null && own.game().exists() && !(file.isRegularFile() && Files.readString(file) == options)) Files.writeString(file, options)
			Files.deleteIfExists(FILE)
			return null
		} catch (e: IOException) {
			// written down once and not at every try
			if (on.isNotEmpty()) LauncherState.record(e)
			return copy(on = held)
		}
	}

	companion object {
		private val FILE: Path get() = Installer.home().resolve("mod-search.json")

		/** Null for a damaged file as well: Gson leaves out what isn't there, and the launcher has to start all the same. */
		fun read(): Started? = runCatching {
			Gson().fromJson(Files.readString(FILE), Started::class.java).takeIf { (it.profile as String?) != null && (it.on as List<String>?) != null }
		}.getOrNull()
	}
}

/** Only the name changes, the way the switches on the Mods page do it. */
private fun switch(mods: Path, name: String, on: Boolean) {
	val lit = mods.resolve(name)
	val out = mods.resolve("$name.disabled")
	val (from, to) = if (on) out to lit else lit to out
	if (!from.isRegularFile() || to.exists()) return
	for (attempt in 1..20) try {
		Files.move(from, to)
		return
	} catch (e: FileSystemException) {
		// a game that has just ended, or an antivirus, lets go of the file in a moment
		if (attempt == 20) throw e
		Thread.sleep(150)
	}
}

/** Puts everything back as it was. While something holds a file it goes on trying, and so does the next start of the launcher. */
internal fun LauncherState.restore(own: Installer, started: Started, text: String) {
	var left = started.putBack(own)
	if (left == null) {
		say(text, Aether.Muted)
		refresh()
		return
	}
	load {
		// after the search has said its last word
		while (busy) Thread.sleep(100)
		notBack()
		while (left != null) {
			Thread.sleep(2_000)
			left = left?.putBack(own)
		}
		say(tr("Моды снова как были", "The mods are back as they were"), Aether.Ok)
		refresh()
	}
}

private fun LauncherState.notBack() = say(tr("Моды ещё не на месте: файл занят другой программой", "The mods aren't back yet: another program is using a file"), Aether.Bad)

/** Puts the mods back after a search the launcher was closed in the middle of. */
internal fun LauncherState.finishSearch() {
	val started = Started.read() ?: return
	val own = installerOf(started.profile)
	val text = tr("Проверка модов прервалась, они снова как были", "The check of the mods was cut short, they are back as they were")
	clearFrames(own)
	val game = started.game?.let { adoptTrial(started.profile, it) }
	if (game != null && started.played) {
		game.exit.thenRun { restore(own, started, text) }
		return
	}
	if (game != null) {
		game.handle.destroyForcibly()
		runCatching { game.exit.get(10, TimeUnit.SECONDS) }
	}
	restore(own, started, text)
}

// ---- the rounds

/** A running game holds the files of its mods; says so and returns true. */
private fun LauncherState.inUse(profile: String): Boolean {
	if (!playing(profile)) return false
	say(tr("Сначала закрой игру этого профиля", "Close this profile's game first"), Aether.Bad)
	return true
}

/** Whether the profile's mods can be switched now; says why when they can't. */
internal fun LauncherState.canSwitch(profile: String): Boolean {
	if (busy || inUse(profile)) return false
	if (Started.read() == null) return true
	notBack()
	return false
}

/** Finds which mod crashes the profile's game, starting it again and again with a part of the mods. */
fun LauncherState.findBroken(problem: Problem) {
	if (!canSwitch(problem.profile)) return
	val hunt = Hunt(problem.profile, problem.late)
	this.hunt = hunt
	run {
		try {
			val verdict = search(hunt, problem)
			SwingUtilities.invokeLater {
				hunt.verdict = verdict
				// another profile may have crashed meanwhile, and its card waits
				if (console.problem === problem) console.problem = null
			}
			// if the mods couldn't be put back, that is what the status line has to say
			if (Started.read() == null) say(title(hunt, verdict), if (verdict is Verdict.Found || verdict == Verdict.Quiet) Aether.Ok else Aether.Bad)
			load { lookForNewer(hunt, verdict) }
		} finally {
			SwingUtilities.invokeLater { if (hunt.verdict == null) this.hunt = null }
		}
	}
}

private fun LauncherState.search(hunt: Hunt, problem: Problem): Verdict {
	val own = installerOf(hunt.profile)
	own.syncClient()
	val ready = prepareGame { say(it, Aether.Muted) }
	val set = ModSet.of(own, problem.trace)
	// a world opened without the mod its blocks come from loses them, so a person who plays the rounds keeps those mods
	val kept = if (hunt.played) set.blocks - LAST else emptySet()
	val (last, usual) = set.suspects.partition { it.id in LAST || it.id in kept }
	hunt.mods = set.mods
	hunt.needs = set.needs

	val options = own.game().resolve("options.txt")
	val started = Started(hunt.profile, set.files.values.flatten(), options.takeIf { it.isRegularFile() }?.let(Files::readString), hunt.played)
	started.write()
	try {
		if (!hunt.played && started.options != null && Files.isWritable(options)) Installer.setOptions(options, mapOf("fullscreen" to "false"))
		var classMissing: Boolean? = null
		lateinit var halving: Halving
		halving = Halving(usual, last) { on ->
			if (!on.containsAll(kept)) return@Halving null
			val round = halving.round
			val about = halving.about
			say(
				if (hunt.played) tr("Раунд $round из ~$about: поиграй как обычно и закрой игру", "Round $round of about $about: play as usual, then close the game")
				else tr("Раунд $round из ~$about", "Round $round of about $about"),
				Aether.Muted,
			)
			SwingUtilities.invokeLater {
				hunt.on = on.size
				hunt.of = set.files.size
			}
			set.leaveOn(own.mods(), on)
			val end = playRound(hunt, own, ready, started)
			when {
				end.unfit -> null
				!end.crashed -> false
				// a class nobody missed with all the mods on: this one needs another mod and doesn't say so
				classMissing == false && end.classMissing -> null
				else -> true.also { if (classMissing == null) classMissing = end.classMissing }
			}
		}
		val verdict = halving.find()
		return if (verdict == Verdict.Elsewhere && set.stuck.isNotEmpty()) Verdict.Unsure(set.stuck.map { it.name }) else verdict
	} finally {
		// cancelled: this thread has to wait and write a little more before it ends
		val interrupted = Thread.interrupted()
		restore(own, started, "")
		if (interrupted) Thread.currentThread().interrupt()
	}
}

/** How a round ended. unfit: the loader refused this set of mods, which says nothing about the crash. */
private class End(val crashed: Boolean, val unfit: Boolean = false, val classMissing: Boolean = false)

private val MISSING = Regex("(?m)^(Caused by: |Exception in thread .*)?java\\.lang\\.(NoClassDefFoundError|ClassNotFoundException)")

/** What a round's game prints: whether it got to the menu, and the end of it for a crash without a report. */
private class Output(process: Process) {
	@Volatile
	var upAt = 0L
	@Volatile
	var unfit = false
	private val end = ArrayDeque<String>()
	private val reader = Thread({
		runCatching {
			process.inputStream.bufferedReader().forEachLine { line ->
				if (upAt == 0L && UP.any { it in line }) upAt = System.currentTimeMillis()
				if (UNFIT.any { it in line }) unfit = true
				synchronized(end) {
					end.addLast(line)
					if (end.size > 300) end.removeFirst()
				}
			}
		}
	}, "aether-round-output").apply {
		isDaemon = true
		start()
	}

	/** The last lines of a game that has just ended may still be on their way, and they say why. */
	fun finish() = reader.join(3_000)

	fun text() = synchronized(end) { end.joinToString("\n") }

	private companion object {
		val UNFIT = listOf("Incompatible mods found", "Mod resolution failed", "Incompatible mod set")
	}
}

private fun LauncherState.playRound(hunt: Hunt, own: Installer, ready: Game.Ready, started: Started): End {
	val startedAt = System.currentTimeMillis()
	val (process, run) = launchTrial(hunt.profile, ready, windowed = !hunt.played)
	var gently = hunt.played
	// a launcher closed in the middle would leave this game standing in its menu without half of the mods
	val quitting = Thread { run.handle.destroyForcibly() }
	if (!hunt.played) Runtime.getRuntime().addShutdownHook(quitting)
	try {
		started.copy(game = "${process.pid()} ${run.startedAt}").write()
		val output = Output(process)
		while (true) {
			Thread.sleep(500)
			val report = crashReport(own, startedAt)
			val alive = process.isAlive
			if (report != null) {
				// it may still be writing it
				runCatching { run.exit.get(3, TimeUnit.SECONDS) }.onFailure { if (it is InterruptedException) throw it }
				val text = runCatching { Files.readString(report).substringBefore("-- System Details --") }.getOrDefault("")
				return End(true, classMissing = MISSING.containsMatchIn(text))
			}
			if (!alive) {
				if (quitting.state != Thread.State.NEW) throw CancellationException()
				output.finish()
				if (output.unfit) return End(crashed = true, unfit = true)
				val closed = process.exitValue() == 0 || closedByHand(hunt.profile)
				if (!closed) return End(true, classMissing = MISSING.containsMatchIn(output.text()))
				if (hunt.played) return End(false)
				// closing the game of a round that plays itself means enough of it
				throw CancellationException()
			}
			if (hunt.played) continue
			val now = System.currentTimeMillis()
			if (output.upAt > 0 && now - output.upAt >= STEADY_MS) {
				gently = true
				return End(false)
			}
			if (output.upAt == 0L && now - startedAt > START_MINUTES * 60_000) throw IOException(tr("игра за $START_MINUTES минут не дошла до меню", "the game didn't reach the menu in $START_MINUTES minutes"))
		}
	} finally {
		var interrupted = Thread.interrupted()
		try {
			if (gently && run.isAlive) closeGame(run) else run.handle.destroyForcibly()
		} catch (e: InterruptedException) {
			interrupted = true
		}
		runCatching { run.exit.get(10, TimeUnit.SECONDS) }
		if (quitting.state == Thread.State.NEW) Runtime.getRuntime().removeShutdownHook(quitting)
		// cancelled while the game was closing, and nobody says it twice
		if (interrupted) throw InterruptedException()
	}
}

/** Without a network there is simply nothing to offer. */
private fun LauncherState.lookForNewer(hunt: Hunt, verdict: Verdict) {
	val blamed = (verdict as? Verdict.Found)?.causes.orEmpty().flatMap { it.mods }.filter { it != "aether" }.mapNotNull(hunt.mods::get)
	val newer = try {
		Modrinth.updates(blamed.map { it.file }, ver.mc)
	} catch (e: IOException) {
		LauncherState.record(e)
		return
	}
	SwingUtilities.invokeLater { hunt.newer = blamed.mapNotNull { mod -> newer[mod.file]?.let { mod to it } }.toMap() }
}

// ---- the answer

private fun quoted(names: List<String>): String {
	val shown = names.map { tr("«$it»", it) }
	return if (shown.size < 2) shown.joinToString() else shown.dropLast(1).joinToString() + tr(" и ", " and ") + shown.last()
}

private fun Hunt.names(ids: Collection<String>) = ids.map { mods[it]?.name ?: it }

private fun title(hunt: Hunt, verdict: Verdict): String = when (verdict) {
	is Verdict.Found -> {
		val names = quoted(hunt.names(verdict.causes.flatMap { it.mods }.distinct()))
		when {
			verdict.causes.any { it.groups.size > 1 } -> tr("$names не уживаются", "$names don't get along")
			verdict.causes.sumOf { it.mods.size } > 1 -> tr("Игру ломают $names", "$names break the game")
			else -> tr("Игру ломает $names", "$names breaks the game")
		}
	}
	is Verdict.Unsure -> tr("Точно сказать не вышло", "No certain answer")
	Verdict.Quiet -> tr("Сейчас игра не вылетает", "The game doesn't crash now")
	Verdict.Elsewhere -> tr("Дело не в модах", "The mods aren't to blame")
}

private fun detail(hunt: Hunt, verdict: Verdict): String = when (verdict) {
	is Verdict.Found -> {
		val blamed = verdict.causes.flatMap { it.mods }.toSet()
		val dependents = hunt.names(hunt.withDependents(blamed) - blamed)
		when {
			verdict.causes.any { it.groups.size > 1 } -> tr("По отдельности с ними вылета нет", "No crash with either one alone")
			verdict.shared != null -> quoted(hunt.names(listOf(verdict.shared))).let { tr("Им нужен $it: возможно, дело в нём", "They need $it, so it may be the cause") }
			verdict.causes.size > 1 -> tr("Каждый сам по себе", "Each one does it by itself")
			blamed.size > 1 -> tr("Они нужны друг другу, порознь не проверить", "They need each other and can't be checked apart")
			dependents.isEmpty() || "aether" in blamed || "fabric-api" in blamed -> tr("Без него вылета нет", "No crash without it")
			else -> tr("Без него не работают: ${dependents.joinToString()}", "Can't run without it: ${dependents.joinToString()}")
		}
	}
	is Verdict.Unsure -> if (verdict.likely.isEmpty()) tr("Вылет случается не каждый раз", "The crash comes and goes") else hunt.names(verdict.likely).joinToString().let { tr("Скорее всего: $it", "Most likely: $it") }
	Verdict.Quiet -> tr("Со всеми модами раунд прошёл без вылета", "A round with every mod on went without a crash")
	Verdict.Elsewhere -> tr("Игра вылетает и без них. Проверь драйвер видеокарты и аргументы Java", "The game crashes without them too. Check the video driver and the Java arguments")
}

private fun LauncherState.switchOff(hunt: Hunt, ids: Collection<String>) {
	if (inUse(hunt.profile)) return
	val gone = hunt.withDependents(ids).mapNotNull(hunt.mods::get)
	try {
		gone.forEach(Installer::toggle)
		say(tr("Выключено: ${gone.joinToString { it.name }}", "Turned off: ${gone.joinToString { it.name }}"), Aether.Ok)
	} catch (e: IOException) {
		fail(tr("Не удалось выключить мод", "Couldn't turn the mod off"), e)
	}
	this.hunt = null
	refresh()
}

private fun LauncherState.updateBlamed(hunt: Hunt) = if (inUse(hunt.profile)) Unit else run {
	val own = installerOf(hunt.profile)
	hunt.newer.forEach { (mod, version) -> own.replace(mod, version) { say(it, Aether.Muted) } }
	own.installDependencies { say(it, Aether.Muted) }
	say(tr("Обновлено: ${hunt.newer.keys.joinToString { it.name }}", "Updated: ${hunt.newer.keys.joinToString { it.name }}"), Aether.Ok)
	SwingUtilities.invokeLater { this.hunt = null }
}

/** On the Console page in place of the crash card: the search while it goes on, then what it found. */
@Composable
fun HuntCard(state: LauncherState, hunt: Hunt) {
	val verdict = hunt.verdict
	Box(Modifier.at(28, 48, PW - 56, 122).drawBehind { glassPlate(0f) }) {
		Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
			Label((if (hunt.profile == state.profile) "" else state.profileName(hunt.profile) + "  ·  ") + (if (verdict == null) tr("Ищу сломанный мод", "Looking for the broken mod") else title(hunt, verdict)), Aether.bold(14.5.sp))
			val line = if (verdict != null) detail(hunt, verdict) else if (hunt.of == 0) "" else tr("Включено модов: ${hunt.on} из ${hunt.of}", "Mods on: ${hunt.on} of ${hunt.of}")
			Label(line, Aether.body(12.5.sp, Aether.Muted))
		}
		Row(Modifier.at(16, 74), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
			if (verdict == null) {
				AetherButton(tr("Отменить", "Cancel"), Kind.Glass, Modifier.size(100.dp, 34.dp)) { state.cancel() }
				return@Row
			}
			@Composable
			fun action(text: String, primary: Boolean, width: Int = 120, onClick: () -> Unit) =
				AetherButton(text, if (primary) Kind.Primary else Kind.Glass, Modifier.size(width.dp, 34.dp), !state.busy, onClick = onClick)
			val pair = (verdict as? Verdict.Found)?.causes?.singleOrNull()?.groups?.takeIf { it.size > 1 }
			val blamed = when (verdict) {
				is Verdict.Found -> verdict.causes.flatMap { it.mods }.distinct()
				is Verdict.Unsure -> verdict.likely.singleOrNull()?.takeIf { it in hunt.mods }.let(::listOfNotNull)
				else -> emptyList()
			}
			if (hunt.newer.isNotEmpty()) action(tr("Обновить", "Update"), primary = true) { state.updateBlamed(hunt) }
			if (pair != null) pair.forEachIndexed { i, group ->
				action(tr("Выключить ${quoted(hunt.names(group))}", "Turn off ${quoted(hunt.names(group))}"), primary = i == 0 && hunt.newer.isEmpty(), width = 250) { state.switchOff(hunt, group) }
			} else if (blamed.isNotEmpty() && "aether" !in hunt.withDependents(blamed)) {
				action(tr("Выключить", "Turn off"), primary = hunt.newer.isEmpty()) { state.switchOff(hunt, blamed) }
			}
			AetherButton(tr("Скрыть", "Hide"), Kind.Glass, Modifier.size(100.dp, 34.dp)) { state.hunt = null }
		}
	}
}
