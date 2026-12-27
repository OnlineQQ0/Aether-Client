package dev.aether.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Properties
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.moveTo
import kotlin.io.path.name
import kotlin.io.path.readLines

/**
 * Carries settings from one profile to another: the client's (modules, HUD, binds, theme, friends, shortcuts, items, kits)
 * and the game's keys and habits. How a profile draws, its window and memory, its passwords and what happened in it stay
 * its own. What is replaced is kept in the target's aether-backup until it is put back or cleaned out.
 */
object Sharing {
	/** What the last carrying over changed in a game folder: files with their old copies in the backup, and new ones. */
	private class Carried(val at: Long, val kept: String, val replaced: List<String>, val added: List<String>)

	private const val OPTIONS = "options.txt"
	private const val CLIENT = "config/aether/client.json"
	private const val CONFIGS = "config/aether/configs"
	/** The cape and the menu picture are files the settings point to. */
	private val WHOLE = listOf("friends.json", "shortcuts.json", "items.json", "kits.json", "cape.png", "background.png").map { "config/aether/$it" }

	/**
	 * Lines of options.txt that are about the person and not about the computer: mouse, movement, chat, camera, language.
	 * The keys (key_*) and the sound volumes (soundCategory_*) are added to them by their names.
	 */
	private val HABITS = setOf(
		"mouseSensitivity", "invertXMouse", "invertYMouse", "mouseWheelSensitivity", "discrete_mouse_scroll", "rawMouseInput",
		"autoJump", "toggleCrouch", "toggleSprint", "toggleAttack", "toggleUse", "sprintWindow", "rotateWithMinecart", "mainHand",
		"fov", "fovEffectScale", "screenEffectScale", "damageTiltStrength", "bobView",
		"autoSuggestions", "chatColors", "chatLinks", "chatLinksPrompt", "chatVisibility", "chatOpacity", "chatLineSpacing", "textBackgroundOpacity",
		"backgroundForChatOnly", "chatHeightFocused", "chatHeightUnfocused", "chatWidth", "chatScale", "chatDelay", "hideMatchedNames", "saveChatDrafts",
		"lang", "showSubtitles",
	)

	/** These click, walk or record video by themselves: whether they are on is up to each profile. */
	private val OWN_SWITCH = listOf("auto_input", "menu_navigator", "instant_replay")

	private val gson = GsonBuilder().setPrettyPrinting().create()

	private fun backups(game: Path) = game.resolve("aether-backup")

	/** In the backup folder for the last carrying over; the one before it waits in the folder of the one that came after. */
	private const val RECORD = "last-settings.json"

	private fun recordFile(game: Path) = backups(game).resolve(RECORD)

	private fun read(record: Path): Carried? = runCatching { gson.fromJson(Files.readString(record), Carried::class.java) }.getOrNull()

	private fun last(game: Path): Carried? = read(recordFile(game))

	/** When settings were last carried over to this game folder, if that can still be undone. */
	fun carriedAt(game: Path): Long? = last(game)?.at

	/** The files the undo needs: they are not old files to clean out. */
	fun needed(game: Path): Set<Path> = generateSequence(last(game)) { read(backups(game).resolve(it.kept).resolve(RECORD)) }
		.mapTo(hashSetOf(recordFile(game))) { backups(game).resolve(it.kept) }

