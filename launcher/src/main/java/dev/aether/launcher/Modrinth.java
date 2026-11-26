package dev.aether.launcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Modrinth: the catalog, project pages, installs with required dependencies, updates, and specific versions. */
public final class Modrinth {
	/** A line of the catalog. */
	public record Hit(String id, String slug, String title, String description, String author, String icon, long downloads) {
	}

	/** A project page. kind is "mod" or "resourcepack". */
	public record Project(String id, String slug, String kind, String title, String description, String body, String icon, long downloads, long followers, List<String> gallery) {
	}

	/** One published build. */
	public record Version(String project, String number, String date, String filename, String url, String sha512, String sha1, List<String> requires, String type) {
		boolean stable() {
			return "release".equals(type);
		}

	}

	static final int PAGE = 30;
	private static final HttpClient HTTP = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();
	private static final String API = "https://api.modrinth.com/v2";

	private Modrinth() {
	}

	static HttpRequest.Builder request(String url) {
		return HttpRequest.newBuilder(URI.create(url)).header("User-Agent", "aether-launcher/1.0");
	}

	static byte[] bytes(String url) throws IOException, InterruptedException {
		// pictures on this computer (screenshots) come through the same cache as the ones from the site
		if (url.startsWith("file:")) return Files.readAllBytes(Path.of(URI.create(url)));
		HttpResponse<byte[]> r = HTTP.send(request(url).build(), HttpResponse.BodyHandlers.ofByteArray());
		if (r.statusCode() != 200) throw new IOException("HTTP " + r.statusCode());
		return r.body();
	}

	private static JsonElement json(HttpRequest req) throws IOException, InterruptedException {
		HttpResponse<String> r = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
		if (r.statusCode() == 404) return null;
		if (r.statusCode() != 200) throw new IOException("Modrinth ответил " + r.statusCode());
		return JsonParser.parseString(r.body());
	}

	private static JsonElement get(String url) throws IOException, InterruptedException {
		return json(request(url).build());
	}

	private static JsonElement post(String url, JsonObject body) throws IOException, InterruptedException {
		return json(request(url).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build());
	}

	private static String enc(String s) {
		return URLEncoder.encode(s, StandardCharsets.UTF_8);
	}

	private static String str(JsonObject o, String key) {
		return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : "";
	}

	static String sha1(Path file) throws Exception {
		return sha1(Files.readAllBytes(file));
	}

