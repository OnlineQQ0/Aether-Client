@file:OptIn(kotlin.io.path.ExperimentalPathApi::class)

package dev.aether.launcher

import com.google.gson.JsonArray
import com.google.gson.JsonParser
import com.sun.management.OperatingSystemMXBean
import java.io.IOException
import java.lang.management.ManagementFactory
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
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

	/** Looks up every installed mod on Modrinth and installs the required dependencies that are missing. */
	fun installDependencies(progress: (String) -> Unit): Int {
		progress(tr("Проверяю зависимости модов", "Checking mod dependencies"))
		val missing = Modrinth.missingDependencies(list().filter { it.enabled }.map { it.file })
		val seen = HashSet<String>()
		val added = missing.count { Modrinth.install(it, mc, "fabric", mods(), seen, false, progress) }
		dedupe()
		return added
	}

	/**
	 * Swaps a mod's file for another build. The old file is not deleted: it goes to "aether-backup" in the game folder,
	 * so a bad update can be put back by hand. A switched-off mod stays switched off. Settings aren't touched.
	 */
	fun replace(old: Mod, version: Modrinth.Version, progress: (String) -> Unit) {
		if (Modrinth.sha1(old.file).equals(version.sha1, ignoreCase = true)) return
		val fresh = Modrinth.download(version, mods(), progress)
		if (fresh != old.file) backup(old.file)
		if (!old.enabled) Files.move(fresh, fresh.resolveSibling(fresh.name + ".disabled"), StandardCopyOption.REPLACE_EXISTING)
	}

	/** Updates every mod that has a newer stable build for this game version, then fetches newly required dependencies. */
	fun updateAll(progress: (String) -> Unit): Int {
		progress(tr("Ищу обновления модов", "Looking for mod updates"))
		val mods = list().filter { !it.isAether }
		val updates = Modrinth.updates(mods.map { it.file }, mc)
		var done = 0
		for (mod in mods) {
			val version = updates[mod.file] ?: continue
			progress(tr("Обновляю ${mod.name} до ${version.number}", "Updating ${mod.name} to ${version.number}"))
			replace(mod, version, progress)
			done++
		}
		if (done > 0) installDependencies(progress)
		return done
	}

	/** When two jars carry the same mod (an old and a freshly downloaded build), keeps the newest file. */
	private fun dedupe() {
		val newest = HashMap<String, Mod>()
		for (mod in list()) {
			val id = mod.id ?: continue
			val other = newest[id]
			if (other == null) {
				newest[id] = mod
				continue
			}
			val newer = mod.file.getLastModifiedTime() > other.file.getLastModifiedTime()
			backup(if (newer) other.file else mod.file)
			if (newer) newest[id] = mod
		}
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

	fun addPack(file: Path) {
		packsDir().createDirectories()
		Files.copy(file, packsDir().resolve(file.name), StandardCopyOption.REPLACE_EXISTING)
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

	private fun backup(file: Path) {
		val dir = game().resolve("aether-backup").resolve(LocalDate.now().toString()).createDirectories()
		Files.move(file, dir.resolve(file.name.replace(".disabled", "")), StandardCopyOption.REPLACE_EXISTING)
	}

	companion object {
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

		/** Takes a profile away: its folder is moved to "instances-removed", nothing is deleted. */
		fun removeProfile(name: String) {
			val dir = home().resolve("instances-removed").createDirectories()
			home().resolve("instances").resolve(name).moveTo(dir.resolve(name + "-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"))))
		}

		/** Gives a profile another name: its folder is renamed. */
		fun renameProfile(from: String, to: String) {
			home().resolve("instances").resolve(from).moveTo(home().resolve("instances").resolve(to))
		}

		fun deleteTree(dir: Path) {
			if (!dir.exists()) return
			dir.walk(kotlin.io.path.PathWalkOption.INCLUDE_DIRECTORIES).sortedDescending().forEach(Files::delete)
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
