@file:OptIn(kotlin.io.path.ExperimentalPathApi::class)

package dev.aether.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.moveTo
import kotlin.io.path.name

/**
 * Everything in one file, for the same person's other computer: every profile with all that is in its game folder, and the
 * launcher's settings. Worlds and screenshots come along when asked. Passwords and sign-ins never do, and neither does
 * what the game makes again by itself. The other launcher takes the file like a profile file.
 */
object Moving {
	const val SUFFIX = ".aether.zip"
	const val WORLDS = "saves"
	const val SHOTS = "screenshots"
	private const val INDEX = "launcher.json"

	/** Folders of a game that only this computer needs, or that are made again. The mods travel by their list. */
	private val STAYS = setOf("mods", "logs", "crash-reports", "aether-backup", "server-resource-packs", "downloads", "natives", "debug")
	private val STAYS_FILES = Regex("command_history\\.txt|usercache\\.json|.*\\.(log|jfr)|hs_err_pid.*|debug-profile\\.json|aether-(eco|ask|wants-ffmpeg).*")

	/**
	 * The launcher's settings that mean the same on another computer. The Java arguments aren't among them: they can start
	 * programs, and a file can't prove whose it is.
	 */
	private val SHARED = listOf("language", "winter", "tray", "discord", "priority", "closeAfterLaunch")

	/** The launcher settings of one profile that travel with it. */
	private val OWN = listOf("nick", "memory", "winW", "winH", "fullscreen", "guard")

