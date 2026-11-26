package dev.aether.launcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Looks after the game folder in the launcher's own folder (AetherLauncher/versions/&lt;version&gt;): the client jar,
 * mods, resource packs. Starting the game is Game's job.
 */
public final class Installer {
	public record Mod(Path file, String id, String name, String description, boolean enabled) {
		boolean isAether() {
			return "aether".equals(id);
		}
	}

	/** A resource pack: a file in the packs folder, or the one built into the client (file == null). */
	public record Pack(String id, String name, Path file, boolean enabled) {
	}

	static final String BUILTIN_PACK = "aether:aether_pvp";

	/** Mods that take work off the main thread or cut memory use (Modrinth slug -> Fabric mod id). */
	static final Map<String, String> PERFORMANCE = new LinkedHashMap<>();

	static {
		PERFORMANCE.put("fabric-api", "fabric-api");
		PERFORMANCE.put("sodium", "sodium");               // chunk meshes are built on worker threads
		PERFORMANCE.put("lithium", "lithium");
		PERFORMANCE.put("ferrite-core", "ferritecore");    // less memory
		PERFORMANCE.put("entityculling", "entityculling"); // visibility checks on a separate thread
		PERFORMANCE.put("immediatelyfast", "immediatelyfast");
	}

	/**
	 * Short, even garbage-collection pauses instead of rare long ones; memory is claimed at start so the game doesn't
	 * stutter while growing into it; mods can't force a full collection in the middle of a fight.
	 */
	static final String DEFAULT_JVM = "-XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=50 -XX:+UnlockExperimentalVMOptions -XX:G1NewSizePercent=20 -XX:G1ReservePercent=20 -XX:G1HeapRegionSize=16M -XX:+AlwaysPreTouch -XX:+DisableExplicitGC";

	private final String mc, loader;

	Installer(String mc, String loader) {
		this.mc = mc;
		this.loader = loader;
	}

	/** The launcher's own folder: AetherLauncher in the user's profile. */
	static Path home() {
		return Path.of(System.getProperty("user.home"), "AetherLauncher");
	}

	String instance() {
		return "Aether-" + mc;
	}

	/**
	 * The profile being looked after: "" is the main one. Every other profile is a game folder of its own, with its
	 * own mods, settings and worlds; the game files themselves (libraries, assets) are shared.
	 */
	String profile = "";

	/** A world in the saves folder. */
	public record World(String folder, long changed, long megabytes) {
	}

	/** The game folder, in the launcher's own folder. */
	Path game() {
		return profile.isEmpty() ? home().resolve("versions").resolve(mc) : home().resolve("instances").resolve(profile);
	}

	/** The profiles besides the main one. */
	static List<String> profiles() {
		List<String> out = new ArrayList<>();
		try (Stream<Path> s = Files.list(home().resolve("instances"))) {
			s.filter(Files::isDirectory).map(p -> p.getFileName().toString()).sorted().forEach(out::add);
		} catch (IOException ignored) {
		}
		return out;
	}