	/** Returns whether anything was different. at tells one carrying over from another, for undoing it in every profile at once. */
	fun carry(from: Path, to: Path, at: Long): Boolean {
		// all of it is put together before the first file is touched
		val fresh = LinkedHashMap<String, ByteArray>()
		fun offer(path: String, content: ByteArray) {
			val now = to.resolve(path)
			if (!now.isRegularFile() || !Files.readAllBytes(now).contentEquals(content)) fresh[path] = content
		}
		if (from.resolve(OPTIONS).isRegularFile()) offer(OPTIONS, options(from, to))
		if (from.resolve(CLIENT).isRegularFile()) offer(CLIENT, client(from.resolve(CLIENT), to.resolve(CLIENT)))
		configs(from).forEach { offer("$CONFIGS/${it.name}", config(it, to)) }
		WHOLE.filter { from.resolve(it).isRegularFile() }.forEach { offer(it, Files.readAllBytes(from.resolve(it))) }
		if (fresh.isEmpty()) return false

		val (replaced, added) = fresh.keys.partition { to.resolve(it).isRegularFile() }
		val now = "settings-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"))
		val folder = generateSequence(1) { it + 1 }.map { if (it == 1) now else "$now.$it" }.first { !backups(to).resolve(it).exists() }
		val kept = backups(to).resolve(folder).createDirectories()
		for (path in replaced) {
			kept.resolve(path).parent.createDirectories()
			Files.copy(to.resolve(path), kept.resolve(path), StandardCopyOption.REPLACE_EXISTING)
		}
		if (recordFile(to).isRegularFile()) Files.copy(recordFile(to), kept.resolve(RECORD))
		write(recordFile(to), gson.toJson(Carried(at, folder, replaced, added)).toByteArray())
		fresh.forEach { (path, content) -> write(to.resolve(path), content) }
		return true
	}

	/** Puts back what the last carrying over replaced. What was changed since is lost with it, so that goes to the backup. */
	fun undo(game: Path) {
		val carried = last(game) ?: return
		val kept = backups(game).resolve(carried.kept)
		val undone = kept.resolveSibling("${kept.name}-undone")
		for (path in carried.replaced + carried.added) {
			val now = game.resolve(path)
			if (!now.isRegularFile()) continue
			undone.resolve(path).parent.createDirectories()
			Files.copy(now, undone.resolve(path), StandardCopyOption.REPLACE_EXISTING)
			if (path in carried.added) Files.delete(now)
		}
		for (path in carried.replaced) {
			val old = kept.resolve(path)
			if (!old.isRegularFile()) continue
			// the graphics chosen since then, or the last server, had no part in it
			val content = when (path) {
				OPTIONS -> merge(old.readLines(), game.resolve(path).linesOrNone(), sounds = true, exact = true)
				CLIENT -> client(old, game.resolve(path))
				else -> Files.readAllBytes(old)
			}
			write(game.resolve(path), content)
		}
		val before = kept.resolve(RECORD)
		if (before.isRegularFile()) before.moveTo(recordFile(game), overwrite = true) else Files.deleteIfExists(recordFile(game))
	}

	private fun Path.linesOrNone() = if (isRegularFile()) readLines() else emptyList()

	private fun configs(game: Path): List<Path> = runCatching { game.resolve(CONFIGS).listDirectoryEntries("*.json") }.getOrDefault(emptyList())

	private fun options(from: Path, to: Path): ByteArray {
		var lines = from.resolve(OPTIONS).readLines()
		val eco = from.resolve("config/aether/eco-restore.properties")
		if (eco.isRegularFile()) {
			// a game saving power is silent for the time being; its own volume waits in this file
			val volume = Properties().apply { Files.newInputStream(eco).use(::load) }.getProperty("masterVolume")
			if (volume != null) lines = lines.map { if (it.startsWith(MASTER)) MASTER + volume else it }
		}
		val target = to.resolve(OPTIONS).linesOrNone()
		// a light profile is silent on purpose, and that is neither overwritten nor passed on
		return merge(lines, target, sounds = !silent(lines) && !silent(target), exact = false)
	}

	private const val MASTER = "soundCategory_master:"

	private fun silent(options: List<String>) = options.firstOrNull { it.startsWith(MASTER) }?.substringAfter(':')?.toDoubleOrNull() == 0.0

	/** The target's lines with the carried ones taken from the source. exact: carried lines the source doesn't have go as well. */
	private fun merge(from: List<String>, to: List<String>, sounds: Boolean, exact: Boolean): ByteArray {
		fun travels(name: String) = name.startsWith("key_") || name in HABITS || sounds && name.startsWith("soundCategory_")
		val carried = from.associateByTo(LinkedHashMap()) { it.substringBefore(':') }
		// a file without its version is read as one from years ago
		carried.keys.removeIf { !travels(it) && !(to.isEmpty() && it == "version") }
		val lines = to.mapNotNull { line ->
			val name = line.substringBefore(':')
			carried.remove(name) ?: line.takeUnless { exact && travels(name) }
		}
		return (lines + carried.values).joinToString(System.lineSeparator(), postfix = System.lineSeparator()).toByteArray()
	}

	private fun json(file: Path): JsonObject = if (file.isRegularFile()) JsonParser.parseString(Files.readString(file)).asJsonObject else JsonObject()

	/** The theme, the chosen config and the servers' configs; where the menu was and the last server stay. */
	private fun client(from: Path, to: Path): ByteArray {
		val source = json(from)
		val target = json(to)
		listOf("activeConfig", "theme").forEach { if (source.has(it)) target.add(it, source.get(it)) }
		val seen = source.getAsJsonObject("ui")
		if (seen != null) {
			if (!target.has("ui")) target.add("ui", JsonObject())
			listOf("serverConfigs", "hideIps").forEach { if (seen.has(it)) target.getAsJsonObject("ui").add(it, seen.get(it)) }
		}
		return gson.toJson(target).toByteArray()
	}

	private fun config(from: Path, to: Path): ByteArray {
		val source = json(from)
		val modules = source.getAsJsonObject("modules") ?: return Files.readAllBytes(from)
		val chosen = json(to.resolve(CLIENT)).get("activeConfig")?.asString ?: "Default"
		val own = to.resolve(CONFIGS).let { folder -> folder.resolve(from.name).takeIf { it.isRegularFile() } ?: folder.resolve("$chosen.json") }
		val had = json(own).getAsJsonObject("modules")
		for (id in OWN_SWITCH) {
			// a profile that has never heard of the module has it off
			modules.getAsJsonObject(id)?.add("enabled", had?.getAsJsonObject(id)?.get("enabled") ?: JsonPrimitive(false))
		}
		return gson.toJson(source).toByteArray()
	}

	private fun write(file: Path, content: ByteArray) {
		file.parent.createDirectories()
		val aside = file.resolveSibling("${file.name}.tmp")
		Files.write(aside, content)
		aside.moveTo(file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
	}
}

