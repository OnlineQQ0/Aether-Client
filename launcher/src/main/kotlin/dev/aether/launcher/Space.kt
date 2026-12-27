package dev.aether.launcher

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import java.io.IOException
import java.nio.file.FileSystemException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name

/**
 * Something that takes room on the disk: the folders and files it is made of and which of the files in them may go.
 * whole: it goes all at once or not at all. stays: the game or the launcher uses the folders themselves, so only files go.
 */
private class Place(
	val key: String,
	val title: String,
	val roots: List<Path>,
	val counts: (Path) -> Boolean = { true },
	val skip: Set<Path> = emptySet(),
	val goes: (Path, BasicFileAttributes) -> Boolean = { _, _ -> true },
	val whole: Boolean = false,
	val stays: Boolean = false,
	val note: (Weight) -> String = { "" },
	/** Where to look at these one by one instead: they are the player's own and never go in bulk. */
	val open: (() -> Unit)? = null,
)

/** What is there now and how much of it may go. */
private class Weight(val bytes: Long, val files: Int, val spare: Long)

private const val WEEK_MS = 7 * 24 * 3_600_000L

private fun LauncherState.places(): List<Place> {
	val home = Installer.home()
	val temp = Path.of(System.getProperty("java.io.tmpdir"))
	val games = profiles().associateWith { installerOf(it).game() }
	val playing = games.filterKeys(::playing).values
	fun idle(file: Path) = playing.none(file::startsWith)
	val old = System.currentTimeMillis() - WEEK_MS
	fun stale(file: Path, attrs: BasicFileAttributes) = attrs.lastModifiedTime().toMillis() < old && idle(file)
	fun gallery(replays: Boolean): () -> Unit = {
		replaysShown = replays
		go(Nav(Tab.Shots))
	}
	val sinceWeek = { found: Weight -> weight(found.spare).let { tr("старше недели: $it", "older than a week: $it") } }

	val backups = games.values.map { it.resolve("aether-backup") }
	// a world that was put away lies among the old files and is not one of them
	val worlds = backups.flatMap { it.folders() }.flatMap { it.folders() }.filter { !it.name.endsWith(GOING) && Files.exists(it.resolve("level.dat")) }
	val needed = games.flatMap { (name, game) -> installerOf(name).neededForUndo() + Sharing.needed(game) }
	val dayAgo = System.currentTimeMillis() - 24 * 3_600_000L

	return buildList {
		add(Place("replays", tr("Повторы", "Replays"), listOf(Replays.folder.real()), counts = { it.name.endsWith(".mp4") }, open = gallery(true)))
		// profiles may share one folder of them
		add(Place("shots", tr("Скриншоты", "Screenshots"), games.values.map { it.resolve("screenshots").real() }.distinct(), open = gallery(false)))
		add(
			Place(
				"backups", tr("Старые моды и паки", "Old mods and packs"), backups, skip = worlds.toSet(), stays = true,
				goes = { file, _ -> idle(file) && needed.none(file::startsWith) },
				// what the undo needs, and everything of a running game
				note = { found -> if (found.spare == found.bytes) "" else weight(found.bytes - found.spare).let { tr("останется: $it", "stays: $it") } },
			),
		)
		val day = DateTimeFormatter.ofPattern("d MMM, HH:mm", Lang.locale)
		for (gone in Installer.removed()) {
			val at = gone.at.format(day)
			add(Place("profile ${gone.folder.name}", tr("Убранный профиль «${gone.name}»", "Removed profile ${gone.name}"), listOf(gone.folder), whole = true, note = { at }))
		}
		for (world in worlds) {
			val on = runCatching { LocalDate.parse(world.parent.name).format(DateTimeFormatter.ofPattern("d MMM", Lang.locale)) }.getOrDefault("")
			add(Place("world $world", tr("Убранный мир «${world.name}»", "Removed world ${world.name}"), listOf(world), goes = { file, _ -> idle(file) }, whole = true, note = { on }))
		}
		add(
			Place(
				"logs", tr("Логи и отчёты о вылетах", "Logs and crash reports"),
				games.values.flatMap { game -> listOf(game.resolve("logs"), game.resolve("crash-reports")) + game.entries().filter { it.name.startsWith("hs_err_pid") } },
				goes = ::stale, stays = true, note = sinceWeek,
			),
		)
		add(Place("recordings", tr("Записи производительности", "Performance recordings"), listOf(home.resolve("profiles")), goes = ::stale, stays = true, note = sinceWeek))
		add(Place("cache", tr("Кэш лаунчера", "Launcher cache"), listOf(Replays.cache)))
		add(
			Place(
				"leftovers", tr("Остатки", "Leftovers"),
				listOf(home.resolve("instances-import")) + temp.entries().filter { file ->
					val ring = RING.matchEntire(file.name)
					if (ring != null) !recording(ring.groupValues[1].toLong()) else LEFT.matches(file.name) && file.toFile().lastModified() < dayAgo
				} + (home.resolve("instances-removed").entries() + backups.flatMap { it.folders() }.flatMap { it.entries() }).filter { it.name.endsWith(GOING) },
			),
		)
	}
}

