@file:OptIn(kotlin.io.path.ExperimentalPathApi::class)

package dev.aether.launcher

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonParser
import com.sun.management.OperatingSystemMXBean
import java.io.IOException
import java.lang.management.ManagementFactory
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.ZipFile
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.moveTo
import kotlin.io.path.name
import kotlin.io.path.readLines
import kotlin.io.path.walk
import kotlin.io.path.writeLines

/**
 * Looks after a profile's game folder in the launcher's own folder (AetherLauncher/versions/<version> for the main
 * profile, AetherLauncher/instances/<name> for the others): the client jar, mods, resource and shader packs, worlds.
 * Starting the game is Game's job.
 */
class Installer(private val mc: String) {
	data class Mod(val file: Path, val id: String?, val name: String, val description: String, val enabled: Boolean) {
		val isAether: Boolean get() = id == "aether"
	}

	/** A resource pack: a file in the packs folder, or the one built into the client (file == null). */
	data class Pack(val id: String, val name: String, val file: Path?, val enabled: Boolean)

	/** A world in the saves folder. */
	data class World(val folder: String, val changed: Long, val megabytes: Long)

	/**
	 * The profile being looked after: "" is the main one. Every other profile is a game folder of its own, with its own
	 * mods, settings and worlds; the game files themselves (libraries, assets) are shared.
	 */
	var profile = ""

	/** The game folder, in the launcher's own folder. */
	fun game(): Path = if (profile.isEmpty()) home().resolve("versions").resolve(mc) else home().resolve("instances").resolve(profile)

	fun mods(): Path = game().resolve("mods")

	fun packsDir(): Path = game().resolve("resourcepacks")

	fun shadersDir(): Path = game().resolve("shaderpacks")

	fun installed() = mods().isDirectory()

	/** Creates the game folder. With a Prism instance as the source, its mods and settings are copied over (the source is not touched). */
	fun install(source: String?, progress: (String) -> Unit) {
		mods().createDirectories()
		if (source != null) {
			val from = Prism.gameDir(source)
			for (folder in listOf("mods", "config", "resourcepacks", "shaderpacks")) {
				progress(tr("Переношу $folder из «$source»", "Moving $folder from $source"))
				copyTree(from.resolve(folder), game().resolve(folder))
			}
			copyFiles(from, game(), SHARED_FILES)
		}
		syncClient()
		if (source == null) installPerformance(progress)
	}

	/**
	 * A new profile made from this one. A full copy takes the mods, settings, packs and the server list. A light one is
	 * for a second window that only has to stay in the game: just the client and the performance mods, a short view
	 * distance, a low frame limit, no sound.
	 */
	/** A new profile from source (a profile name, "" for the main one): its mods and settings, or only the light set. */
	fun createProfile(name: String, light: Boolean, source: String = profile, progress: (String) -> Unit) {
		val origin = Installer(mc).also { it.profile = source }
		val from = origin.game()
		val to = home().resolve("instances").resolve(name)
		if (to.exists()) throw IOException(tr("Профиль «$name» уже есть", "Profile $name already exists"))
		to.resolve("mods").createDirectories()
		progress(tr("Создаю профиль «$name»", "Creating profile $name"))
		copyTree(from.resolve("config"), to.resolve("config"))
		ProfileFile.DIARY.forEach { deleteTree(to.resolve("config").resolve(it)) }
		if (light) {
			val keep = PERFORMANCE.values.toSet()
			origin.list().filter { it.enabled && (it.isAether || it.id in keep) }.forEach { it.file.copyTo(to.resolve("mods").resolve(it.file.name)) }
		} else {
			listOf("mods", "resourcepacks", "shaderpacks").forEach { copyTree(from.resolve(it), to.resolve(it)) }
		}
		copyFiles(from, to, SHARED_FILES)
		if (light) {
			setOptions(
				to.resolve("options.txt"), linkedMapOf(
					"renderDistance" to "2", "simulationDistance" to "5", "maxFps" to "15", "particles" to "2",
					"entityShadows" to "false", "renderClouds" to "\"false\"", "mipmapLevels" to "0", "fullscreen" to "false",
					"soundCategory_master" to "0.0", "pauseOnLostFocus" to "false",
				),
			)
		} else {
			// two windows fighting over one full screen is no use
			setOptions(to.resolve("options.txt"), mapOf("pauseOnLostFocus" to "false"))
		}
	}

