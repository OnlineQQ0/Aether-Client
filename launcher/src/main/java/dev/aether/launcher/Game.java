package dev.aether.launcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * The launcher's own way to start Minecraft, with no other launcher involved: fetches the game (client, libraries,
 * assets) from Mojang and Fabric from its own servers, builds the command line the way the version files describe,
 * and starts Java. The game starts not signed in; signing in to Microsoft happens in the game (In-Game Account Switcher).
 */
public final class Game {
	/** How the player wants the game started. */
	/** profile: where to write a performance recording of this session, or null. */
	public record Options(String nick, long memoryMb, String jvmArgs, String width, String height, boolean fullscreen, boolean priority, Path profile, String world) {
	}

	private static final String MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
	/**
	 * FreeType 2.15.0 as Mojang built it for 26.3. Older FreeType lets a font in a server's resource pack write past its
	 * buffer and run code (minecraft2shell). Mojang fixed only 26.3's metadata; older versions keep a vulnerable build,
	 * so the native library is swapped here. Same layout inside the jar, so LWJGL 3.3.x loads it unchanged.
	 */
	private static final String SAFE_FREETYPE_PATH = "org/lwjgl/lwjgl-freetype/3.4.3-mojang-2.15.0/lwjgl-freetype-3.4.3-mojang-2.15.0-natives-windows.jar";
	private static final String SAFE_FREETYPE_SHA1 = "f85d0f5acaa594f9e93d657f8feff85d6a427b6a";
	private final String mc, loader;
	private final Path home;
	/** The profile being started: every profile has a game folder of its own. */
	private Path gameDir;

	Game(String mc, String loader, Path home, Path gameDir) {
		this.mc = mc;
		this.loader = loader;
		this.home = home;
		this.gameDir = gameDir;
	}

	void dir(Path gameDir) {
		this.gameDir = gameDir;
	}

	// ---- files

