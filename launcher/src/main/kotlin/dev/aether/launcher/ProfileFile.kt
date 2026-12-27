@file:OptIn(kotlin.io.path.ExperimentalPathApi::class)

package dev.aether.launcher

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.io.path.createDirectories
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.moveTo
import kotlin.io.path.name
import kotlin.io.path.outputStream
import kotlin.io.path.walk

/**
 * A profile as one file, to hand to a friend or take to another computer: the list of mods (the ones Modrinth knows go
 * in as links, the rest as files), the settings, resource and shader packs, and the server list. Worlds stay out: they
 * are large, and they are the player's own. The client itself is never packed: the launcher puts its own copy in.
 */
object ProfileFile {
	const val SUFFIX = ".aether-profile.zip"
	private val gson = GsonBuilder().setPrettyPrinting().create()
	private val folders = listOf("config", "resourcepacks", "shaderpacks")
	private val files = listOf("options.txt", "servers.dat", "optionsshaders.txt")
	/** Passwords, sign-ins and where the game last was, by the names of the files, because other mods keep theirs in config too (ViaFabricPlus: accounts.json). */
	internal val PRIVATE = Regex("login|account|session|token|credential|password", RegexOption.IGNORE_CASE)
	/** What the client writes down about the player's games: messages, places, pictures, the servers' prices. */
	val DIARY = listOf("aether/journal", "aether/answer", "aether/chests", "aether/prices")

	/**
	 * What came out of a file: the new profile's name and the settings it carried. unknown: jars inside the file that
	 * Modrinth does not know, left switched off; refused: links that did not point to Modrinth.
	 */
	data class Imported(val name: String, val settings: Map<String, String>, val unknown: Int, val refused: Int)

	fun export(installer: Installer, name: String, settings: Map<String, String>, target: Path, progress: (String) -> Unit) =
		ZipOutputStream(Files.newOutputStream(target)).use { zip ->
			writeProfile(zip, "", installer, name, settings, progress) { put ->
				for (folder in folders) {
					val from = installer.game().resolve(folder)
					if (!from.isDirectory()) continue
					progress(tr("Кладу в файл $folder", "Adding $folder"))
					for (file in from.walk().filter { it.isRegularFile() }) {
						val inside = from.relativize(file).toString().replace('\\', '/')
						// they and what happened in the game belong to this computer, not to a shared profile
						if (folder == "config" && (PRIVATE.containsMatchIn(file.name) || DIARY.any { inside.startsWith("$it/") })) continue
						put("$folder/$inside", file)
					}
				}
				files.map { installer.game().resolve(it) }.filter { it.isRegularFile() }.forEach { put(it.name, it) }
			}
		}

	/** One profile at a place inside the archive: its mods as links or files, whatever [others] puts in, and the manifest that lists it all. */
	internal fun writeProfile(
		zip: ZipOutputStream, at: String, installer: Installer, name: String, settings: Map<String, String>, progress: (String) -> Unit,
		others: ((String, Path) -> Unit) -> Unit,
	) {
		val jars = installer.list().filter { !it.isAether }.map { it.file }
		progress(tr("Ищу моды на Modrinth", "Looking up mods on Modrinth"))
		val links = Modrinth.links(jars)
		val mods = JsonArray()
		for (jar in jars) {
			val file = jar.name
			val mod = JsonObject().apply { addProperty("file", file) }
			val link = links[jar]
			if (link != null) {
				mod.addProperty("url", link.url)
				mod.addProperty("sha1", link.sha1)
			} else {
				progress(tr("Кладу в файл $file", "Adding $file"))
				zip.put("${at}files/mods/$file", jar)
			}
			mods.add(mod)
		}
		others { inside, file -> zip.put("${at}files/$inside", file) }
		val manifest = JsonObject().apply {
			addProperty("name", name)
			addProperty("minecraft", "1.21.11")
			add("settings", JsonObject().apply { settings.forEach(::addProperty) })
			add("mods", mods)
		}
		zip.putNextEntry(ZipEntry("${at}manifest.json"))
		zip.write(gson.toJson(manifest).toByteArray(Charsets.UTF_8))
		zip.closeEntry()
	}