	// ---- mods

	fun list(): List<Mod> {
		val files = runCatching { mods().listDirectoryEntries() }.getOrDefault(emptyList())
		return files.filter { it.name.endsWith(".jar") || it.name.endsWith(".jar.disabled") }
			.map(::readMod)
			.sortedWith(compareByDescending<Mod> { it.isAether }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
	}

	private fun readMod(file: Path): Mod {
		var id: String? = null
		var name = file.name.replace(".disabled", "").replace(".jar", "")
		var description = ""
		runCatching {
			ZipFile(file.toFile()).use { zip ->
				val entry = zip.getEntry("fabric.mod.json") ?: return@use
				val info = JsonParser.parseReader(zip.getInputStream(entry).reader(Charsets.UTF_8)).asJsonObject
				if (info.has("id")) id = info.get("id").asString
				if (info.has("name")) name = info.get("name").asString
				if (info.has("description")) description = info.get("description").asString.replace('\n', ' ').trim()
			}
		}
		return Mod(file, id, name, description, file.name.endsWith(".jar"))
	}

	/** Puts the bundled client jar into the game, replacing any other copy of it. Returns true if it changed. */
	fun syncClient(): Boolean {
		val bundled = Installer::class.java.getResourceAsStream("/client/aether-client-$mc.jar")?.use { it.readAllBytes() }
			?: throw IOException(tr("В лаунчере нет клиента для $mc", "The launcher has no client for $mc"))
		val target = mods().resolve("aether-client-$mc.jar")
		val same = target.isRegularFile() && Files.readAllBytes(target).contentEquals(bundled)
		list().filter { it.isAether && !(same && it.file == target) }.forEach { Files.delete(it.file) }
		if (!same) Files.write(target, bundled)
		return !same
	}

	/** Installs the performance mods that aren't there yet. Returns how many were added. */
	fun installPerformance(progress: (String) -> Unit): Int {
		val have = list().mapNotNull { it.id }.toSet()
		val seen = HashSet<String>()
		val added = PERFORMANCE.filter { (_, id) -> id !in have }.count { (slug, _) ->
			progress(tr("Ставлю $slug", "Installing $slug"))
			Modrinth.install(slug, mc, "fabric", mods(), seen, true, progress)
		}
		dedupe()
		return added
	}

	/** Installs a mod from Modrinth with its required dependencies. False when it has no build for this version. */
	fun installMod(project: String, progress: (String) -> Unit): Boolean {
		val ok = Modrinth.install(project, mc, "fabric", mods(), HashSet(), false, progress)
		dedupe()
		return ok
	}

	/** Looks up every installed mod on Modrinth and installs the required dependencies that are missing. The builds they pushed out go to displaced. */
	fun installDependencies(displaced: MutableList<Swap> = mutableListOf(), progress: (String) -> Unit): Int {
		progress(tr("Проверяю зависимости модов", "Checking mod dependencies"))
		val missing = Modrinth.missingDependencies(list().filter { it.enabled }.map { it.file })
		val seen = HashSet<String>()
		val added = missing.count { Modrinth.install(it, mc, "fabric", mods(), seen, false, progress) }
		displaced += dedupe()
		return added
	}

	/**
	 * Swaps a mod's file for another build. The old file is not deleted: it goes to "aether-backup" in the game folder.
	 * A switched-off mod stays switched off. Settings aren't touched. Null when that build is already in place.
	 */
	fun replace(old: Mod, version: Modrinth.Version, progress: (String) -> Unit): Swap? {
		if (Modrinth.sha1(old.file).equals(version.sha1, ignoreCase = true)) return null
		// downloaded aside: the new build can have the old one's name, and the old one has to be out of the way first
		val fresh = Modrinth.download(version, incoming(), progress)
		val kept = backup(old.file)
		val target = mods().resolve(if (old.enabled) fresh.name else fresh.name + ".disabled")
		try {
			if (target.exists()) backup(target)
			fresh.moveTo(target)
		} catch (e: IOException) {
			kept.moveTo(old.file)
			throw e
		}
		return Swap(old.id, old.file.name, backups().relativize(kept).toString(), fresh.name)
	}

	/** One mod of an update: the file it had (was), where that file is kept in the backup, and the file it has now. */
	data class Swap(val id: String?, val was: String, val kept: String, val now: String)

	/** What the last "update all" did, for undoing it: the swaps, the dependencies that came along and the builds those pushed out. */
	private class Update(val swaps: List<Swap>, val added: List<String>, val displaced: List<Swap>)

	private fun updateFile() = backups().resolve("last-update.json")

	private fun lastUpdate(): Update? = runCatching { gson.fromJson(Files.readString(updateFile()), Update::class.java) }.getOrNull()

	/** Whether the last update can be undone: its old files are still in the backup. */
	fun canRollBack() = lastUpdate()?.swaps?.any { backups().resolve(it.kept).exists() } == true

	/** What undoing the last update takes from the backup: not old files to clean out. */
	fun neededForUndo(): Set<Path> = lastUpdate()?.let { update -> (update.swaps + update.displaced).mapTo(hashSetOf(updateFile())) { backups().resolve(it.kept) } } ?: emptySet()

	/** Updates every mod that has a newer stable build for this game version, then fetches newly required dependencies. */
	fun updateAll(progress: (String) -> Unit): Int {
		progress(tr("Ищу обновления модов", "Looking for mod updates"))
		val mods = list().filter { !it.isAether }
		val updates = Modrinth.updates(mods.map { it.file }, mc)
		val before = modNames()
		val swaps = mutableListOf<Swap>()
		val displaced = mutableListOf<Swap>()
		try {
			for (mod in mods) {
				val version = updates[mod.file] ?: continue
				progress(tr("Обновляю ${mod.name} до ${version.number}", "Updating ${mod.name} to ${version.number}"))
				replace(mod, version, progress)?.let(swaps::add)
			}
			if (swaps.isNotEmpty()) installDependencies(displaced, progress)
		} finally {
			// also when it was cancelled or broke off halfway, which is when undoing it matters most; an interrupted thread
			// can't write files until the interruption is set aside
			val interrupted = Thread.interrupted()
			if (swaps.isNotEmpty()) {
				val fresh = swaps.map { it.now }.toSet()
				// a build this very update had put in is not one to go back to
				val update = Update(swaps, (modNames() - before - fresh).toList(), displaced.filter { it.was.removeSuffix(".disabled") !in fresh })
				Files.writeString(updateFile(), gson.toJson(update))
			}
			if (interrupted) Thread.currentThread().interrupt()
		}
		return swaps.size
	}

	/** Puts back the mods as they were before the last "update all". Returns how many came back. */
	fun rollBack(): Int {
		val update = lastUpdate() ?: return 0
		val current = list()
		fun away(match: (Mod) -> Boolean) = current.filter { it.file.exists() && match(it) }.forEach { backup(it.file) }
		away { it.file.name.removeSuffix(".disabled") in update.added }
		for (old in update.displaced) {
			val kept = backups().resolve(old.kept)
			val target = mods().resolve(old.was)
			if (kept.exists() && !target.exists()) kept.moveTo(target)
		}
		var back = 0
		for (swap in update.swaps) {
			val kept = backups().resolve(swap.kept)
			if (!kept.exists()) continue
			// by id too: the mod may have been given yet another build since
			away { swap.id != null && it.id == swap.id || it.file.name.removeSuffix(".disabled") == swap.now }
			val target = mods().resolve(swap.was)
			if (target.exists()) backup(target)
			kept.moveTo(target)
			back++
		}
		Files.deleteIfExists(updateFile())
		return back
	}

	/** The mod files' names, switched off or not. */
	private fun modNames(): Set<String> = mods().listDirectoryEntries().map { it.name.removeSuffix(".disabled") }.filter { it.endsWith(".jar") }.toSet()

	/** Adds a mod from a file; the same mod in another build goes to the backup. */
	fun addMod(file: Path): Mod {
		val mod = readMod(file)
		if (mod.id == null) throw IOException(tr("${file.name}: это не мод Fabric", "${file.name} isn't a Fabric mod"))
		if (mod.isAether) throw IOException(tr("Клиент обновляется вместе с лаунчером", "The client is updated with the launcher"))
		if (file.toAbsolutePath().parent == mods().toAbsolutePath()) return mod
		val name = named(file, ".jar")
		val fresh = incoming().resolve(name)
		Files.copy(file, fresh, StandardCopyOption.REPLACE_EXISTING)
		// of two builds the newest file wins, and this one has just been chosen
		Files.setLastModifiedTime(fresh, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()))
		list().filter { it.id == mod.id || it.file.name.removeSuffix(".disabled") == name }.forEach { backup(it.file) }
		fresh.moveTo(mods().resolve(name))
		return mod
	}