	/** The files of a game folder that go along, as their places inside it. */
	private fun walk(game: Path, extras: Set<String>, each: (String, Path, Long) -> Unit) {
		if (!game.isDirectory()) return
		Files.walkFileTree(game, object : SimpleFileVisitor<Path>() {
			override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
				if (dir == game) return FileVisitResult.CONTINUE
				val top = dir.parent == game
				val inside = game.relativize(dir).toString().replace('\\', '/')
				val stays = top && (dir.name in STAYS || dir.name.startsWith(".") || dir.name in setOf(WORLDS, SHOTS) - extras) ||
					inside == "config/aether/answer" || personal(inside) || attrs.isOther
				return if (stays) FileVisitResult.SKIP_SUBTREE else FileVisitResult.CONTINUE
			}

			override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
				if (Thread.interrupted()) throw InterruptedException()
				val inside = game.relativize(file).toString().replace('\\', '/')
				val stays = attrs.isSymbolicLink || personal(inside) || file.name == "session.lock" || file.parent == game && STAYS_FILES.matches(file.name)
				if (!stays) each(inside, file, attrs.size())
				return FileVisitResult.CONTINUE
			}
		})
	}

	/** A sign-in, by its name. The player's own worlds, pictures and packs may be called anything. */
	private fun personal(inside: String) =
		inside.substringBefore('/') !in setOf(WORLDS, SHOTS, "resourcepacks", "shaderpacks") && ProfileFile.PRIVATE.containsMatchIn(inside.substringAfterLast('/'))

	/** How much the worlds and the screenshots of these games take. */
	fun weigh(games: List<Path>): Map<String, Long> {
		val sizes = HashMap<String, Long>()
		for (game in games) walk(game, setOf(WORLDS, SHOTS)) { inside, _, size -> inside.substringBefore('/').takeIf { it == WORLDS || it == SHOTS }?.let { sizes.merge(it, size, Long::plus) } }
		return sizes
	}

	/** Writes the file next to its final name first: one that was cut off must not look whole. */
	fun save(target: Path, profiles: List<Pair<String, Installer>>, extras: Set<String>, setting: (String, String?) -> String?, progress: (String) -> Unit) {
		var all = 0L
		for ((_, own) in profiles) walk(own.game(), extras) { _, _, size -> all += size }
		val part = target.resolveSibling(target.name + ".part")
		try {
			if (Files.getFileStore(target.toAbsolutePath().parent).usableSpace < all / 2) throw IOException(tr("на диске мало места: нужно ${weight(all)}", "not enough room on the drive: ${weight(all)} needed"))
			var done = 0L
			var told = -1L
			ZipOutputStream(Files.newOutputStream(part).buffered(1 shl 16)).use { zip ->
				// worlds and pictures are packed already
				zip.setLevel(Deflater.BEST_SPEED)
				zip.putNextEntry(ZipEntry(INDEX))
				val index = JsonObject().apply {
					addProperty("profiles", profiles.size)
					add("settings", JsonObject().apply { SHARED.forEach { key -> setting(key, null)?.let { addProperty(key, it) } } })
				}
				zip.write(index.toString().toByteArray())
				zip.closeEntry()
				profiles.forEachIndexed { i, (name, own) ->
					val settings = OWN.mapNotNull { key -> setting(key, own.profile)?.let { key to it } }.toMap()
					ProfileFile.writeProfile(zip, "profiles/$i/", own, name, settings, progress) { put ->
						walk(own.game(), extras) { inside, file, size ->
							put(inside, file)
							done += size
							val percent = if (all == 0L) 100 else done * 100 / all
							if (percent > told) progress(tr("Сохраняю: $percent%", "Saving: $percent%"))
							told = maxOf(told, percent)
						}
					}
				}
			}
			part.moveTo(target, StandardCopyOption.REPLACE_EXISTING)
		} finally {
			Files.deleteIfExists(part)
		}
	}

	/** What came out: the profiles by the names they have now ("" is the main one), and the launcher's settings for a fresh launcher. */
	class Arrived(val profiles: List<ProfileFile.Imported>, val settings: Map<String, String>?)

	/**
	 * Unpacks everything. The first profile becomes the main one when the main one here is still as it was installed, and
	 * that one is put away; otherwise it comes in beside the others, like the rest.
	 */
	fun take(source: Path, main: Installer, progress: (String) -> Unit): Arrived {
		progress(tr("Распаковываю", "Unpacking"))
		val stage = ProfileFile.unpack(source) { it == INDEX || it.startsWith("profiles/") }
		try {
			val index = JsonParser.parseString(Files.readString(stage.resolve(INDEX))).asJsonObject
			val folders = stage.resolve("profiles").listDirectoryEntries().filter { it.isDirectory() }.sortedBy { it.name.toIntOrNull() ?: Int.MAX_VALUE }
			val fresh = untouched(main)
			val arrived = folders.mapIndexed { i, folder ->
				if (i == 0 && fresh) {
					if (main.game().exists()) Installer.putAside(main.game(), tr("Основной", "Main"))
					ProfileFile.settle(folder, emptyList(), progress, main.game()).copy(name = "")
				} else ProfileFile.settle(folder, Installer.profiles(), progress)
			}
			val settings = index.getAsJsonObject("settings")?.entrySet().orEmpty().filter { it.key in SHARED }.associate { it.key to it.value.asString }
			return Arrived(arrived.map { it.copy(settings = it.settings.filterKeys(OWN::contains)) }, settings.takeIf { fresh })
		} finally {
			Installer.deleteTree(stage)
		}
	}

	/** Nothing of the player's own is in it: only the mods that came with it, and no worlds. */
	private fun untouched(main: Installer): Boolean {
		val worlds = runCatching { main.game().resolve(WORLDS).listDirectoryEntries().isNotEmpty() }.getOrDefault(false)
		return !worlds && main.list().all { it.isAether || it.id in Installer.PERFORMANCE.values }
	}
}

/** The row under the profile buttons that saves everything: what comes along besides the profiles. */
@Composable
fun MovingRow(state: LauncherState, modifier: Modifier, close: () -> Unit) {
	val sizes by produceState(emptyMap<String, Long>(), state.revision) { value = runInterruptible(Dispatchers.IO) { Moving.weigh(state.profiles().map(state::gameOf)) } }
	var extras by remember { mutableStateOf(setOf(Moving.WORLDS, Moving.SHOTS)) }
	Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
		Text(tr("Все профили", "All profiles"), Aether.body(12.5.sp, Aether.Muted), Modifier.padding(end = 6.dp))
		for ((extra, name) in listOf(Moving.WORLDS to tr("Миры", "Worlds"), Moving.SHOTS to tr("Скриншоты", "Screenshots"))) {
			val size = sizes[extra] ?: continue
			AetherButton("$name  ·  ${weight(size)}", Kind.Chip, Modifier.height(30.dp), selected = extra in extras) { extras = if (extra in extras) extras - extra else extras + extra }
		}
		AetherButton(tr("Сохранить", "Save"), Kind.Glass, Modifier.padding(start = 8.dp).size(112.dp, 32.dp), !state.busy) {
			close()
			state.saveEverything(extras)
		}
		AetherButton(tr("Отмена", "Cancel"), Kind.Glass, Modifier.size(100.dp, 32.dp), onClick = close)
	}
}