	private static String sha1(Path file) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(Files.readAllBytes(file)));
	}

	/**
	 * Makes sure a file is in place. A file that is already there is trusted. Otherwise a copy another launcher
	 * already has on this computer is reused when its checksum matches (saves hundreds of megabytes), else it is
	 * downloaded and checked.
	 */
	private static void fetch(String url, Path target, String sha1, Path cached) throws Exception {
		if (Files.isRegularFile(target) && Files.size(target) > 0) return;
		Files.createDirectories(target.getParent());
		if (cached != null && sha1 != null && Files.isRegularFile(cached) && sha1(cached).equalsIgnoreCase(sha1)) {
			Files.copy(cached, target, StandardCopyOption.REPLACE_EXISTING);
			return;
		}
		Path tmp = Files.createTempFile(target.getParent(), "dl", ".part");
		try {
			Files.write(tmp, Modrinth.bytes(url));
			if (sha1 != null && !sha1(tmp).equalsIgnoreCase(sha1)) throw new IOException("Файл повреждён при загрузке: " + target.getFileName());
			Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
		} finally {
			Files.deleteIfExists(tmp);
		}
	}

	private static JsonObject read(Path file) throws IOException {
		return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
	}

	private static String str(JsonObject o, String key) {
		return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : null;
	}

	/** group:artifact:version[:classifier] -> group/artifact/version/artifact-version[-classifier].jar */
	private static String mavenPath(String name) {
		String[] p = name.split(":");
		return p[0].replace('.', '/') + "/" + p[1] + "/" + p[2] + "/" + p[1] + "-" + p[2] + (p.length > 3 ? "-" + p[3] : "") + ".jar";
	}

	/** The same library in another version must replace, not join: group:artifact[:classifier]. */
	private static String libKey(String name) {
		String[] p = name.split(":");
		return p[0] + ":" + p[1] + (p.length > 3 ? ":" + p[3] : "");
	}

	/** Mojang's "rules": the last matching rule decides. Only Windows x64 and the given feature flags apply. */
	private static boolean allowed(JsonObject entry, Set<String> features) {
		if (!entry.has("rules")) return true;
		boolean ok = false;
		for (JsonElement e : entry.getAsJsonArray("rules")) {
			JsonObject rule = e.getAsJsonObject();
			boolean match = true;
			if (rule.has("os")) {
				JsonObject os = rule.getAsJsonObject("os");
				if (os.has("name") && !os.get("name").getAsString().equals("windows")) match = false;
				if (os.has("arch") && !os.get("arch").getAsString().equals("x86_64") && !os.get("arch").getAsString().equals("amd64")) match = false;
			}
			if (rule.has("features")) {
				for (var f : rule.getAsJsonObject("features").entrySet()) {
					if (features.contains(f.getKey()) != f.getValue().getAsBoolean()) match = false;
				}
			}
			if (match) ok = rule.get("action").getAsString().equals("allow");
		}
		return ok;
	}

	// ---- prepare

	/** Everything needed to start: verified to be on disk. */
	public record Ready(JsonObject vanilla, JsonObject fabric, List<Path> classpath, Path natives, String assetIndex) {
	}

	Ready prepare(Consumer<String> progress) throws Exception {
		Path meta = home.resolve("meta"), libs = home.resolve("libraries"), assets = home.resolve("assets");
		Path prism = Prism.dataDir();
		Files.createDirectories(meta);

		progress.accept("Проверяю файлы игры");
		Path vanillaFile = meta.resolve(mc + ".json");
		if (!Files.isRegularFile(vanillaFile)) {
			JsonObject manifest = JsonParser.parseString(new String(Modrinth.bytes(MANIFEST), StandardCharsets.UTF_8)).getAsJsonObject();
			String url = null, sha = null;
			for (JsonElement e : manifest.getAsJsonArray("versions")) {
				if (e.getAsJsonObject().get("id").getAsString().equals(mc)) {
					url = str(e.getAsJsonObject(), "url");
					sha = str(e.getAsJsonObject(), "sha1");
				}
			}
			if (url == null) throw new IOException("Mojang не знает версию " + mc);
			fetch(url, vanillaFile, sha, null);
		}
		Path fabricFile = meta.resolve("fabric-" + mc + "-" + loader + ".json");
		fetch("https://meta.fabricmc.net/v2/versions/loader/" + mc + "/" + loader + "/profile/json", fabricFile, null, null);
		JsonObject vanilla = read(vanillaFile), fabric = read(fabricFile);

		// the game itself
		JsonObject clientInfo = vanilla.getAsJsonObject("downloads").getAsJsonObject("client");
		Path client = home.resolve("client").resolve(mc + ".jar");
		if (!Files.isRegularFile(client)) progress.accept("Скачиваю игру " + mc);
		fetch(str(clientInfo, "url"), client, str(clientInfo, "sha1"), prism.resolve("libraries/com/mojang/minecraft/" + mc + "/minecraft-" + mc + "-client.jar"));

		// libraries: Mojang's, then Fabric's (a newer copy of the same library replaces the older one)
		Map<String, Path> classpath = new LinkedHashMap<>();
		for (JsonElement e : vanilla.getAsJsonArray("libraries")) {
			JsonObject lib = e.getAsJsonObject();
			String name = str(lib, "name");
			if (!allowed(lib, Set.of()) || name.endsWith("-arm64") || name.endsWith("-x86")) continue;
			JsonObject artifact = lib.getAsJsonObject("downloads").getAsJsonObject("artifact");
			String path = str(artifact, "path"), url = str(artifact, "url"), sha1 = str(artifact, "sha1");
			if (name.startsWith("org.lwjgl:lwjgl-freetype:") && name.endsWith(":natives-windows") && !name.contains("-mojang-")) {
				path = SAFE_FREETYPE_PATH;
				url = "https://libraries.minecraft.net/" + SAFE_FREETYPE_PATH;
				sha1 = SAFE_FREETYPE_SHA1;
			}
			Path file = libs.resolve(path);
			if (!Files.isRegularFile(file)) progress.accept("Библиотека " + file.getFileName());
			fetch(url, file, sha1, prism.resolve("libraries").resolve(path));
			classpath.put(libKey(name), file);
		}
		for (JsonElement e : fabric.getAsJsonArray("libraries")) {
			JsonObject lib = e.getAsJsonObject();
			String name = str(lib, "name"), path = mavenPath(name);
			Path file = libs.resolve(path);
			if (!Files.isRegularFile(file)) progress.accept("Библиотека " + file.getFileName());
			fetch(str(lib, "url") + path, file, str(lib, "sha1"), prism.resolve("libraries").resolve(path));
			classpath.put(libKey(name), file);
		}
		List<Path> cp = new ArrayList<>(classpath.values());
		cp.add(client);

		// assets: sounds, languages, default textures
		JsonObject indexInfo = vanilla.getAsJsonObject("assetIndex");
		String indexId = str(indexInfo, "id");
		Path indexFile = assets.resolve("indexes").resolve(indexId + ".json");
		fetch(str(indexInfo, "url"), indexFile, str(indexInfo, "sha1"), prism.resolve("assets/indexes/" + indexId + ".json"));
		List<String> missing = new ArrayList<>();
		for (var e : read(indexFile).getAsJsonObject("objects").entrySet()) {
			String hash = e.getValue().getAsJsonObject().get("hash").getAsString();
			if (!Files.isRegularFile(assets.resolve("objects").resolve(hash.substring(0, 2)).resolve(hash))) missing.add(hash);
		}
		if (!missing.isEmpty()) {
			AtomicInteger done = new AtomicInteger();
			ExecutorService pool = Executors.newFixedThreadPool(8);
			try {
				List<Future<?>> jobs = new ArrayList<>();
				for (String hash : missing) {
					jobs.add(pool.submit(() -> {
						String rel = hash.substring(0, 2) + "/" + hash;
						fetch("https://resources.download.minecraft.net/" + rel, assets.resolve("objects").resolve(rel), hash, prism.resolve("assets/objects").resolve(rel));
						int n = done.incrementAndGet();
						if (n % 50 == 0 || n == missing.size()) progress.accept("Ресурсы игры: " + n + " из " + missing.size());
						return null;
					}));
				}
				for (Future<?> job : jobs) job.get();
			} finally {
				pool.shutdownNow();
			}
		}
		Path natives = home.resolve("natives").resolve(mc);
		Files.createDirectories(natives);
		return new Ready(vanilla, fabric, cp, natives, indexId);
	}

	// ---- launch

	private static void arguments(JsonObject version, String kind, Set<String> features, Map<String, String> values, List<String> out) {
		if (!version.has("arguments") || !version.getAsJsonObject("arguments").has(kind)) return;
		for (JsonElement e : version.getAsJsonObject("arguments").getAsJsonArray(kind)) {
			List<String> parts = new ArrayList<>();
			if (e.isJsonPrimitive()) {
				parts.add(e.getAsString());
			} else if (allowed(e.getAsJsonObject(), features)) {
				JsonElement value = e.getAsJsonObject().get("value");
				if (value.isJsonArray()) value.getAsJsonArray().forEach(v -> parts.add(v.getAsString()));
				else parts.add(value.getAsString());
			}
			for (String part : parts) {
				for (var v : values.entrySet()) part = part.replace("${" + v.getKey() + "}", v.getValue());
				out.add(part);
			}
		}
	}

	/** The full command line. Java is the one the launcher itself runs on. */
	List<String> command(Ready r, Options o) {
		boolean sized = !o.width().isEmpty() && !o.fullscreen();
		Set<String> features = sized ? Set.of("has_custom_resolution") : Set.of();
		StringBuilder cp = new StringBuilder();
		for (Path p : r.classpath()) cp.append(cp.length() > 0 ? ";" : "").append(p);
		Map<String, String> values = new LinkedHashMap<>();
		values.put("auth_player_name", o.nick());
		values.put("auth_uuid", UUID.nameUUIDFromBytes(("OfflinePlayer:" + o.nick()).getBytes(StandardCharsets.UTF_8)).toString().replace("-", ""));
		values.put("auth_access_token", "0"); // not signed in: the sign-in is done in the game
		values.put("auth_xuid", "0");
		values.put("clientid", "0");
		values.put("user_type", "legacy");
		values.put("version_name", "Aether-" + mc);
		values.put("version_type", "Aether Client");
		values.put("game_directory", gameDir.toString());
		values.put("assets_root", home.resolve("assets").toString());
		values.put("assets_index_name", r.assetIndex());
		values.put("natives_directory", r.natives().toString());
		values.put("launcher_name", "AetherLauncher");
		values.put("launcher_version", "2.0");
		values.put("classpath", cp.toString());
		values.put("resolution_width", o.width());
		values.put("resolution_height", o.height());

		List<String> cmd = new ArrayList<>();
		cmd.add(javaw().toString());
		cmd.add("-Xms" + Math.min(1024, o.memoryMb()) + "m");
		cmd.add("-Xmx" + o.memoryMb() + "m");
		cmd.add("-Dstdout.encoding=UTF-8"); // what the console tab reads
		cmd.add("-Dstderr.encoding=UTF-8");
		// Java's built-in profiler: samples what every thread is doing, costs about a percent of speed
		if (o.profile() != null) cmd.add("-XX:StartFlightRecording=filename=" + o.profile() + ",settings=profile,dumponexit=true,disk=true,maxsize=600M");
		if (o.world() != null) cmd.add("-Daether.world=" + o.world());
		for (String a : o.jvmArgs().trim().split("\\s+")) {
			if (!a.isEmpty()) cmd.add(a);
		}
		arguments(r.vanilla(), "jvm", features, values, cmd);
		arguments(r.fabric(), "jvm", features, values, cmd);
		cmd.add(r.fabric().get("mainClass").getAsString());
		arguments(r.vanilla(), "game", features, values, cmd);
		arguments(r.fabric(), "game", features, values, cmd);
		if (o.fullscreen()) cmd.add("--fullscreen");
		// a world to enter is passed to the client, which opens it once the main menu is up (see QuickWorld in the mod);
		// the game's own --quickPlaySingleplayer starts the world too early and Xaero's minimap crashes it
		return cmd;
	}

	private static Path javaw() {
		return Path.of(System.getProperty("java.home"), "bin", "javaw.exe");
	}

	private static final String COMPAT_LAYERS = "HKCU\\Software\\Microsoft\\Windows NT\\CurrentVersion\\AppCompatFlags\\Layers";
	private static final String NO_FULLSCREEN_OPTIMISATION = "DISABLEDXMAXIMIZEDWINDOWEDMODE";

	/**
	 * Windows shows a fullscreen game through the desktop compositor, much like a borderless window ("fullscreen
	 * optimisations"). The game's own Java is marked to opt out, so the game is either a window or truly fullscreen.
	 * Other flags already set for that file are kept.
	 */
	private static void trueFullscreen() {
		String exe = javaw().toString();
		try {
			Process query = new ProcessBuilder("reg", "query", COMPAT_LAYERS, "/v", exe).redirectErrorStream(true).start();
			String found = new String(query.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			if (query.waitFor() == 0 && found.contains(NO_FULLSCREEN_OPTIMISATION)) return;
			java.util.regex.Matcher old = java.util.regex.Pattern.compile("REG_SZ\\s+(.+)").matcher(found);
			String flags = query.exitValue() == 0 && old.find() ? old.group(1).trim() + " " + NO_FULLSCREEN_OPTIMISATION : "~ " + NO_FULLSCREEN_OPTIMISATION;
			new ProcessBuilder("reg", "add", COMPAT_LAYERS, "/v", exe, "/t", "REG_SZ", "/d", flags, "/f")
					.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor();
		} catch (IOException e) {
			// without the mark the game still runs, only fullscreen stays the compositor's
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	/** Starts the game. Its output (the log, and anything Java itself says) comes through the returned process. */
	Process start(Ready r, Options o, boolean keepOutput) throws IOException {
		Files.createDirectories(gameDir);
		trueFullscreen();
		ProcessBuilder pb = new ProcessBuilder(command(r, o)).directory(gameDir.toFile()).redirectErrorStream(true);
		if (!keepOutput) pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
		Process game = pb.start();
		if (o.priority()) {
			// Windows gives the game CPU time ahead of background programs. Java has no call for this.
			try {
				new ProcessBuilder("powershell", "-NoProfile", "-WindowStyle", "Hidden", "-Command",
						"(Get-Process -Id " + game.pid() + ").PriorityClass = 'AboveNormal'").redirectErrorStream(true)
						.redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
			} catch (IOException ignored) {
			}
		}
		return game;
	}
}
