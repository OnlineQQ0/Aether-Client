package dev.aether.config;

import com.google.gson.*;
import dev.aether.AetherClient;
import dev.aether.module.Module;
import dev.aether.module.ModuleManager;
import dev.aether.util.FrameTest;
import dev.aether.util.SafeFile;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class ConfigManager {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Pattern VALID_NAME = Pattern.compile("[A-Za-z0-9_\\- ]{1,24}");
	private static final Path ROOT = FabricLoader.getInstance().getConfigDir().resolve("aether");
	private static final Path CONFIGS = ROOT.resolve("configs");
	private static final Path GLOBAL = ROOT.resolve("client.json");

	public static final Theme THEME = new Theme();
	public static final UiState UI = new UiState();
	private static String active = "Default";
	private static boolean dirty;
	private static long lastSave;

	private ConfigManager() {
	}

	public static void init() {
		try {
			Files.createDirectories(CONFIGS);
		} catch (IOException e) {
			AetherClient.LOG.error("Could not create config directory", e);
		}
		loadGlobal();
		boolean first = !Files.exists(file(active));
		loadConfig(active);
		// after loading: only then are the modules on that are on by default
		if (first) saveConfig(active);
	}

	public static String active() {
		return active;
	}

	public static boolean isDirty() {
		return dirty;
	}

	public static void markDirty() {
		dirty = true;
	}

	/** Called every client tick: writes pending changes at most once a second. */
	public static void tick() {
		if (dirty && System.currentTimeMillis() - lastSave > 1000) saveAll();
	}

	public static void saveAll() {
		saveConfig(active);
		saveGlobal();
		dirty = false;
		lastSave = System.currentTimeMillis();
	}

	public static boolean isValidName(String name) {
		return name != null && VALID_NAME.matcher(name.trim()).matches();
	}

	private static List<String> shown;
	private static long shownAt;

	/** The configs for a page that is drawn every frame: the folder is looked at once a second, not on each of them. */
	public static List<String> shownList() {
		long now = System.currentTimeMillis();
		if (shown == null || now - shownAt > 1000 || !shown.contains(active)) {
			shown = list();
			shownAt = now;
		}
		return shown;
	}

	public static List<String> list() {
		List<String> names = new ArrayList<>();
		try (Stream<Path> files = Files.list(CONFIGS)) {
			files.filter(p -> p.toString().endsWith(".json"))
				.map(p -> p.getFileName().toString().replaceFirst("\\.json$", ""))
				.sorted(String.CASE_INSENSITIVE_ORDER)
				.forEach(names::add);
		} catch (IOException e) {
			AetherClient.LOG.error("Could not list configs", e);
		}
		if (!names.contains(active)) names.add(0, active);
		return names;
	}

	public static boolean exists(String name) {
		return SafeFile.exists(file(name));
	}

	/** Creates a new config from the current module state and switches to it. */
	public static boolean create(String name) {
		name = name.trim();
		if (!isValidName(name) || exists(name)) return false;
		saveConfig(active);
		active = name;
		saveConfig(name);
		saveGlobal();
		return true;
	}

	public static void switchTo(String name) {
		if (name.equals(active) || !exists(name)) return;
		saveConfig(active);
		active = name;
		loadConfig(name);
		saveGlobal();
	}

	// ------------------------------------------------------------------ sharing as one line of text

	private static final String SHARE_PREFIX = "AETHER1:";
	/** Far above any real config; stops a crafted line from unpacking into gigabytes. */
	private static final int SHARE_MAX_BYTES = 4 * 1024 * 1024;
	/** Modules that send messages or click on their own: a config from someone else never starts them by itself. */
	private static final List<String> SHARE_OFF = List.of("auto_gg", "auto_input", "menu_navigator");

	/** A config and the current theme as one line of text. */
	public static String exportLine(String name) {
		if (name.equals(active)) saveConfig(active);
		JsonObject config = read(file(name));
		if (config == null) return null;
		JsonObject root = new JsonObject();
		root.addProperty("name", name);
		root.add("modules", config.has("modules") ? config.get("modules") : new JsonObject());
		root.add("theme", THEME.save());
		try {
			java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
			try (java.util.zip.GZIPOutputStream gzip = new java.util.zip.GZIPOutputStream(bytes)) {
				gzip.write(new Gson().toJson(root).getBytes(StandardCharsets.UTF_8));
			}
			return SHARE_PREFIX + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray());
		} catch (IOException e) {
			AetherClient.LOG.error("Could not export config {}", name, e);
			return null;
		}
	}

	/**
	 * Adds a config from a shared line, switches to it and applies its theme.
	 * Returns the new config's name, or null if the text isn't a valid line.
	 */
	public static String importLine(String line) {
		line = line == null ? "" : line.trim();
		if (!line.startsWith(SHARE_PREFIX)) return null;
		JsonObject root;
		try (java.util.zip.GZIPInputStream gzip = new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(java.util.Base64.getUrlDecoder().decode(line.substring(SHARE_PREFIX.length()))))) {
			byte[] data = gzip.readNBytes(SHARE_MAX_BYTES + 1);
			if (data.length > SHARE_MAX_BYTES) return null;
			root = JsonParser.parseString(new String(data, StandardCharsets.UTF_8)).getAsJsonObject();
		} catch (IOException | RuntimeException e) {
			AetherClient.LOG.warn("Could not read a shared config", e);
			return null;
		}
		if (!root.has("modules") || !root.get("modules").isJsonObject()) return null;
		JsonObject modules = root.getAsJsonObject("modules");
		for (String id : SHARE_OFF) {
			if (modules.has(id) && modules.get(id).isJsonObject()) modules.getAsJsonObject(id).addProperty("enabled", false);
		}
		// an Auto GG "message" that is really a command would run as you
		if (modules.has("auto_gg") && modules.get("auto_gg").isJsonObject() && modules.getAsJsonObject("auto_gg").has("settings")) {
			JsonObject settings = modules.getAsJsonObject("auto_gg").getAsJsonObject("settings");
			if (settings.has("message") && settings.get("message").getAsString().trim().startsWith("/")) settings.remove("message");
		}
		String wanted = root.has("name") ? root.get("name").getAsString().replaceAll("[^A-Za-z0-9_\\- ]", "").trim() : "";
		if (wanted.isEmpty()) wanted = "Imported";
		if (wanted.length() > 20) wanted = wanted.substring(0, 20).trim();
		String name = wanted;
		for (int i = 2; exists(name); i++) name = wanted + " " + i;
		JsonObject config = new JsonObject();
		config.add("modules", modules);
		write(file(name), config);
		switchTo(name);
		if (root.has("theme") && root.get("theme").isJsonObject()) {
			try {
				THEME.load(root.getAsJsonObject("theme"));
			} catch (RuntimeException e) {
				AetherClient.LOG.warn("Broken theme in a shared config", e);
			}
		}
		saveGlobal();
		return name;
	}

	/** "Play.Example.me:25565" and "play.example.me" are the same server. */
	public static String serverKey(String ip) {
		String key = ip == null ? "" : ip.trim().toLowerCase(java.util.Locale.ROOT);
		return key.endsWith(":25565") ? key.substring(0, key.length() - 6) : key;
	}

	/** The server the menu's "use on this server" buttons mean: the one you're on, else the last one. */
	public static String currentServer() {
		var server = net.minecraft.client.Minecraft.getInstance().getCurrentServer();
		return serverKey(server != null ? server.ip : UI.lastServerIp);
	}

	/** Binds a config to a server, or unbinds it if it already was. */
	public static void toggleServer(String config, String server) {
		if (server.isEmpty()) return;
		if (config.equals(UI.serverConfigs.get(server))) UI.serverConfigs.remove(server);
		else UI.serverConfigs.put(server, config);
		markDirty();
	}

	/** Joining a server: switches to its config, if one is bound. */
	public static void applyServerProfile(String ip) {
		String config = UI.serverConfigs.get(serverKey(ip));
		if (config == null || config.equals(active) || !exists(config)) return;
		switchTo(config);
		dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.SERVER, dev.aether.ui.L.tr("aether.ui.configs.switched", "Config for this server: %s", config));
	}

	/** Deletes a config. The last remaining one can't be deleted; deleting the active one falls back to another. */
	public static boolean delete(String name) {
		if (list().size() <= 1) return false;
		SafeFile.delete(file(name));
		// the list below is read from the folder
		SafeFile.flush();
		shown = null;
		if (exists(name)) return false;
		UI.serverConfigs.values().removeIf(name::equals);
		if (name.equals(active)) {
			active = list().stream().filter(n -> !n.equals(name)).findFirst().orElse("Default");
			loadConfig(active);
			saveGlobal();
		}
		return true;
	}

	public static void saveConfig(String name) {
		JsonObject root = new JsonObject();
		JsonObject modules = new JsonObject();
		for (Module m : ModuleManager.all()) modules.add(m.id, m.save());
		root.add("modules", modules);
		write(file(name), root);
	}

	public static void loadConfig(String name) {
		JsonObject root = read(file(name));
		JsonObject modules = root != null && root.has("modules") ? root.getAsJsonObject("modules") : new JsonObject();
		for (Module m : ModuleManager.all()) {
			JsonObject o = modules.has(m.id) ? modules.getAsJsonObject(m.id) : new JsonObject();
			try {
				m.load(o);
			} catch (RuntimeException e) {
				AetherClient.LOG.error("Broken settings for module {} in config {}", m.id, name, e);
			}
		}
	}

	private static void saveGlobal() {
		JsonObject root = new JsonObject();
		root.addProperty("activeConfig", active);
		root.add("theme", THEME.save());
		root.add("ui", UI.save());
		write(GLOBAL, root);
	}

	private static void loadGlobal() {
		JsonObject root = read(GLOBAL);
		if (root == null) return;
		if (root.has("activeConfig") && isValidName(root.get("activeConfig").getAsString())) active = root.get("activeConfig").getAsString();
		if (root.has("theme")) THEME.load(root.getAsJsonObject("theme"));
		if (root.has("ui")) UI.load(root.getAsJsonObject("ui"));
	}

	private static Path file(String name) {
		return CONFIGS.resolve(name + ".json");
	}

	private static JsonObject read(Path path) {
		try {
			String text = SafeFile.read(path);
			return text == null ? null : JsonParser.parseString(text).getAsJsonObject();
		} catch (IOException | RuntimeException e) {
			AetherClient.LOG.error("Could not read {}", path, e);
			return null;
		}
	}

	private static void write(Path path, JsonObject json) {
		// it switches modules off for a while, and nobody chose that
		if (FrameTest.active()) return;
		SafeFile.later(path, () -> GSON.toJson(json));
	}
}
