package dev.aether.launcher

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createDirectories
import kotlin.io.path.isRegularFile
import kotlin.io.path.name

/**
 * The launcher's own way to start Minecraft, with no other launcher involved: fetches the game (client, libraries,
 * assets) from Mojang and Fabric from its own servers, builds the command line the way the version files describe, and
 * starts Java. The game starts not signed in; signing in to Microsoft happens in the game (In-Game Account Switcher).
 */
class Game(private val mc: String, private val loader: String, private val home: Path, var gameDir: Path) {
	/** How the player wants the game started. profile: where to write a performance recording of this session, or null. */
	data class Options(
		val nick: String, val memoryMb: Long, val jvmArgs: String, val width: String, val height: String,
		val fullscreen: Boolean, val priority: Boolean, val profile: Path?, val world: String?,
		/** The launcher profile, empty for the main one: the game window is named after it. */
		val instance: String = "",
	)

	/**
	 * ffmpeg for Instant Replay, fetched only once a game has asked for it: 120 MB nobody else needs. Only ffmpeg.exe and
	 * its licence are kept from the archive.
	 */
	private fun ffmpeg(progress: (String) -> Unit) {
		val request = gameDir.resolve(FFMPEG_REQUEST)
		if (!request.isRegularFile()) return
		val folder = home.resolve("tools").resolve("ffmpeg").createDirectories()
		if (!folder.resolve("ffmpeg.exe").isRegularFile()) {
			progress(tr("Скачиваю ffmpeg для повтора", "Downloading ffmpeg for replays"))
			val zip = Modrinth.steadily(FFMPEG_URL)
			val sum = java.security.MessageDigest.getInstance("SHA-256").digest(zip).joinToString("") { "%02x".format(it) }
			if (sum != FFMPEG_SHA256) throw IOException(tr("ffmpeg повреждён при загрузке", "ffmpeg got corrupted while downloading"))
			java.util.zip.ZipInputStream(zip.inputStream()).use { entries ->
				generateSequence { entries.nextEntry }.forEach { entry ->
					val name = entry.name.substringAfterLast('/')
					if (entry.name.endsWith("/bin/ffmpeg.exe") || entry.name.count { it == '/' } == 1 && name == "LICENSE") {
						// through a temporary name: a half-written ffmpeg.exe would look installed next time
						val part = folder.resolve("$name.part")
						Files.copy(entries, part, StandardCopyOption.REPLACE_EXISTING)
						Files.move(part, folder.resolve(name), StandardCopyOption.REPLACE_EXISTING)
					}
				}
			}
		}
		Files.deleteIfExists(request)
	}

	/** Everything needed to start: verified to be on disk. missing: what the game has to do without this time. */
	class Ready(val vanilla: JsonObject, val fabric: JsonObject, val classpath: List<Path>, val natives: Path, val assetIndex: String, val missing: String?)