	/** The file's name with the extension the game looks for: it passes over "Mod.JAR". */
	private fun named(file: Path, extension: String) =
		(if (file.name.endsWith(extension, ignoreCase = true)) file.name.dropLast(extension.length) else file.name) + extension

	/** When two jars carry the same mod (an old and a freshly downloaded build), keeps the newest file. Returns what went to the backup. */
	private fun dedupe(): List<Swap> {
		val displaced = mutableListOf<Swap>()
		val newest = HashMap<String, Mod>()
		for (mod in list()) {
			val id = mod.id ?: continue
			val other = newest[id]
			if (other == null) {
				newest[id] = mod
				continue
			}
			val newer = mod.file.getLastModifiedTime() > other.file.getLastModifiedTime()
			val (stays, goes) = if (newer) mod to other else other to mod
			displaced += Swap(id, goes.file.name, backups().relativize(backup(goes.file)).toString(), stays.file.name)
			newest[id] = stays
		}
		return displaced
	}

	// ---- resource packs (the list of switched-on packs is the game's own, in options.txt)

	private fun enabledPacks(): MutableList<String> = runCatching {
		game().resolve("options.txt").readLines().filter { it.startsWith("resourcePacks:") }
			.flatMap { line -> JsonParser.parseString(line.removePrefix("resourcePacks:")).asJsonArray.map { it.asString } }
	}.getOrDefault(emptyList()).toMutableList()

