package dev.aether.launcher

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One profile's games over a period: the time on servers and what happened, newest first. */
class Report(val profile: String, val playing: Boolean, val onServer: Long, val told: List<Moment>, val shown: List<Moment>) {
	/** The whole period in one line; a quiet night is just its length. */
	val summary: String
		get() {
			val played = if (onServer >= 1000) span(onServer) + tr(" на сервере", " on the server") else null
			return (listOfNotNull(played) + tally(told)).joinToString("  ·  ").ifEmpty { tr("Без серверов", "No servers") }
		}
}

/**
 * Reads the journals for the Report page: only the days it needs, and a file again only when it has changed. Lives as
 * long as the page does.
 */
class Diaries {
	private class Day(val size: Long, val changed: Long, val lines: List<Entry>)

	private val days = HashMap<Path, Day>()

	/** What was read, with everything it depends on. */
	class Reading(val stamp: List<Any?>, val reports: List<Report>)

	/** The reports of the last [hours]; [before] itself when nothing has changed since it was read. */
	@Synchronized
	fun read(before: Reading?, profiles: List<String>, playing: Set<String>, hours: Int, gameOf: (String) -> Path): Reading {
		val now = System.currentTimeMillis()
		val from = now - hours * 3_600_000L
		val firstDay = LocalDate.ofInstant(Instant.ofEpochMilli(from), ZoneId.systemDefault())
		val files = profiles.associateWith { filesIn(Journal.folder(gameOf(it))) }
		// the time on a server grows while a game plays: told once a minute
		val stamp = listOf(profiles, playing, hours, if (playing.isEmpty()) null else now / 60_000) +
			files.values.flatten().filter { it.day >= firstDay }.map { Triple(it.path, it.size, it.changed) }
		if (stamp == before?.stamp) return before
		return Reading(stamp, profiles.mapNotNull { profile -> report(profile, profile in playing, files.getValue(profile), firstDay, from, now) })
	}

	private class DayFile(val path: Path, val day: LocalDate, val size: Long, val changed: Long)

	private fun filesIn(folder: Path): List<DayFile> {
		if (!Files.isDirectory(folder)) return emptyList()
		return try {
			Files.list(folder).use { all ->
				all.toList().mapNotNull { path ->
					val name = path.fileName.toString()
					val day = DATED.matchAt(name, 0)?.let { runCatching { LocalDate.parse(it.groupValues[1]) }.getOrNull() } ?: return@mapNotNull null
					val file = path.toFile()
					DayFile(path, day, file.length(), file.lastModified())
				}
			}
		} catch (e: IOException) {
			emptyList()
		}
	}

	private fun lines(files: List<DayFile>): List<Entry> = files.flatMap { file ->
		val known = days[file.path]
		if (known != null && known.size == file.size && known.changed == file.changed) return@flatMap known.lines
		val lines = try {
			String(Files.readAllBytes(file.path), Charsets.UTF_8).lineSequence().mapNotNull { Journal.parse(it) }.toList()
		} catch (e: IOException) {
			LauncherState.record(e)
			emptyList()
		}
		days[file.path] = Day(file.size, file.changed, lines)
		lines
	}.sortedBy { it.at }

	private fun report(profile: String, playing: Boolean, files: List<DayFile>, firstDay: LocalDate, from: Long, now: Long): Report? {
		val (earlier, lines) = lines(files.filter { it.day >= firstDay }).partition { it.at < from }
		val onServer = timeOnServer(lines, wasOnServer(earlier, files, firstDay), from, if (playing) now else null)
		if (lines.isEmpty() && onServer == 0L) return null
		val told = moments(lines)
		val matters = told.filter { it.topic != Topic.Quiet }
		for (death in matters) if (death.clip?.let(Files::isRegularFile) == false) death.clip = null
		return Report(profile, playing, onServer, told, matters.ifEmpty { told }.asReversed())
	}

	/** Whether the period begins in the middle of a stay: told by the last line before it that says, however long ago. */
	private fun wasOnServer(earlier: List<Entry>, files: List<DayFile>, firstDay: LocalDate): Boolean {
		earlier.lastOrNull { it.type in ARRIVALS || it.type in DEPARTURES }?.let { return it.type in ARRIVALS }
		val before = files.filter { it.day < firstDay }.groupBy { it.day }.toSortedMap(reverseOrder())
		for (day in before.values) lines(day).lastOrNull { it.type in ARRIVALS || it.type in DEPARTURES }?.let { return it.type in ARRIVALS }
		return false
	}

	companion object {
		private val DATED = Regex("(\\d{4}-\\d\\d-\\d\\d)(-launcher)?\\.jsonl$")
		private val ARRIVALS = setOf("join", "back")
		private val DEPARTURES = setOf("kick", "left", "away", "stop", "exit", "launch", "start")

		/**
		 * The time between getting onto a server and leaving it, whichever way. A stay without an end, when the computer
		 * went off, lasted until the last line written in it; one that still goes on lasts until [now], which may be earlier
		 * than its beginning when the clock was put back.
		 */
		fun timeOnServer(lines: List<Entry>, already: Boolean, from: Long, now: Long?): Long {
			var since = if (already) from else null
			var last = from
			var total = 0L
			for (line in lines) {
				val started = since
				when (line.type) {
					in ARRIVALS -> if (started == null) since = line.at
					"launch", "start" -> if (started != null) {
						total += last - started
						since = null
					}
					in DEPARTURES -> if (started != null) {
						total += line.at - started
						since = null
					}
				}
				last = line.at
			}
			return total + (since?.let { maxOf(0, (now ?: last) - it) } ?: 0)
		}
	}
}