	/**
	 * A new profile made from this one. A full copy takes the mods, settings, packs and the server list. A light one is
	 * for a second window that only has to stay in the game: just the client and the performance mods, a short view
	 * distance, a low frame limit, no sound.
	 */
	void createProfile(String name, boolean light, Consumer<String> progress) throws IOException {
		Path from = game(), to = home().resolve("instances").resolve(name);
		if (Files.exists(to)) throw new IOException("Профиль «" + name + "» уже есть");
		Files.createDirectories(to.resolve("mods"));
		progress.accept("Создаю профиль «" + name + "»");
		copyTree(from.resolve("config"), to.resolve("config"));
		if (light) {
			Set<String> keep = new HashSet<>(PERFORMANCE.values());
			for (Mod m : list()) {
				if (m.enabled() && (m.isAether() || keep.contains(m.id()))) Files.copy(m.file(), to.resolve("mods").resolve(m.file().getFileName().toString()));
			}
		} else {
			for (String dir : new String[]{"mods", "resourcepacks", "shaderpacks"}) copyTree(from.resolve(dir), to.resolve(dir));
		}
		for (String file : new String[]{"options.txt", "servers.dat", "optionsshaders.txt"}) {
			if (Files.isRegularFile(from.resolve(file))) Files.copy(from.resolve(file), to.resolve(file), StandardCopyOption.REPLACE_EXISTING);
		}
		if (light) {
			Map<String, String> low = new LinkedHashMap<>();
			low.put("renderDistance", "2");
			low.put("simulationDistance", "5");
			low.put("maxFps", "15");
			low.put("particles", "2");
			low.put("entityShadows", "false");
			low.put("renderClouds", "\"false\"");
			low.put("mipmapLevels", "0");
			low.put("fullscreen", "false");
			low.put("soundCategory_master", "0.0");
			low.put("pauseOnLostFocus", "false");
			setOptions(to.resolve("options.txt"), low);
		} else {
			// two windows fighting over one full screen is no use
			setOptions(to.resolve("options.txt"), Map.of("pauseOnLostFocus", "false"));
		}
	}