	private fun writeEnabledPacks(ids: List<String>) {
		val packs = JsonArray().apply {
			if ("vanilla" !in ids) add("vanilla")
			ids.forEach(::add)
		}
		setOptions(game().resolve("options.txt"), mapOf("resourcePacks" to packs.toString()))
	}

	fun packs(): List<Pack> {
		val on = enabledPacks()
		val files = runCatching { packsDir().listDirectoryEntries().sorted() }.getOrDefault(emptyList())
			.filter { it.name.endsWith(".zip") || it.resolve("pack.mcmeta").isRegularFile() }
			.map { Pack("file/${it.name}", it.name.removeSuffix(".zip"), it, "file/${it.name}" in on) }
		return listOf(Pack(BUILTIN_PACK, "Aether PvP", null, BUILTIN_PACK in on)) + files
	}

	/** Switches a pack on (it goes on top of the others) or off. */
	fun togglePack(pack: Pack) {
		val on = enabledPacks()
		if (!on.remove(pack.id)) on.add(pack.id)
		writeEnabledPacks(on)
	}

	fun addShader(file: Path) {
		shadersDir().createDirectories()
		Files.copy(file, shadersDir().resolve(named(file, ".zip")), StandardCopyOption.REPLACE_EXISTING)
	}

	fun addPack(file: Path) {
		packsDir().createDirectories()
		Files.copy(file, packsDir().resolve(named(file, ".zip")), StandardCopyOption.REPLACE_EXISTING)
	}

	/** Takes a pack out of the game: switched off, and the file moved to "aether-backup". */
	fun removePack(pack: Pack) {
		val on = enabledPacks()
		if (on.remove(pack.id)) writeEnabledPacks(on)
		pack.file?.let(::backup)
	}

	fun installPack(project: String, progress: (String) -> Unit): Boolean {
		packsDir().createDirectories()
		return Modrinth.install(project, mc, "minecraft", packsDir(), HashSet(), false, progress)
	}

	// ---- shaders (switched on in the game itself, by the Iris mod)

	fun shaders(): List<Path> = runCatching {
		shadersDir().listDirectoryEntries().filter { it.name.endsWith(".zip") || it.resolve("shaders").isDirectory() }.sorted()
	}.getOrDefault(emptyList())

	fun installShader(project: String, progress: (String) -> Unit): Boolean {
		shadersDir().createDirectories()
		return Modrinth.install(project, mc, "iris", shadersDir(), HashSet(), false, progress)
	}

	// ---- worlds

