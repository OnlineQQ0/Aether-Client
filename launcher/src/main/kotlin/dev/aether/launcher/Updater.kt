package dev.aether.launcher

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * Updates from the repository's GitHub releases. Every release carries `update.json` (version, the launcher jar's
 * address, size and sha256) and `update.json.sig`, an Ed25519 signature made with a key that never leaves the
 * maintainer's computer. Nothing is installed unless the signature matches the public key built in here and the jar
 * matches the signed checksum, so a compromised download or a hijacked account can't push code to players.
 *
 * The client mod is bundled in the launcher jar, so a new jar updates both; the launcher puts the client into the game
 * on the next start. A running jar can't be replaced on Windows, so a small hidden PowerShell waits for this process to
 * end, swaps the file and starts the launcher again.
 */
object Updater {
	private const val LATEST = "https://github.com/OnlineQQ0/Aether-Client/releases/latest/download/"
	private const val PUBLIC_KEY = "MCowBQYDK2VwAyEAH4l8f5bd0TdCEb+j4jDbzPcuyDYaqWyjcFl0IGMX1Ro="

	data class Release(val version: String, val jarUrl: String, val sha256: String, val size: Long, val runtime: String, val page: String)

	/** This launcher's version, from its jar; null when running from the build folder, where there's nothing to update. */
	val current: String? = Updater::class.java.`package`?.implementationVersion

	/** The version of the client mod bundled in this launcher, from its `fabric.mod.json`. */
	val client: String? by lazy {
		val jar = Updater::class.java.getResourceAsStream("/client/aether-client-1.21.11.jar") ?: return@lazy null
		java.util.zip.ZipInputStream(jar).use { zip ->
			generateSequence { zip.nextEntry }.firstOrNull { it.name == "fabric.mod.json" } ?: return@lazy null
			JsonParser.parseString(String(zip.readAllBytes(), Charsets.UTF_8)).asJsonObject.get("version")?.asString
		}
	}

	/** The jar the app runs from, or null outside a packaged app (`app/aether-launcher.jar` next to the exe). */
	private val appJar: Path? = System.getProperty("jpackage.app-path")?.let { Path.of(it).parent.resolve("app").resolve("aether-launcher.jar") }
		?.takeIf { Files.isRegularFile(it) }

	val canUpdate get() = current != null && appJar != null

	/** The newest signed release if it's newer than this launcher. */
	fun check(): Release? {
		val now = current ?: return null
		val manifest = Modrinth.bytes(LATEST + "update.json")
		val signature = String(Modrinth.bytes(LATEST + "update.json.sig"), Charsets.US_ASCII).trim()
		if (!verify(manifest, signature)) throw IOException(tr("подпись обновления не сходится", "the update's signature doesn't match"))
		val json = JsonParser.parseString(String(manifest, Charsets.UTF_8)).asJsonObject
		val release = parse(json)
		return release.takeIf { newer(it.version, now) }
	}

	private fun parse(json: JsonObject): Release {
		val jar = json.getAsJsonObject("jar")
		return Release(
			json.get("version").asString, jar.get("url").asString, jar.get("sha256").asString.lowercase(), jar.get("size").asLong,
			json.get("runtime")?.asString ?: "0", json.get("page")?.asString ?: "https://github.com/OnlineQQ0/Aether-Client/releases/latest",
		)
	}

	/** Whether the Java this launcher runs on is recent enough for the release; otherwise only the installer can update. */
	fun runtimeFits(release: Release) = !newer(release.runtime, Runtime.version().toString().substringBefore('+'))

	/** Downloads and checks the new jar, then restarts into it. Returns only if something went wrong. */
	fun install(release: Release, progress: (String) -> Unit) {
		val target = appJar ?: throw IOException(tr("обновлять можно только установленный лаунчер", "only an installed launcher can be updated"))
		progress(tr("Скачиваю обновление ${release.version}", "Downloading update ${release.version}"))
		val jar = Modrinth.bytes(release.jarUrl)
		if (jar.size.toLong() != release.size || sha256(jar) != release.sha256) throw IOException(tr("файл обновления повреждён", "the update file is corrupted"))
		val staged = target.resolveSibling("aether-launcher.jar.new")
		Files.write(staged, jar)
		val exe = target.parent.parent.resolve("Aether Launcher.exe")
		val pid = ProcessHandle.current().pid()
		// waits for this launcher to end, swaps the jar in and starts it again
		val script = "Wait-Process -Id $pid -ErrorAction SilentlyContinue; " +
			"Move-Item -LiteralPath '${staged.ps()}' -Destination '${target.ps()}' -Force; " +
			"Start-Process -FilePath '${exe.ps()}'"
		ProcessBuilder("powershell", "-NoProfile", "-WindowStyle", "Hidden", "-Command", script)
			.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
		progress(tr("Перезапускаю лаунчер", "Restarting the launcher"))
		kotlin.system.exitProcess(0)
	}

	private fun Path.ps() = toString().replace("'", "''")

	private fun verify(data: ByteArray, signature: String): Boolean {
		val key = KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(PUBLIC_KEY)))
		val verifier = Signature.getInstance("Ed25519")
		verifier.initVerify(key)
		verifier.update(data)
		return try {
			verifier.verify(Base64.getDecoder().decode(signature))
		} catch (e: IllegalArgumentException) {
			false
		}
	}

	private fun sha256(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }

	/** a > b for dotted versions: 2.13.0 > 2.12.9, 21.0.13.1 > 21.0.13. */
	fun newer(a: String, b: String): Boolean {
		val x = a.split('.').map { it.toIntOrNull() ?: 0 }
		val y = b.split('.').map { it.toIntOrNull() ?: 0 }
		for (i in 0 until maxOf(x.size, y.size)) {
			val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
			if (d != 0) return d > 0
		}
		return false
	}
}