	fun prepare(progress: (String) -> Unit): Ready {
		val meta = home.resolve("meta").createDirectories()
		val libraries = home.resolve("libraries")
		val assets = home.resolve("assets")
		val prism = Prism.dataDir

		progress(tr("Проверяю файлы игры", "Checking game files"))
		val vanillaFile = meta.resolve("$mc.json")
		if (!vanillaFile.isRegularFile()) {
			val manifest = JsonParser.parseString(String(Modrinth.bytes(MANIFEST), Charsets.UTF_8)).asJsonObject
			val entry = manifest.getAsJsonArray("versions").map { it.asJsonObject }.lastOrNull { it.get("id").asString == mc }
				?: throw IOException(tr("Mojang не знает версию $mc", "Mojang doesn't know version $mc"))
			fetch(entry.text("url")!!, vanillaFile, entry.text("sha1"))
		}
		val fabricFile = meta.resolve("fabric-$mc-$loader.json")
		fetch("https://meta.fabricmc.net/v2/versions/loader/$mc/$loader/profile/json", fabricFile, null)
		val vanilla = read(vanillaFile)
		val fabric = read(fabricFile)

		val clientInfo = vanilla.getAsJsonObject("downloads").getAsJsonObject("client")
		val client = home.resolve("client").resolve("$mc.jar")
		if (!client.isRegularFile()) progress(tr("Скачиваю игру $mc", "Downloading the game $mc"))
		fetch(clientInfo.text("url")!!, client, clientInfo.text("sha1"), prism.resolve("libraries/com/mojang/minecraft/$mc/minecraft-$mc-client.jar"))

		// libraries: Mojang's, then Fabric's (a newer copy of the same library replaces the older one)
		val classpath = LinkedHashMap<String, Path>()
		for (lib in vanilla.getAsJsonArray("libraries").map { it.asJsonObject }) {
			val name = lib.text("name")!!
			if (!allowed(lib, emptySet()) || name.endsWith("-arm64") || name.endsWith("-x86")) continue
			val artifact = lib.getAsJsonObject("downloads").getAsJsonObject("artifact")
			var path = artifact.text("path")!!
			var url = artifact.text("url")!!
			var sha1 = artifact.text("sha1")
			if (name.startsWith("org.lwjgl:lwjgl-freetype:") && name.endsWith(":natives-windows") && "-mojang-" !in name) {
				path = SAFE_FREETYPE_PATH
				url = "https://libraries.minecraft.net/$SAFE_FREETYPE_PATH"
				sha1 = SAFE_FREETYPE_SHA1
			}
			val file = libraries.resolve(path)
			if (!file.isRegularFile()) progress(tr("Библиотека ${file.name}", "Library ${file.name}"))
			fetch(url, file, sha1, prism.resolve("libraries").resolve(path))
			classpath[libraryKey(name)] = file
		}
		for (lib in fabric.getAsJsonArray("libraries").map { it.asJsonObject }) {
			val name = lib.text("name")!!
			val path = mavenPath(name)
			val file = libraries.resolve(path)
			if (!file.isRegularFile()) progress(tr("Библиотека ${file.name}", "Library ${file.name}"))
			fetch(lib.text("url") + path, file, lib.text("sha1"), prism.resolve("libraries").resolve(path))
			classpath[libraryKey(name)] = file
		}

		// assets: sounds, languages, default textures
		val indexInfo = vanilla.getAsJsonObject("assetIndex")
		val indexId = indexInfo.text("id")!!
		val indexFile = assets.resolve("indexes").resolve("$indexId.json")
		fetch(indexInfo.text("url")!!, indexFile, indexInfo.text("sha1"), prism.resolve("assets/indexes/$indexId.json"))
		val missing = read(indexFile).getAsJsonObject("objects").entrySet().map { it.value.asJsonObject.get("hash").asString }
			.filter { !assets.resolve("objects").resolve(it.take(2)).resolve(it).isRegularFile() }
		if (missing.isNotEmpty()) {
			val done = AtomicInteger()
			val pool = Executors.newFixedThreadPool(8)
			try {
				missing.map { hash ->
					pool.submit {
						val relative = hash.take(2) + "/" + hash
						fetch("https://resources.download.minecraft.net/$relative", assets.resolve("objects").resolve(relative), hash, prism.resolve("assets/objects").resolve(relative))
						val n = done.incrementAndGet()
						if (n % 50 == 0 || n == missing.size) progress(tr("Ресурсы игры: $n из ${missing.size}", "Game assets: $n of ${missing.size}"))
					}
				}.forEach { it.get() }
			} finally {
				pool.shutdownNow()
			}
		}
		// only Instant Replay needs it, and it is asked for again on the next start: no reason to keep the game from starting
		val lacking = try {
			ffmpeg(progress)
			null
		} catch (e: IOException) {
			LauncherState.record(e)
			tr("Повтор пока не пишется: ffmpeg не скачался", "No replays for now: ffmpeg didn't download")
		}
		val natives = home.resolve("natives").resolve(mc).createDirectories()
		return Ready(vanilla, fabric, classpath.values.plusElement(client), natives, indexId, lacking)
	}