	private fun ZipOutputStream.put(entry: String, file: Path) {
		putNextEntry(ZipEntry(entry))
		Files.copy(file, this)
		closeEntry()
	}

	/** Unpacks a profile file into a new profile next to the others; mods given as links are downloaded and checked. */
	fun importFrom(source: Path, taken: List<String>, progress: (String) -> Unit): Imported {
		val stage = unpack(source) { it == "manifest.json" || it.startsWith("files/") }
		return settle(stage, taken, progress).also { Installer.deleteTree(stage) }
	}

	/** Unpacks the wanted entries into a folder on the launcher's own drive, emptied first. */
	internal fun unpack(source: Path, wanted: (String) -> Boolean): Path {
		val stage = Installer.home().resolve("instances-import")
		Installer.deleteTree(stage)
		stage.createDirectories()
		ZipInputStream(Files.newInputStream(source).buffered()).use { zip ->
			while (true) {
				val entry = zip.nextEntry ?: break
				if (entry.isDirectory || !wanted(entry.name)) continue
				val out = stage.resolve(entry.name).normalize()
				// a name like ../../x would write outside the profile
				if (!out.startsWith(stage)) throw IOException(tr("В файле профиля неправильный путь: ${entry.name}", "The profile file has a bad path: ${entry.name}"))
				out.parent.createDirectories()
				out.outputStream().use { zip.transferTo(it) }
				if (Thread.interrupted()) throw InterruptedException()
			}
		}
		return stage
	}

	/**
	 * Makes a profile of an unpacked one: downloads the mods given as links and moves the folder to its place, next to
	 * the others unless [target] says where.
	 */
	internal fun settle(from: Path, taken: List<String>, progress: (String) -> Unit, target: Path? = null): Imported {
		val manifest = from.resolve("manifest.json")
		if (!manifest.isRegularFile()) throw IOException(tr("Это не файл профиля Aether: в нём нет manifest.json", "This isn't an Aether profile file: it has no manifest.json"))
		val found = JsonParser.parseString(Files.readString(manifest)).asJsonObject
		val stage = from.resolve("files")
		val modsDir = stage.resolve("mods").createDirectories()
		// jars that came inside the file: only those Modrinth knows by hash stay on, the rest wait for the player
		val packed = modsDir.listDirectoryEntries("*.jar")
		val known = if (packed.isEmpty()) emptyMap() else Modrinth.links(packed)
		val unknown = packed.filter { it !in known }
		unknown.forEach { it.moveTo(it.resolveSibling(it.name + ".disabled")) }

		val mods = found.getAsJsonArray("mods")
		var refused = 0
		mods.forEachIndexed { i, element ->
			val mod = element.asJsonObject
			if (!mod.has("url")) return@forEachIndexed
			val file = Path.of(mod.get("file").asString).name
			// the link and its hash both come from the file, so only Modrinth's own storage is trusted
			if (!mod.get("url").asString.startsWith("https://cdn.modrinth.com/") || !file.removeSuffix(".disabled").endsWith(".jar")) {
				refused++
				return@forEachIndexed
			}
			progress(tr("Скачиваю моды: ${i + 1} из ${mods.size()}", "Downloading mods: ${i + 1} of ${mods.size()}"))
			val data = Modrinth.bytes(mod.get("url").asString)
			if (!Modrinth.sha1(data).equals(mod.get("sha1").asString, ignoreCase = true)) throw IOException(tr("Скачанный $file не совпал с ожидаемым", "The downloaded $file doesn't match what was expected"))
			Files.write(modsDir.resolve(file), data)
		}

		val base = (if (found.has("name")) found.get("name").asString.replace(Regex("[\\\\/:*?\"<>|]"), "").trim().trimEnd('.', ' ') else "").ifEmpty { tr("Импорт", "Import") }
		var name = base
		var n = 2
		while (name in taken || name == "Основной" || name == "Main") name = "$base ${n++}"
		val place = target ?: Installer.home().resolve("instances").resolve(name)
		place.parent.createDirectories()
		stage.moveTo(place)
		val settings = found.getAsJsonObject("settings")?.entrySet()?.associate { it.key to it.value.asString } ?: emptyMap()
		return Imported(name, settings, unknown.size, refused)
	}
}