	fun worlds(): List<World> = runCatching {
		game().resolve("saves").listDirectoryEntries().filter { it.resolve("level.dat").isRegularFile() }.map { dir ->
			val size = dir.walk().filter { it.isRegularFile() }.sumOf { it.fileSize() }
			World(dir.name, dir.resolve("level.dat").getLastModifiedTime().toMillis(), size shr 20)
		}.sortedByDescending { it.changed }
	}.getOrDefault(emptyList())

	/** Moves a shader pack or a world to "aether-backup" in the game folder. */
	fun putAway(file: Path) = backup(file)

	private fun backups(): Path = game().resolve("aether-backup")

	/** Where new files wait until their place is free. */
	private fun incoming(): Path = backups().resolve("incoming").createDirectories()

	/** Moves a file or folder to today's backup and returns where it is now; nothing already kept there is overwritten. */
	private fun backup(file: Path): Path {
		val dir = backups().resolve(LocalDate.now().toString()).createDirectories()
		val name = file.name.removeSuffix(".disabled")
		val kept = generateSequence(1) { it + 1 }.map { dir.resolve(if (it == 1) name else "$name.$it") }.first { !it.exists() }
		return Files.move(file, kept)
	}

	companion object {
		private val gson = GsonBuilder().setPrettyPrinting().create()

		const val BUILTIN_PACK = "aether:aether_pvp"

		/** Mods that take work off the main thread or cut memory use (Modrinth slug -> Fabric mod id). */
		val PERFORMANCE = linkedMapOf(
			"fabric-api" to "fabric-api",
			// chunk meshes are built on worker threads
			"sodium" to "sodium",
			"lithium" to "lithium",
			// less memory
			"ferrite-core" to "ferritecore",
			// visibility checks on a separate thread
			"entityculling" to "entityculling",
			"immediatelyfast" to "immediatelyfast",
		)

		/**
		 * Short, even garbage-collection pauses instead of rare long ones; memory is claimed at start so the game doesn't
		 * stutter while growing into it; mods can't force a full collection in the middle of a fight.
		 */
		const val DEFAULT_JVM = "-XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=50 -XX:+UnlockExperimentalVMOptions -XX:G1NewSizePercent=20 -XX:G1ReservePercent=20 -XX:G1HeapRegionSize=16M -XX:+AlwaysPreTouch -XX:+DisableExplicitGC"

		private val SHARED_FILES = listOf("options.txt", "servers.dat", "optionsshaders.txt")

		/** The launcher's own folder: AetherLauncher in the user's profile. */
		fun home(): Path = Path.of(System.getProperty("user.home"), "AetherLauncher")

		/** The profiles besides the main one. */
		fun profiles(): List<String> = runCatching {
			home().resolve("instances").listDirectoryEntries().filter { it.isDirectory() }.map { it.name }.sorted()
		}.getOrDefault(emptyList())

		/** Takes a profile away: its folder is moved to "instances-removed", nothing is deleted. Returns the folder's new name. */
		fun removeProfile(name: String): String {
			return putAside(home().resolve("instances").resolve(name), name).name
		}

		/** Moves a game folder to the removed ones, from where it can be brought back as a profile of that name. */
		fun putAside(folder: Path, name: String): Path =
			folder.moveTo(home().resolve("instances-removed").createDirectories().resolve(name + "-" + LocalDateTime.now().format(REMOVED_AT)))

		/** A profile that was taken away: its folder in "instances-removed", its name and when that was. */
		data class Removed(val folder: Path, val name: String, val at: LocalDateTime)

		private val REMOVED = Regex("(.+)-(\\d{4}-\\d\\d-\\d\\d_\\d\\d-\\d\\d-\\d\\d)")
		private val REMOVED_AT = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")

		/** The profiles taken away, the last one first. */
		fun removed(): List<Removed> = runCatching {
			home().resolve("instances-removed").listDirectoryEntries().filter { it.isDirectory() }.mapNotNull { folder ->
				val (name, at) = REMOVED.matchEntire(folder.name)?.destructured ?: return@mapNotNull null
				runCatching { Removed(folder, name, LocalDateTime.parse(at, REMOVED_AT)) }.getOrNull()
			}.sortedByDescending { it.at }
		}.getOrDefault(emptyList())

		/** Brings a removed profile back, under a new name if its own is taken. Returns the name. */
		fun restoreProfile(removed: Removed): String {
			val taken = profiles().map { it.lowercase() }
			val name = generateSequence(1) { it + 1 }.map { if (it == 1) removed.name else "${removed.name} ($it)" }.first { it.lowercase() !in taken }
			removed.folder.moveTo(home().resolve("instances").createDirectories().resolve(name))
			return name
		}

		/** What a file dropped on the launcher is, by what is inside it. */
		enum class Kind { Mod, Pack, Shader, Profile, Everything }

		fun kindOf(file: Path): Kind? = runCatching {
			ZipFile(file.toFile()).use { zip ->
				when {
					file.name.endsWith(".jar", ignoreCase = true) -> Kind.Mod
					zip.getEntry("launcher.json") != null && zip.getEntry("profiles/0/manifest.json") != null -> Kind.Everything
					zip.getEntry("manifest.json") != null && zip.stream().anyMatch { it.name.startsWith("files/") } -> Kind.Profile
					zip.stream().anyMatch { it.name.startsWith("shaders/") } -> Kind.Shader
					zip.getEntry("pack.mcmeta") != null -> Kind.Pack
					else -> null
				}
			}
		}.getOrNull()

		/** Gives a profile another name: its folder is renamed. */
		fun renameProfile(from: String, to: String) {
			home().resolve("instances").resolve(from).moveTo(home().resolve("instances").resolve(to))
		}

		/** Deletes a folder with everything in it. A link or a junction goes itself, and what it points to stays. */
		fun deleteTree(dir: Path) {
			if (!dir.exists()) return
			Files.walkFileTree(dir, object : SimpleFileVisitor<Path>() {
				override fun preVisitDirectory(folder: Path, attrs: BasicFileAttributes): FileVisitResult {
					// Java calls a junction a folder, and only this gives it away
					if (!attrs.isOther) return FileVisitResult.CONTINUE
					Files.delete(folder)
					return FileVisitResult.SKIP_SUBTREE
				}

				override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
					Files.delete(file)
					return FileVisitResult.CONTINUE
				}

				override fun postVisitDirectory(folder: Path, e: IOException?): FileVisitResult {
					if (e != null) throw e
					Files.delete(folder)
					return FileVisitResult.CONTINUE
				}
			})
		}

