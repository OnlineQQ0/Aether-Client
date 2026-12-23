package dev.aether.launcher

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.HexFormat
import kotlin.io.path.exists
import kotlin.io.path.name

/** Modrinth: the catalog, project pages, installs with required dependencies, updates, and specific versions. */
object Modrinth {
	/** A line of the catalog. */
	data class Hit(val id: String, val slug: String, val title: String, val description: String, val author: String, val icon: String, val downloads: Long)

	/** A project page. kind is "mod", "resourcepack" or "shader". */
	data class Project(
		val id: String, val slug: String, val kind: String, val title: String, val description: String, val body: String,
		val icon: String, val downloads: Long, val followers: Long, val gallery: List<String>,
	)

	/** One published build. */
	data class Version(
		val project: String, val number: String, val date: String, val filename: String, val url: String,
		val sha512: String, val sha1: String, val requires: List<String>, val type: String,
	) {
		val stable: Boolean get() = type == "release"
	}

	/** Where Modrinth keeps a file, and the file's checksum. */
	data class Link(val url: String, val sha1: String)

	const val PAGE = 30
	private const val API = "https://api.modrinth.com/v2"
	private val http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(java.time.Duration.ofSeconds(15)).build()

	private fun request(url: String) = HttpRequest.newBuilder(URI.create(url)).header("User-Agent", "aether-launcher/1.0")

	fun bytes(url: String): ByteArray {
		// pictures on this computer (screenshots) come through the same cache as the ones from the site
		if (url.startsWith("file:")) return Files.readAllBytes(Path.of(URI.create(url)))
		val response = http.send(request(url).build(), HttpResponse.BodyHandlers.ofByteArray())
		if (response.statusCode() != 200) throw IOException("HTTP ${response.statusCode()}")
		return response.body()
	}

	/** A big download that gives up when nothing has arrived for half a minute; Java's own client would wait for ever. */
	fun steadily(url: String, patience: Long = 30_000): ByteArray {
		val part = Files.createTempFile("aether-download", ".part")
		try {
			val download = http.sendAsync(request(url).build(), HttpResponse.BodyHandlers.ofFile(part))
			try {
				var size = 0L
				var movedAt = System.currentTimeMillis()
				while (!download.isDone) {
					Thread.sleep(200)
					val now = Files.size(part)
					if (now != size) {
						size = now
						movedAt = System.currentTimeMillis()
					} else if (System.currentTimeMillis() - movedAt > patience) throw IOException(tr("загрузка остановилась", "the download stalled"))
				}
			} finally {
				download.cancel(true)
			}
			val response = try {
				download.get()
			} catch (e: java.util.concurrent.ExecutionException) {
				throw e.cause as? IOException ?: IOException(e.cause)
			}
			if (response.statusCode() != 200) throw IOException("HTTP ${response.statusCode()}")
			return Files.readAllBytes(part)
		} finally {
			// a cancelled download can hold the file for a moment longer
			runCatching { Files.deleteIfExists(part) }.onFailure { part.toFile().deleteOnExit() }
		}
	}

	private fun json(request: HttpRequest): JsonElement? {
		val response = http.send(request, HttpResponse.BodyHandlers.ofString())
		if (response.statusCode() == 404) return null
		if (response.statusCode() != 200) throw IOException(tr("Modrinth ответил ${response.statusCode()}", "Modrinth answered ${response.statusCode()}"))
		return JsonParser.parseString(response.body())
	}

	private fun get(url: String) = json(request(url).build())

	private fun post(url: String, body: JsonObject) =
		json(request(url).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build())

	private fun encode(text: String) = URLEncoder.encode(text, Charsets.UTF_8)

	private fun JsonObject.text(key: String): String = if (has(key) && !get(key).isJsonNull) get(key).asString else ""

	fun sha1(file: Path) = sha1(Files.readAllBytes(file))