	/** Takes a profile away: its folder is moved to "instances-removed", nothing is deleted. */
	static void removeProfile(String name) throws IOException {
		Path dir = home().resolve("instances-removed");
		Files.createDirectories(dir);
		Files.move(home().resolve("instances").resolve(name), dir.resolve(name + "-" + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"))));
	}

	/** Gives a profile another name: its folder is renamed. */
	static void renameProfile(String from, String to) throws IOException {
		Files.move(home().resolve("instances").resolve(from), home().resolve("instances").resolve(to));
	}

	static void deleteTree(Path dir) throws IOException {
		if (!Files.exists(dir)) return;
		try (Stream<Path> s = Files.walk(dir)) {
			for (Path p : s.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(p);
		}
	}

	/** Every screenshot of every profile, newest first. */
	static List<Path> screenshots() {
		List<Path> dirs = new ArrayList<>();
		dirs.add(home().resolve("versions").resolve("1.21.11").resolve("screenshots"));
		for (String p : profiles()) dirs.add(home().resolve("instances").resolve(p).resolve("screenshots"));
		List<Path> out = new ArrayList<>();
		for (Path d : dirs) {
			try (Stream<Path> s = Files.list(d)) {
				s.filter(p -> p.getFileName().toString().toLowerCase().endsWith(".png")).forEach(out::add);
			} catch (IOException ignored) {
			}
		}
		out.sort((a, b) -> Long.compare(b.toFile().lastModified(), a.toFile().lastModified()));
		return out;
	}

	/** Sets lines of the game's options.txt, adding the ones that aren't there. */
	static void setOptions(Path options, Map<String, String> values) throws IOException {
		List<String> lines = Files.isRegularFile(options) ? new ArrayList<>(Files.readAllLines(options)) : new ArrayList<>();
		Map<String, String> left = new LinkedHashMap<>(values);
		for (int i = 0; i < lines.size(); i++) {
			int colon = lines.get(i).indexOf(':');
			if (colon < 0) continue;
			String value = left.remove(lines.get(i).substring(0, colon));
			if (value != null) lines.set(i, lines.get(i).substring(0, colon + 1) + value);
		}
		left.forEach((k, v) -> lines.add(k + ":" + v));
		Files.write(options, lines);
	}

	// ---- shaders (switched on in the game itself, by the Iris mod)

	Path shadersDir() {
		return game().resolve("shaderpacks");
	}

	List<Path> shaders() {
		try (Stream<Path> s = Files.list(shadersDir())) {
			return s.filter(p -> p.getFileName().toString().endsWith(".zip") || Files.isDirectory(p.resolve("shaders"))).sorted().toList();
		} catch (IOException e) {
			return List.of();
		}
	}

	boolean installShader(String project, Consumer<String> progress) throws Exception {
		Files.createDirectories(shadersDir());
		return Modrinth.install(project, mc, "iris", shadersDir(), new HashSet<>(), false, progress);
	}

	/** Moves a shader pack or a world to "aether-backup" in the game folder. */
	void putAway(Path file) throws IOException {
		backup(file);
	}

	// ---- worlds

	List<World> worlds() {
		List<World> out = new ArrayList<>();
		try (Stream<Path> s = Files.list(game().resolve("saves"))) {
			for (Path dir : s.filter(p -> Files.isRegularFile(p.resolve("level.dat"))).toList()) {
				long size = 0;
				try (Stream<Path> files = Files.walk(dir)) {
					size = files.filter(Files::isRegularFile).mapToLong(p -> p.toFile().length()).sum();
				}
				out.add(new World(dir.getFileName().toString(), Files.getLastModifiedTime(dir.resolve("level.dat")).toMillis(), size >> 20));
			}
		} catch (IOException ignored) {
		}
		out.sort((a, b) -> Long.compare(b.changed(), a.changed()));
		return out;
	}

	Path mods() {
		return game().resolve("mods");
	}

	Path packsDir() {
		return game().resolve("resourcepacks");
	}

	boolean installed() {
		return Files.isDirectory(mods());
	}

	/** Creates the game folder. With a Prism instance as the source, its mods and settings are copied over (the source is not touched). */
	void install(String source, Consumer<String> progress) throws Exception {
		Files.createDirectories(mods());
		if (source != null) {
			Path from = Prism.gameDir(source);
			for (String dir : new String[]{"mods", "config", "resourcepacks", "shaderpacks"}) {
				progress.accept("Переношу " + dir + " из «" + source + "»");
				copyTree(from.resolve(dir), game().resolve(dir));
			}
			for (String file : new String[]{"options.txt", "servers.dat", "optionsshaders.txt"}) {
				if (Files.isRegularFile(from.resolve(file))) Files.copy(from.resolve(file), game().resolve(file), StandardCopyOption.REPLACE_EXISTING);
			}
		}
		syncClient();
		if (source == null) installPerformance(progress);
	}

	static long totalMemoryMb() {
		return ((com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean()).getTotalMemorySize() >> 20;
	}

	static long defaultMemoryMb() {
		return Math.max(2048, Math.min(6144, totalMemoryMb() / 4 / 512 * 512));
	}

	// ---- mods

	/** Puts the bundled client jar into the game, replacing any other copy of it. Returns true if it changed. */
	boolean syncClient() throws IOException {
		byte[] bundled;
		try (InputStream in = Installer.class.getResourceAsStream("/client/aether-client-" + mc + ".jar")) {
			if (in == null) throw new IOException("В лаунчере нет клиента для " + mc);
			bundled = in.readAllBytes();
		}
		Path target = mods().resolve("aether-client-" + mc + ".jar");
		boolean same = Files.isRegularFile(target) && java.util.Arrays.equals(Files.readAllBytes(target), bundled);
		for (Mod m : list()) {
			if (m.isAether() && !(same && m.file().equals(target))) Files.delete(m.file());
		}
		if (!same) Files.write(target, bundled);
		return !same;
	}

	/** Installs the performance mods that aren't there yet. Returns how many were added. */
	int installPerformance(Consumer<String> progress) throws Exception {
		Set<String> have = new HashSet<>();
		for (Mod m : list()) have.add(m.id());
		int added = 0;
		Set<String> seen = new HashSet<>();
		for (var e : PERFORMANCE.entrySet()) {
			if (have.contains(e.getValue())) continue;
			progress.accept("Ставлю " + e.getKey());
			if (Modrinth.install(e.getKey(), mc, "fabric", mods(), seen, true, progress)) added++;
		}
		dedupe();
		return added;
	}

	/** Installs a mod from Modrinth with its required dependencies. False when it has no build for this version. */
	boolean installMod(String project, Consumer<String> progress) throws Exception {
		boolean ok = Modrinth.install(project, mc, "fabric", mods(), new HashSet<>(), false, progress);
		dedupe();
		return ok;
	}

	/** Looks up every installed mod on Modrinth and installs the required dependencies that are missing. */
	int installDependencies(Consumer<String> progress) throws Exception {
		progress.accept("Проверяю зависимости модов");
		Set<String> missing = Modrinth.missingDependencies(list().stream().filter(Mod::enabled).map(Mod::file).toList());
		int added = 0;
		Set<String> seen = new HashSet<>();
		for (String project : missing) {
			if (Modrinth.install(project, mc, "fabric", mods(), seen, false, progress)) added++;
		}
		dedupe();
		return added;
	}

	/**
	 * Swaps a mod's file for another build. The old file is not deleted: it goes to "aether-backup" in the game
	 * folder, so a bad update can be put back by hand. A switched-off mod stays switched off. Settings aren't touched.
	 */
	void replace(Mod old, Modrinth.Version v, Consumer<String> progress) throws Exception {
		if (Modrinth.sha1(old.file()).equalsIgnoreCase(v.sha1())) return;
		Path fresh = Modrinth.download(v, mods(), progress);
		if (!fresh.equals(old.file())) backup(old.file());
		if (!old.enabled()) Files.move(fresh, fresh.resolveSibling(fresh.getFileName() + ".disabled"), StandardCopyOption.REPLACE_EXISTING);
	}

	private void backup(Path file) throws IOException {
		Path dir = game().resolve("aether-backup").resolve(java.time.LocalDate.now().toString());
		Files.createDirectories(dir);
		Files.move(file, dir.resolve(file.getFileName().toString().replace(".disabled", "")), StandardCopyOption.REPLACE_EXISTING);
	}

	/** Updates every mod that has a newer stable build for this game version, then fetches newly required dependencies. */
	int updateAll(Consumer<String> progress) throws Exception {
		progress.accept("Ищу обновления модов");
		List<Mod> mods = list().stream().filter(m -> !m.isAether()).toList();
		Map<Path, Modrinth.Version> updates = Modrinth.updates(mods.stream().map(Mod::file).toList(), mc);
		int done = 0;
		for (Mod m : mods) {
			Modrinth.Version v = updates.get(m.file());
			if (v == null) continue;
			progress.accept("Обновляю " + m.name() + " до " + v.number());
			replace(m, v, progress);
			done++;
		}
		if (done > 0) installDependencies(progress);
		return done;
	}

	/** When two jars carry the same mod (an old and a freshly downloaded build), keeps the newest file. */
	void dedupe() throws IOException {
		Map<String, Mod> newest = new LinkedHashMap<>();
		for (Mod m : list()) {
			if (m.id() == null) continue;
			Mod other = newest.get(m.id());
			if (other == null) {
				newest.put(m.id(), m);
				continue;
			}
			boolean newer = Files.getLastModifiedTime(m.file()).compareTo(Files.getLastModifiedTime(other.file())) > 0;
			backup(newer ? other.file() : m.file());
			if (newer) newest.put(m.id(), m);
		}
	}

	List<Mod> list() {
		List<Mod> out = new ArrayList<>();
		try (Stream<Path> s = Files.list(mods())) {
			for (Path p : (Iterable<Path>) s::iterator) {
				String n = p.getFileName().toString();
				boolean on = n.endsWith(".jar"), off = n.endsWith(".jar.disabled");
				if (!on && !off) continue;
				String id = null, name = n.replace(".disabled", "").replace(".jar", ""), desc = "";
				try (ZipFile zip = new ZipFile(p.toFile())) {
					ZipEntry e = zip.getEntry("fabric.mod.json");
					if (e != null) {
						JsonObject o = JsonParser.parseReader(new InputStreamReader(zip.getInputStream(e), StandardCharsets.UTF_8)).getAsJsonObject();
						if (o.has("id")) id = o.get("id").getAsString();
						if (o.has("name")) name = o.get("name").getAsString();
						if (o.has("description")) desc = o.get("description").getAsString().replace('\n', ' ').trim();
					}
				} catch (Exception ignored) {
				}
				out.add(new Mod(p, id, name, desc, on));
			}
		} catch (IOException ignored) {
		}
		out.sort((a, b) -> a.isAether() != b.isAether() ? (a.isAether() ? -1 : 1) : a.name().compareToIgnoreCase(b.name()));
		return out;
	}

	static void toggle(Mod m) throws IOException {
		String n = m.file().getFileName().toString();
		Files.move(m.file(), m.file().resolveSibling(m.enabled() ? n + ".disabled" : n.substring(0, n.length() - ".disabled".length())));
	}

	// ---- resource packs (the list of switched-on packs is the game's own, in options.txt)

	private List<String> enabledPacks() {
		List<String> out = new ArrayList<>();
		try {
			for (String line : Files.readAllLines(game().resolve("options.txt"))) {
				if (!line.startsWith("resourcePacks:")) continue;
				for (JsonElement e : JsonParser.parseString(line.substring("resourcePacks:".length())).getAsJsonArray()) out.add(e.getAsString());
			}
		} catch (Exception ignored) {
		}
		return out;
	}

	private void enabledPacks(List<String> ids) throws IOException {
		JsonArray a = new JsonArray();
		if (!ids.contains("vanilla")) a.add("vanilla");
		ids.forEach(a::add);
		String line = "resourcePacks:" + a;
		Path options = game().resolve("options.txt");
		List<String> lines = Files.isRegularFile(options) ? new ArrayList<>(Files.readAllLines(options)) : new ArrayList<>();
		boolean found = false;
		for (int i = 0; i < lines.size(); i++) {
			if (lines.get(i).startsWith("resourcePacks:")) {
				lines.set(i, line);
				found = true;
			}
		}
		if (!found) lines.add(line);
		Files.write(options, lines);
	}

	List<Pack> packs() {
		List<String> on = enabledPacks();
		List<Pack> out = new ArrayList<>();
		out.add(new Pack(BUILTIN_PACK, "Aether PvP", null, on.contains(BUILTIN_PACK)));
		try (Stream<Path> s = Files.list(packsDir())) {
			for (Path p : s.sorted().toList()) {
				String n = p.getFileName().toString();
				if (!(n.endsWith(".zip") || Files.isRegularFile(p.resolve("pack.mcmeta")))) continue;
				out.add(new Pack("file/" + n, n.replaceFirst("\\.zip$", ""), p, on.contains("file/" + n)));
			}
		} catch (IOException ignored) {
		}
		return out;
	}

	/** Switches a pack on (it goes on top of the others) or off. */
	void togglePack(Pack p) throws IOException {
		List<String> on = enabledPacks();
		if (!on.remove(p.id())) on.add(p.id());
		enabledPacks(on);
	}

	void addPack(Path file) throws IOException {
		Files.createDirectories(packsDir());
		Files.copy(file, packsDir().resolve(file.getFileName().toString()), StandardCopyOption.REPLACE_EXISTING);
	}

	/** Takes a pack out of the game: switched off, and the file moved to "aether-backup". */
	void removePack(Pack p) throws IOException {
		List<String> on = enabledPacks();
		if (on.remove(p.id())) enabledPacks(on);
		if (p.file() != null) backup(p.file());
	}

	boolean installPack(String project, Consumer<String> progress) throws Exception {
		Files.createDirectories(packsDir());
		return Modrinth.install(project, mc, "minecraft", packsDir(), new HashSet<>(), false, progress);
	}

	// ---- files

	private static void copyTree(Path from, Path to) throws IOException {
		if (!Files.isDirectory(from)) return;
		try (Stream<Path> s = Files.walk(from)) {
			for (Path p : (Iterable<Path>) s::iterator) {
				Path target = to.resolve(from.relativize(p).toString());
				if (Files.isDirectory(p)) Files.createDirectories(target);
				else Files.copy(p, target, StandardCopyOption.REPLACE_EXISTING);
			}
		}
	}
}
