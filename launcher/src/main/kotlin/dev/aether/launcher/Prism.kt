package dev.aether.launcher

import com.google.gson.JsonParser
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name

/** Prism Launcher's instances and accounts, read only: mods and settings can be carried over from an instance. */
object Prism {
	val dataDir: Path get() = Path.of(System.getenv("APPDATA"), "PrismLauncher")

	private val instancesDir: Path get() = dataDir.resolve("instances")

	/** Folder names of the user's instances, ours excluded. */
	fun instances(): List<String> = runCatching {
		Files.list(instancesDir).use { folders ->
			folders.filter { it.resolve("instance.cfg").isRegularFile() && !it.name.startsWith("Aether-") }.map { it.name }.toList()
		}
	}.getOrDefault(emptyList()).sortedWith(String.CASE_INSENSITIVE_ORDER)

	/** The game folder inside an instance. */
	fun gameDir(instance: String): Path {
		val root = instancesDir.resolve(instance)
		val dot = root.resolve(".minecraft")
		return if (dot.isDirectory()) dot else root.resolve("minecraft")
	}

	/** Nicknames of the accounts added in Prism, the active one first. Only the names are read. */
	fun accounts(): List<String> = runCatching {
		val accounts = JsonParser.parseString(Files.readString(dataDir.resolve("accounts.json"))).asJsonObject.getAsJsonArray("accounts")
		accounts.map { it.asJsonObject }
			.filter { it.has("profile") && it.getAsJsonObject("profile").has("name") }
			.sortedByDescending { it.has("active") && it.get("active").asBoolean }
			.map { it.getAsJsonObject("profile").get("name").asString }
	}.getOrDefault(emptyList())
}