		/** Every screenshot of every profile, newest first. */
		fun screenshots(): List<Path> {
			val folders = listOf(home().resolve("versions").resolve("1.21.11")) + profiles().map { home().resolve("instances").resolve(it) }
			return folders.flatMap { runCatching { it.resolve("screenshots").listDirectoryEntries("*.png") }.getOrDefault(emptyList()) }
				.sortedByDescending { it.toFile().lastModified() }
		}

		/** Sets lines of the game's options.txt, adding the ones that aren't there. */
		fun setOptions(options: Path, values: Map<String, String>) {
			val left = LinkedHashMap(values)
			val lines = (if (options.isRegularFile()) options.readLines() else emptyList()).map { line ->
				val colon = line.indexOf(':')
				val value = if (colon < 0) null else left.remove(line.substring(0, colon))
				if (value == null) line else line.substring(0, colon + 1) + value
			}
			options.writeLines(lines + left.map { (key, value) -> "$key:$value" })
		}

		fun totalMemoryMb(): Long = (ManagementFactory.getOperatingSystemMXBean() as OperatingSystemMXBean).totalMemorySize shr 20

		fun defaultMemoryMb(): Long = (totalMemoryMb() / 4 / 512 * 512).coerceIn(2048, 6144)

		fun toggle(mod: Mod) {
			val name = mod.file.name
			mod.file.moveTo(mod.file.resolveSibling(if (mod.enabled) "$name.disabled" else name.removeSuffix(".disabled")))
		}

		private fun copyTree(from: Path, to: Path) {
			if (!from.isDirectory()) return
			from.walk(kotlin.io.path.PathWalkOption.INCLUDE_DIRECTORIES).forEach { path ->
				val target = to.resolve(from.relativize(path).toString())
				if (path.isDirectory()) target.createDirectories() else Files.copy(path, target, StandardCopyOption.REPLACE_EXISTING)
			}
		}

		private fun copyFiles(from: Path, to: Path, names: List<String>) {
			names.filter { from.resolve(it).isRegularFile() }.forEach { Files.copy(from.resolve(it), to.resolve(it), StandardCopyOption.REPLACE_EXISTING) }
		}
	}
}