	fun sha1(data: ByteArray): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(data))

	private fun sha512(data: ByteArray): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-512").digest(data))

	/** The request body naming files by their SHA-1, and the files by those hashes. */
	private fun hashes(files: List<Path>): Pair<JsonObject, Map<String, Path>> {
		val byHash = files.associateBy { sha1(it) }
		val body = JsonObject().apply {
			add("hashes", JsonArray().apply { byHash.keys.forEach(::add) })
			addProperty("algorithm", "sha1")
		}
		return body to byHash
	}

	/** What Modrinth knows about each file, by the file's hash. */
	private fun versionsOf(files: List<Path>): Map<String, JsonObject> {
		if (files.isEmpty()) return emptyMap()
		val found = post("$API/version_files", hashes(files).first) ?: return emptyMap()
		return found.asJsonObject.entrySet().associate { it.key to it.value.asJsonObject }
	}

	/** For each file Modrinth has, the link to that very file and its checksum. */
	fun links(files: List<Path>): Map<Path, Link> {
		if (files.isEmpty()) return emptyMap()
		val (body, byHash) = hashes(files)
		val found = post("$API/version_files", body) ?: return emptyMap()
		val out = LinkedHashMap<Path, Link>()
		for ((hash, version) in found.asJsonObject.entrySet()) {
			val file = byHash[hash] ?: continue
			version.asJsonObject.getAsJsonArray("files").map { it.asJsonObject }
				.firstOrNull { hash.equals(it.getAsJsonObject("hashes").get("sha1").asString, ignoreCase = true) }
				?.let { out[file] = Link(it.get("url").asString, hash) }
		}
		return out
	}

	private fun version(json: JsonObject): Version? {
		val files = json.getAsJsonArray("files").map { it.asJsonObject }
		val file = files.firstOrNull { it.get("primary").asBoolean } ?: files.firstOrNull() ?: return null
		val requires = json.getAsJsonArray("dependencies").map { it.asJsonObject }
			.filter { it.text("dependency_type") == "required" && it.text("project_id").isNotEmpty() }
			.map { it.text("project_id") }
		val hashes = file.getAsJsonObject("hashes")
		return Version(
			json.text("project_id"), json.text("version_number"), json.text("date_published"), Path.of(file.text("filename")).name,
			file.text("url"), hashes.text("sha512"), hashes.text("sha1"), requires, json.text("version_type"),
		)
	}

	/** A page of the catalog. With no query it's everything for this game version, most downloaded first. */
	fun search(query: String, mc: String, kind: String, offset: Int): List<Hit> {
		val facets = "[[\"project_type:$kind\"],[\"versions:$mc\"]" + (if (kind == "mod") ",[\"categories:fabric\"]" else "") + "]"
		val url = "$API/search?limit=$PAGE&offset=$offset&index=" + (if (query.isBlank()) "downloads" else "relevance") +
			"&query=" + encode(query) + "&facets=" + encode(facets)
		val hits = get(url)?.asJsonObject?.getAsJsonArray("hits") ?: return emptyList()
		return hits.map { it.asJsonObject }.map {
			Hit(it.text("project_id"), it.text("slug"), it.text("title"), it.text("description"), it.text("author"), it.text("icon_url"), it.get("downloads").asLong)
		}
	}

	fun project(id: String): Project? {
		val page = get("$API/project/${encode(id)}")?.asJsonObject ?: return null
		val gallery = page.getAsJsonArray("gallery").map { it.asJsonObject }.sortedByDescending { it.get("featured").asBoolean }.map { it.text("url") }
		return Project(
			page.text("id"), page.text("slug"), page.text("project_type"), page.text("title"), page.text("description"), page.text("body"),
			page.text("icon_url"), page.get("downloads").asLong, page.get("followers").asLong, gallery,
		)
	}

	/** Builds of a project for this game version, newest first. loader is "fabric" for mods, "minecraft" for resource packs. */
	fun versions(project: String, mc: String, loader: String): List<Version> {
		val found = get("$API/project/${encode(project)}/version?game_versions=${encode("[\"$mc\"]")}&loaders=${encode("[\"$loader\"]")}") ?: return emptyList()
		return found.asJsonArray.mapNotNull { version(it.asJsonObject) }
	}

	/** The published build this file is, or null when Modrinth doesn't know the file. */
	fun identify(file: Path): Version? = get("$API/version_file/${sha1(file)}?algorithm=sha1")?.let { version(it.asJsonObject) }

	/**
	 * Files that have a newer build for this game version, with that build. Stable builds only, and only ones published
	 * after the installed build: an update must never be a step back or a jump to a beta.
	 */
	fun updates(files: List<Path>, mc: String): Map<Path, Version> {
		if (files.isEmpty()) return emptyMap()
		val (body, byHash) = hashes(files)
		body.add("loaders", JsonArray().apply { add("fabric") })
		body.add("game_versions", JsonArray().apply { add(mc) })
		body.add("version_types", JsonArray().apply { add("release") })
		val installedDate = versionsOf(files).mapValues { it.value.text("date_published") }
		val found = post("$API/version_files/update", body) ?: return emptyMap()
		val out = LinkedHashMap<Path, Version>()
		for ((hash, json) in found.asJsonObject.entrySet()) {
			val newer = version(json.asJsonObject) ?: continue
			val file = byHash[hash] ?: continue
			val had = installedDate[hash] ?: continue
			if (!newer.sha1.equals(hash, ignoreCase = true) && newer.date > had) out[file] = newer
		}
		return out
	}

	/** The Modrinth projects these files belong to. */
	fun projectsOf(files: List<Path>): Set<String> = versionsOf(files).values.map { it.text("project_id") }.toSet()

	/** Project ids that the given mod files require and that none of those files belongs to. */
	fun missingDependencies(files: List<Path>): Set<String> {
		val versions = versionsOf(files).values.mapNotNull { version(it) }
		val have = versions.map { it.project }.toSet()
		return versions.flatMap { it.requires }.filter { it !in have }.toCollection(LinkedHashSet())
	}

	/** Downloads a build into the folder (checked against Modrinth's SHA-512) and returns the file. */
	fun download(version: Version, dir: Path, progress: (String) -> Unit): Path {
		val target = dir.resolve(version.filename)
		if (target.exists() && sha1(target).equals(version.sha1, ignoreCase = true)) return target
		progress(tr("Скачиваю ${version.filename}", "Downloading ${version.filename}"))
		val part = Files.createTempFile(dir, "dl", ".part")
		try {
			http.send(request(version.url).build(), HttpResponse.BodyHandlers.ofFile(part))
			if (!version.sha512.equals(sha512(Files.readAllBytes(part)), ignoreCase = true)) throw IOException(tr("Файл ${version.filename} повреждён при загрузке", "${version.filename} got corrupted while downloading"))
			Files.move(part, target, StandardCopyOption.REPLACE_EXISTING)
		} finally {
			Files.deleteIfExists(part)
		}
		return target
	}

	/**
	 * Installs a project for this game version, then its required dependencies. The newest stable build is taken; a beta
	 * or alpha only when there is no stable one, and never with stableOnly (used for what the launcher itself
	 * recommends). Returns false when nothing suitable exists.
	 */
	fun install(project: String, mc: String, loader: String, dir: Path, seen: MutableSet<String>, stableOnly: Boolean, progress: (String) -> Unit): Boolean {
		if (!seen.add(project)) return true
		val versions = versions(project, mc, loader)
		val chosen = versions.firstOrNull { it.stable } ?: (if (stableOnly) null else versions.firstOrNull()) ?: return false
		if (!dir.resolve(chosen.filename + ".disabled").exists()) download(chosen, dir, progress)
		chosen.requires.forEach { install(it, mc, loader, dir, seen, false, progress) }
		return true
	}
}