/** The end of the name of a folder that is being deleted: nothing takes it for a profile or a world any more. */
private const val GOING = ".deleting"

/** Where a game records its replay, by the game's process. */
private val RING = Regex("aether-replay-(\\d{1,10})(?:-save\\d+)?")
private val LEFT = Regex("aether-download.*\\.part|aether-ffmpeg.*\\.log")

private fun recording(pid: Long) = ProcessHandle.of(pid).filter { it.isAlive }.map { game -> game.info().command().map { "java" in it.lowercase() }.orElse(true) }.orElse(false)

/** A folder of the player's own may be a link to another drive; it is only measured, so the link is followed. */
private fun Path.real(): Path = runCatching { toRealPath() }.getOrDefault(this)

private fun Path.entries(): List<Path> = runCatching { listDirectoryEntries() }.getOrDefault(emptyList())

private fun Path.folders(): List<Path> = entries().filter { it.isDirectory(LinkOption.NOFOLLOW_LINKS) }

/**
 * Walks the files of a place. What a link or a junction points to belongs to someone else, so those are passed to [link]
 * and never entered. A folder that can't be read is left out.
 */
private fun Place.walk(link: (Path) -> Unit = {}, left: (Path) -> Unit = {}, file: (Path, BasicFileAttributes) -> Unit) {
	for (root in roots) {
		if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) continue
		Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
			override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
				if (Thread.interrupted()) throw InterruptedException()
				if (dir in skip) return FileVisitResult.SKIP_SUBTREE
				// Java calls a junction a folder, and only this gives it away
				if (!attrs.isOther) return FileVisitResult.CONTINUE
				link(dir)
				return FileVisitResult.SKIP_SUBTREE
			}

			override fun visitFile(path: Path, attrs: BasicFileAttributes): FileVisitResult {
				if (attrs.isSymbolicLink) link(path) else if (counts(path)) file(path, attrs)
				return FileVisitResult.CONTINUE
			}

			override fun visitFileFailed(path: Path, e: IOException) = FileVisitResult.CONTINUE

			override fun postVisitDirectory(dir: Path, e: IOException?): FileVisitResult {
				left(dir)
				return FileVisitResult.CONTINUE
			}
		})
	}
}

private fun Place.look(): Weight {
	var bytes = 0L
	var files = 0
	var spare = 0L
	walk { path, attrs ->
		bytes += attrs.size()
		files++
		if (open == null && goes(path, attrs)) spare += attrs.size()
	}
	return Weight(bytes, files, spare)
}

private class Freed(var bytes: Long = 0, var held: Int = 0)

private fun Place.clear(freed: Freed) {
	if (whole) {
		val root = roots.single()
		if (!goes(root, Files.readAttributes(root, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS))) return
		// under another name first: a folder half gone must not come back as a profile, and one with a file in use stays whole
		val going = root.resolveSibling(root.name + GOING)
		try {
			Files.move(root, going)
		} catch (e: FileSystemException) {
			LauncherState.record(e)
			freed.held++
			return
		}
		Place(key, title, listOf(going)).clear(freed)
		return
	}
	walk(
		// only the link itself goes, and only with the folder it lies in
		link = { if (!stays) delete(it) },
		// a folder that isn't empty refuses
		left = { if (!stays || it !in roots) it.toFile().delete() },
	) { path, attrs ->
		if (!goes(path, attrs)) return@walk
		if (delete(path)) freed.bytes += attrs.size() else freed.held++
	}
}

private fun delete(file: Path): Boolean = try {
	Files.delete(file)
	true
} catch (e: FileSystemException) {
	// a file marked read-only needs the mark taken off first; one that is in use stays
	file.toFile().setWritable(true) && file.toFile().delete()
}