	/** The full command line. Java is the one the launcher itself runs on. */
	fun command(ready: Ready, options: Options): List<String> {
		val sized = options.width.isNotEmpty() && !options.fullscreen
		val features = if (sized) setOf("has_custom_resolution") else emptySet()
		val values = linkedMapOf(
			"auth_player_name" to options.nick,
			"auth_uuid" to UUID.nameUUIDFromBytes("OfflinePlayer:${options.nick}".toByteArray(Charsets.UTF_8)).toString().replace("-", ""),
			// not signed in: the sign-in is done in the game
			"auth_access_token" to "0",
			"auth_xuid" to "0",
			"clientid" to "0",
			"user_type" to "legacy",
			"version_name" to "Aether-$mc",
			"version_type" to "Aether Client",
			"game_directory" to gameDir.toString(),
			"assets_root" to home.resolve("assets").toString(),
			"assets_index_name" to ready.assetIndex,
			"natives_directory" to ready.natives.toString(),
			"launcher_name" to "AetherLauncher",
			"launcher_version" to "2.0",
			"classpath" to ready.classpath.joinToString(";"),
			"resolution_width" to options.width,
			"resolution_height" to options.height,
		)
		return buildList {
			add(javaw().toString())
			add("-Xms${minOf(1024, options.memoryMb)}m")
			add("-Xmx${options.memoryMb}m")
			// what the console tab reads
			add("-Dstdout.encoding=UTF-8")
			add("-Dstderr.encoding=UTF-8")
			// Java's built-in profiler: samples what every thread is doing, costs about a percent of speed
			options.profile?.let { add("-XX:StartFlightRecording=filename=$it,settings=profile,dumponexit=true,disk=true,maxsize=600M") }
			// a world to enter is passed to the client, which opens it once the main menu is up (see QuickWorld in the mod);
			// the game's own --quickPlaySingleplayer starts the world too early and Xaero's minimap crashes it
			options.world?.let { add("-Daether.world=$it") }
			if (options.instance.isNotEmpty()) add("-Daether.instance=${options.instance}")
			options.jvmArgs.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.forEach(::add)
			arguments(ready.vanilla, "jvm", features, values)
			arguments(ready.fabric, "jvm", features, values)
			add(ready.fabric.get("mainClass").asString)
			arguments(ready.vanilla, "game", features, values)
			arguments(ready.fabric, "game", features, values)
			if (options.fullscreen) add("--fullscreen")
		}
	}

	/** Starts the game. Its output (the log, and anything Java itself says) comes through the returned process. */
	fun start(ready: Ready, options: Options, keepOutput: Boolean): Process {
		gameDir.createDirectories()
		trueFullscreen()
		val builder = ProcessBuilder(command(ready, options)).directory(gameDir.toFile()).redirectErrorStream(true)
		if (!keepOutput) builder.redirectOutput(ProcessBuilder.Redirect.DISCARD)
		val game = builder.start()
		if (options.priority) {
			// Windows gives the game CPU time ahead of background programs. Java has no call for this.
			runCatching {
				ProcessBuilder("powershell", "-NoProfile", "-WindowStyle", "Hidden", "-Command", "(Get-Process -Id ${game.pid()}).PriorityClass = 'AboveNormal'")
					.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
			}
		}
		return game
	}