/** Carries the chosen profile's settings over to others. A game writes its settings when it closes, so running ones are passed over. */
fun LauncherState.carrySettings(names: List<String>) = run {
	val (busy, free) = names.partition(::playing)
	val at = System.currentTimeMillis()
	val changed = free.filter { Sharing.carry(installer.game(), installerOf(it).game(), at) }
	val passed = passedOver(busy)
	when {
		changed.isNotEmpty() -> say(tr("Настройки перенесены: ", "Settings carried over to ") + changed.joinToString { profileName(it) } + passed, if (busy.isEmpty()) Aether.Ok else Aether.Bad)
		free.isEmpty() -> say(tr("Настройки не перенесены", "Nothing carried over") + passed, Aether.Bad)
		else -> say(tr("Настройки уже одинаковые", "The settings are already the same") + passed, if (busy.isEmpty()) Aether.Ok else Aether.Bad)
	}
}

/** Undoes the last carrying over in every profile it went to. */
fun LauncherState.undoSettings() = run {
	val at = profiles().associateWith { Sharing.carriedAt(installerOf(it).game()) }
	val latest = at.values.filterNotNull().maxOrNull() ?: return@run
	val (busy, free) = at.filterValues { it == latest }.keys.partition(::playing)
	free.forEach { Sharing.undo(installerOf(it).game()) }
	if (free.isEmpty()) say(tr("Настройки не возвращены", "Nothing was put back") + passedOver(busy), Aether.Bad)
	else say(tr("Прежние настройки на месте: ", "The previous settings are back: ") + free.joinToString { profileName(it) } + passedOver(busy), if (busy.isEmpty()) Aether.Ok else Aether.Bad)
}

private fun LauncherState.passedOver(running: List<String>) =
	if (running.isEmpty()) "" else running.joinToString { profileName(it) }.let { tr(".  Пропущено, игра запущена: $it", ".  Skipped, the game is running: $it") }

fun LauncherState.canUndoSettings() = profiles().any { Sharing.carriedAt(installerOf(it).game()) != null }

/** The row under the profile buttons that picks where the settings go: everywhere, unless told otherwise. */
@Composable
fun CarryRow(state: LauncherState, modifier: Modifier, close: () -> Unit) {
	val others = remember(state.revision, state.profile) { state.profiles() - state.profile }
	var chosen by remember(state.profile) { mutableStateOf(others.toSet()) }
	Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
		Text(tr("Перенести в", "Carry over to"), Aether.body(12.5.sp, Aether.Muted), Modifier.padding(end = 6.dp))
		val chips = rememberLazyListState()
		LazyRow(Modifier.weight(1f, fill = false).wheelAcross(chips), chips, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
			items(others) { name ->
				AetherButton(state.profileName(name), Kind.Chip, Modifier.height(30.dp), selected = name in chosen) { chosen = if (name in chosen) chosen - name else chosen + name }
			}
		}
		AetherButton(tr("Перенести", "Carry over"), Kind.Glass, Modifier.padding(start = 8.dp).size(112.dp, 32.dp), !state.busy && chosen.isNotEmpty()) {
			close()
			state.carrySettings(others.filter { it in chosen })
		}
		AetherButton(tr("Отмена", "Cancel"), Kind.Glass, Modifier.size(100.dp, 32.dp), onClick = close)
	}
}