private fun LauncherState.clean(key: String) = run {
	// looked for anew: a game may have been started since the page was drawn
	val place = places().firstOrNull { it.key == key && it.open == null } ?: return@run
	say(tr("Удаляю: ${place.title}", "Deleting: ${place.title}"), Aether.Muted)
	val freed = Freed()
	try {
		place.clear(freed)
	} finally {
		val gone = place.roots.first()
		// a world may be called like a profile
		if (key.startsWith("profile ") && !Files.exists(gone)) forgetSettings(gone.name)
	}
	if (freed.held == 0) say(tr("Освобождено: ${weight(freed.bytes)}", "Freed: ${weight(freed.bytes)}"), Aether.Ok)
	else say(tr("Освобождено: ${weight(freed.bytes)}. Заняты другой программой: ${freed.held}", "Freed: ${weight(freed.bytes)}. In use by another program: ${freed.held}"), Aether.Bad)
}

fun weight(bytes: Long): String {
	val mb = bytes / 1_048_576.0
	return when {
		mb >= 10 * 1024 -> "${Math.round(mb / 1024)}" + tr(" ГБ", " GB")
		mb >= 1024 -> String.format(Lang.locale, "%.1f", mb / 1024) + tr(" ГБ", " GB")
		mb >= 1 || bytes == 0L -> "${Math.round(mb)}" + tr(" МБ", " MB")
		else -> "${maxOf(1, bytes / 1024)}" + tr(" КБ", " KB")
	}
}

/** What takes room on the disk, the largest first. */
@Composable
fun SpacePage(state: LauncherState) {
	var places by remember { mutableStateOf<List<Place>>(emptyList()) }
	val weights = remember { mutableStateMapOf<String, Weight>() }
	LaunchedEffect(state.revision) {
		val found = runInterruptible(Dispatchers.IO) { state.places() }
		places = found
		for (place in found) weights[place.key] = runInterruptible(Dispatchers.IO) { place.look() }
	}
	val drive by produceState<Pair<Long, Long>?>(null, state.revision) {
		value = runInterruptible(Dispatchers.IO) { runCatching { Files.getFileStore(Installer.home()).let { it.usableSpace to it.totalSpace } }.getOrNull() }
	}
	val known = places.isNotEmpty() && places.all { it.key in weights }
	val rows = places.filter { weights[it.key]?.files != 0 }.let { rows -> if (known) rows.sortedByDescending { weights.getValue(it.key).bytes } else rows }
	Box(Modifier.fillMaxSize()) {
		AetherButton(tr("Назад", "Back"), Kind.Glass, Modifier.at(28, 4, 90, 36)) { state.back() }
		val taken = if (known) weight(rows.sumOf { weights.getValue(it.key).bytes }) else "…"
		PageTitle(
			tr("Место на диске  ·  занято $taken", "Disk space  ·  $taken used") +
				(drive?.let { (free, all) -> tr("  ·  свободно ${weight(free)} из ${weight(all)}", "  ·  ${weight(free)} of ${weight(all)} free") } ?: ""),
		)
		RowList {
			items(rows.size, key = { rows[it].key }) { i ->
				val place = rows[i]
				val found = weights[place.key]
				Box(Modifier.animateItem()) {
					ListRow(place.title, if (found == null) "…" else listOf(tr("файлов: ${found.files}", "files: ${found.files}"), place.note(found)).filter { it.isNotEmpty() }.joinToString("  ·  ")) {
						Text(if (found == null) "…" else weight(found.bytes), Aether.bold(13.sp))
						when {
							place.open != null -> AetherButton(tr("Открыть", "Open"), Kind.Glass, Modifier.size(144.dp, 30.dp), onClick = place.open)
							found == null || found.spare == 0L -> Spacer(Modifier.width(144.dp))
							else -> CleanButton(if (place.whole) tr("Удалить", "Delete") else tr("Очистить", "Clean"), found.spare, !state.busy) { state.clean(place.key) }
						}
					}
				}
			}
		}
	}
}

/** What it deletes is gone for good, so the second press within a few seconds does it; the button says how much goes. */
@Composable
private fun CleanButton(label: String, bytes: Long, enabled: Boolean, onClean: () -> Unit) {
	var askedAt by remember(bytes) { mutableLongStateOf(0L) }
	LaunchedEffect(askedAt) {
		if (askedAt == 0L) return@LaunchedEffect
		delay(4_000)
		askedAt = 0L
	}
	AetherButton(if (askedAt == 0L) label else tr("Удалить ${weight(bytes)}?", "Delete ${weight(bytes)}?"), Kind.Glass, Modifier.size(144.dp, 30.dp), enabled, selected = askedAt > 0L) {
		val now = System.currentTimeMillis()
		if (askedAt == 0L) {
			askedAt = now
			return@AetherButton
		}
		// the second half of a double click is not an answer
		if (now - askedAt < 400) return@AetherButton
		askedAt = 0L
		onClean()
	}
}