	private companion object {
		const val MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"

		/**
		 * FreeType 2.15.0 as Mojang built it for 26.3. Older FreeType lets a font in a server's resource pack write past
		 * its buffer and run code (minecraft2shell). Mojang fixed only 26.3's metadata; older versions keep a vulnerable
		 * build, so the native library is swapped here. Same layout inside the jar, so LWJGL 3.3.x loads it unchanged.
		 */
		const val SAFE_FREETYPE_PATH = "org/lwjgl/lwjgl-freetype/3.4.3-mojang-2.15.0/lwjgl-freetype-3.4.3-mojang-2.15.0-natives-windows.jar"
		const val SAFE_FREETYPE_SHA1 = "f85d0f5acaa594f9e93d657f8feff85d6a427b6a"

		const val COMPAT_LAYERS = "HKCU\\Software\\Microsoft\\Windows NT\\CurrentVersion\\AppCompatFlags\\Layers"
		const val NO_FULLSCREEN_OPTIMISATION = "DISABLEDXMAXIMIZEDWINDOWEDMODE"

		fun javaw(): Path = Path.of(System.getProperty("java.home"), "bin", "javaw.exe")

		fun JsonObject.text(key: String): String? = if (has(key) && !get(key).isJsonNull) get(key).asString else null

		fun read(file: Path): JsonObject = JsonParser.parseString(Files.readString(file)).asJsonObject

		/**
		 * Makes sure a file is in place. A file that is already there is trusted. Otherwise a copy another launcher already
		 * has on this computer is reused when its checksum matches (saves hundreds of megabytes), else it is downloaded and
		 * checked.
		 */
		fun fetch(url: String, target: Path, sha1: String?, cached: Path? = null) {
			if (target.isRegularFile() && Files.size(target) > 0) return
			target.parent.createDirectories()
			if (cached != null && sha1 != null && cached.isRegularFile() && Modrinth.sha1(cached).equals(sha1, ignoreCase = true)) {
				Files.copy(cached, target, StandardCopyOption.REPLACE_EXISTING)
				return
			}
			val part = Files.createTempFile(target.parent, "dl", ".part")
			try {
				Files.write(part, Modrinth.bytes(url))
				if (sha1 != null && !Modrinth.sha1(part).equals(sha1, ignoreCase = true)) throw IOException(tr("Файл повреждён при загрузке: ${target.name}", "File got corrupted while downloading: ${target.name}"))
				Files.move(part, target, StandardCopyOption.REPLACE_EXISTING)
			} finally {
				Files.deleteIfExists(part)
			}
		}

		/** Instant Replay's encoder: a fixed FFmpeg build, checked by its published sha256. */
		const val FFMPEG_URL = "https://github.com/GyanD/codexffmpeg/releases/download/9.1/ffmpeg-9.1-essentials_build.zip"
		const val FFMPEG_SHA256 = "b9bbbb3acece000cbeec994f856649354e52c773807841e78908374b24d658fd"
		/** Left in the game folder by the client when Instant Replay is on and finds no ffmpeg. */
		const val FFMPEG_REQUEST = "aether-wants-ffmpeg"

		/** group:artifact:version[:classifier] -> group/artifact/version/artifact-version[-classifier].jar */
		fun mavenPath(name: String): String {
			val p = name.split(":")
			return p[0].replace('.', '/') + "/" + p[1] + "/" + p[2] + "/" + p[1] + "-" + p[2] + (if (p.size > 3) "-" + p[3] else "") + ".jar"
		}

		/** The same library in another version must replace, not join: group:artifact[:classifier]. */
		fun libraryKey(name: String): String {
			val p = name.split(":")
			return p[0] + ":" + p[1] + if (p.size > 3) ":" + p[3] else ""
		}

		/** Mojang's "rules": the last matching rule decides. Only Windows x64 and the given feature flags apply. */
		fun allowed(entry: JsonObject, features: Set<String>): Boolean {
			if (!entry.has("rules")) return true
			var allowed = false
			for (rule in entry.getAsJsonArray("rules").map { it.asJsonObject }) {
				var match = true
				rule.getAsJsonObject("os")?.let { os ->
					if (os.has("name") && os.get("name").asString != "windows") match = false
					if (os.has("arch") && os.get("arch").asString !in setOf("x86_64", "amd64")) match = false
				}
				rule.getAsJsonObject("features")?.entrySet()?.forEach { (feature, wanted) -> if ((feature in features) != wanted.asBoolean) match = false }
				if (match) allowed = rule.get("action").asString == "allow"
			}
			return allowed
		}

		fun MutableList<String>.arguments(version: JsonObject, kind: String, features: Set<String>, values: Map<String, String>) {
			val list = version.getAsJsonObject("arguments")?.getAsJsonArray(kind) ?: return
			for (element in list) {
				val parts = when {
					element.isJsonPrimitive -> listOf(element.asString)
					!allowed(element.asJsonObject, features) -> emptyList()
					else -> element.asJsonObject.get("value").let { value -> if (value.isJsonArray) value.asJsonArray.map { it.asString } else listOf(value.asString) }
				}
				parts.forEach { part -> add(values.entries.fold(part) { text, (key, value) -> text.replace("\${$key}", value) }) }
			}
		}

		/**
		 * Windows shows a fullscreen game through the desktop compositor, much like a borderless window ("fullscreen
		 * optimisations"). The game's own Java is marked to opt out, so the game is either a window or truly fullscreen.
		 * Other flags already set for that file are kept.
		 */
		fun trueFullscreen() {
			val exe = javaw().toString()
			try {
				val query = ProcessBuilder("reg", "query", COMPAT_LAYERS, "/v", exe).redirectErrorStream(true).start()
				val found = String(query.inputStream.readAllBytes(), Charsets.UTF_8)
				val known = query.waitFor() == 0
				if (known && NO_FULLSCREEN_OPTIMISATION in found) return
				val old = Regex("REG_SZ\\s+(.+)").find(found)?.groupValues?.get(1)?.trim()
				val flags = if (known && old != null) "$old $NO_FULLSCREEN_OPTIMISATION" else "~ $NO_FULLSCREEN_OPTIMISATION"
				ProcessBuilder("reg", "add", COMPAT_LAYERS, "/v", exe, "/t", "REG_SZ", "/d", flags, "/f")
					.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor()
			} catch (e: IOException) {
				// without the mark the game still runs, only fullscreen stays the compositor's
			}
		}
	}
}