	static String sha1(byte[] data) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(data));
	}

	/** For each file Modrinth has, the link to that very file and its checksum. */
	static Map<Path, String[]> links(List<Path> files) throws Exception {
		Map<String, Path> byHash = new LinkedHashMap<>();
		Map<Path, String[]> out = new LinkedHashMap<>();
		if (files.isEmpty()) return out;
		JsonElement e = post(API + "/version_files", hashBody(files, byHash));
		if (e == null) return out;
		for (var entry : e.getAsJsonObject().entrySet()) {
			Path file = byHash.get(entry.getKey());
			for (JsonElement f : entry.getValue().getAsJsonObject().getAsJsonArray("files")) {
				JsonObject o = f.getAsJsonObject();
				if (file != null && entry.getKey().equalsIgnoreCase(o.getAsJsonObject("hashes").get("sha1").getAsString())) out.put(file, new String[]{o.get("url").getAsString(), entry.getKey()});
			}
		}
		return out;
	}

	private static Version version(JsonObject v) {
		JsonObject file = null;
		for (JsonElement f : v.getAsJsonArray("files")) {
			if (file == null || f.getAsJsonObject().get("primary").getAsBoolean()) file = f.getAsJsonObject();
		}
		if (file == null) return null;
		List<String> requires = new ArrayList<>();
		for (JsonElement d : v.getAsJsonArray("dependencies")) {
			JsonObject dep = d.getAsJsonObject();
			if ("required".equals(str(dep, "dependency_type")) && !str(dep, "project_id").isEmpty()) requires.add(str(dep, "project_id"));
		}
		JsonObject hashes = file.getAsJsonObject("hashes");
		return new Version(str(v, "project_id"), str(v, "version_number"), str(v, "date_published"),
				Path.of(str(file, "filename")).getFileName().toString(), str(file, "url"), str(hashes, "sha512"), str(hashes, "sha1"), requires, str(v, "version_type"));
	}

	/** A page of the catalog. With no query it's everything for this game version, most downloaded first. */
	static List<Hit> search(String query, String mc, String kind, int offset) throws IOException, InterruptedException {
		String facets = "[[\"project_type:" + kind + "\"],[\"versions:" + mc + "\"]" + (kind.equals("mod") ? ",[\"categories:fabric\"]" : "") + "]";
		String url = API + "/search?limit=" + PAGE + "&offset=" + offset + "&index=" + (query.isBlank() ? "downloads" : "relevance")
				+ "&query=" + enc(query) + "&facets=" + enc(facets);
		List<Hit> out = new ArrayList<>();
		for (JsonElement e : get(url).getAsJsonObject().getAsJsonArray("hits")) {
			JsonObject h = e.getAsJsonObject();
			out.add(new Hit(str(h, "project_id"), str(h, "slug"), str(h, "title"), str(h, "description"), str(h, "author"), str(h, "icon_url"), h.get("downloads").getAsLong()));
		}
		return out;
	}

	static Project project(String id) throws IOException, InterruptedException {
		JsonElement e = get(API + "/project/" + enc(id));
		if (e == null) return null;
		JsonObject p = e.getAsJsonObject();
		List<JsonObject> images = new ArrayList<>();
		for (JsonElement g : p.getAsJsonArray("gallery")) images.add(g.getAsJsonObject());
		images.sort((a, b) -> Boolean.compare(b.get("featured").getAsBoolean(), a.get("featured").getAsBoolean()));
		List<String> gallery = new ArrayList<>();
		for (JsonObject g : images) gallery.add(str(g, "url"));
		return new Project(str(p, "id"), str(p, "slug"), str(p, "project_type"), str(p, "title"), str(p, "description"), str(p, "body"), str(p, "icon_url"),
				p.get("downloads").getAsLong(), p.get("followers").getAsLong(), gallery);
	}

	/** Builds of a project for this game version, newest first. loader is "fabric" for mods, "minecraft" for resource packs. */
	static List<Version> versions(String project, String mc, String loader) throws IOException, InterruptedException {
		JsonElement e = get(API + "/project/" + enc(project) + "/version?game_versions=" + enc("[\"" + mc + "\"]") + "&loaders=" + enc("[\"" + loader + "\"]"));
		List<Version> out = new ArrayList<>();
		if (e == null) return out;
		for (JsonElement v : e.getAsJsonArray()) {
			Version ver = version(v.getAsJsonObject());
			if (ver != null) out.add(ver);
		}
		return out;
	}

	/** The published build this file is, or null when Modrinth doesn't know the file. */
	static Version identify(Path file) throws Exception {
		JsonElement e = get(API + "/version_file/" + sha1(file) + "?algorithm=sha1");
		return e == null ? null : version(e.getAsJsonObject());
	}

	private static JsonObject hashBody(List<Path> files, Map<String, Path> byHash) throws Exception {
		JsonArray hashes = new JsonArray();
		for (Path f : files) {
			String h = sha1(f);
			byHash.put(h, f);
			hashes.add(h);
		}
		JsonObject body = new JsonObject();
		body.add("hashes", hashes);
		body.addProperty("algorithm", "sha1");
		return body;
	}

	/**
	 * Files that have a newer build for this game version, with that build. Stable builds only, and only ones
	 * published after the installed build: an update must never be a step back or a jump to a beta.
	 */
	static Map<Path, Version> updates(List<Path> files, String mc) throws Exception {
		Map<String, Path> byHash = new LinkedHashMap<>();
		JsonObject body = hashBody(files, byHash);
		JsonArray loaders = new JsonArray(), games = new JsonArray(), types = new JsonArray();
		loaders.add("fabric");
		games.add(mc);
		types.add("release");
		body.add("loaders", loaders);
		body.add("game_versions", games);
		body.add("version_types", types);
		Map<String, String> installedDate = new LinkedHashMap<>();
		JsonElement current = post(API + "/version_files", hashBody(files, new LinkedHashMap<>()));
		if (current != null) {
			for (var entry : current.getAsJsonObject().entrySet()) installedDate.put(entry.getKey(), str(entry.getValue().getAsJsonObject(), "date_published"));
		}
		Map<Path, Version> out = new LinkedHashMap<>();
		JsonElement e = post(API + "/version_files/update", body);
		if (e == null) return out;
		for (var entry : e.getAsJsonObject().entrySet()) {
			Version v = version(entry.getValue().getAsJsonObject());
			Path file = byHash.get(entry.getKey());
			String had = installedDate.get(entry.getKey());
			if (v != null && file != null && had != null && !v.sha1().equalsIgnoreCase(entry.getKey()) && v.date().compareTo(had) > 0) out.put(file, v);
		}
		return out;
	}

	/** The Modrinth projects these files belong to. */
	static Set<String> projectsOf(List<Path> files) throws Exception {
		Set<String> out = new HashSet<>();
		JsonElement e = post(API + "/version_files", hashBody(files, new LinkedHashMap<>()));
		if (e != null) {
			for (var entry : e.getAsJsonObject().entrySet()) out.add(str(entry.getValue().getAsJsonObject(), "project_id"));
		}
		return out;
	}

	/** Project ids that the given mod files require and that none of those files belongs to. */
	static Set<String> missingDependencies(List<Path> files) throws Exception {
		Set<String> have = new HashSet<>(), need = new LinkedHashSet<>();
		JsonElement e = post(API + "/version_files", hashBody(files, new LinkedHashMap<>()));
		if (e == null) return need;
		for (var entry : e.getAsJsonObject().entrySet()) {
			Version v = version(entry.getValue().getAsJsonObject());
			if (v == null) continue;
			have.add(v.project());
			need.addAll(v.requires());
		}
		need.removeAll(have);
		return need;
	}

	/** Downloads a build into the folder (checked against Modrinth's SHA-512) and returns the file. */
	static Path download(Version v, Path dir, Consumer<String> progress) throws Exception {
		Path target = dir.resolve(v.filename());
		if (Files.exists(target) && sha1(target).equalsIgnoreCase(v.sha1())) return target;
		progress.accept("Скачиваю " + v.filename());
		Path tmp = Files.createTempFile(dir, "dl", ".part");
		try {
			HTTP.send(request(v.url()).build(), HttpResponse.BodyHandlers.ofFile(tmp));
			String got = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-512").digest(Files.readAllBytes(tmp)));
			if (!v.sha512().equalsIgnoreCase(got)) throw new IOException("Файл " + v.filename() + " повреждён при загрузке");
			Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
		} finally {
			Files.deleteIfExists(tmp);
		}
		return target;
	}

	/**
	 * Installs a project for this game version, then its required dependencies. The newest stable build is taken;
	 * a beta or alpha only when there is no stable one, and never with stableOnly (used for what the launcher itself
	 * recommends). Returns false when nothing suitable exists.
	 */
	static boolean install(String project, String mc, String loader, Path dir, Set<String> seen, boolean stableOnly, Consumer<String> progress) throws Exception {
		if (!seen.add(project)) return true;
		List<Version> versions = versions(project, mc, loader);
		Version v = versions.stream().filter(Version::stable).findFirst().orElse(stableOnly || versions.isEmpty() ? null : versions.get(0));
		if (v == null) return false;
		if (!Files.exists(dir.resolve(v.filename() + ".disabled"))) download(v, dir, progress);
		for (String dep : v.requires()) install(dep, mc, loader, dir, seen, false, progress);
		return true;
	}
}
