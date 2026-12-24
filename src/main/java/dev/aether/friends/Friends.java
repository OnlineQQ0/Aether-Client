package dev.aether.friends;

import com.google.gson.*;
import dev.aether.AetherClient;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Friends list. Permanent friends are saved to config/aether/friends.json; temporary ones live only until
 * the next join or disconnect. While {@link #pvp} is off, the crosshair ignores friends, so swings go through
 * them to whatever is behind.
 */
public final class Friends {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("aether").resolve("friends.json");

	/** Lowercase name to the name as typed. */
	private static final Map<String, String> FRIENDS = new TreeMap<>();
	private static final Map<String, String> TEMP = new TreeMap<>();
	/** True when friends can be hit like anyone else. */
	public static boolean pvp;

	private Friends() {
	}

	private static String key(String name) {
		return name.trim().toLowerCase(Locale.ROOT);
	}

	public static boolean isValidName(String name) {
		return name != null && name.trim().matches("[A-Za-z0-9_]{1,16}");
	}

	/** Names as they come from the game to their keys: asked about every player many times a frame. */
	private static final java.util.Map<String, String> KEYS = new java.util.HashMap<>();

	public static boolean isFriend(String name) {
		if (FRIENDS.isEmpty() && TEMP.isEmpty()) return false;
		if (KEYS.size() > 512) KEYS.clear();
		String key = KEYS.computeIfAbsent(name, Friends::key);
		return FRIENDS.containsKey(key) || TEMP.containsKey(key);
	}

	/** Nobody is on the list: most questions about friends end here. */
	public static boolean none() {
		return FRIENDS.isEmpty() && TEMP.isEmpty();
	}

	public static boolean isPermanent(String name) {
		return FRIENDS.containsKey(key(name));
	}

	public static boolean isTemp(String name) {
		return TEMP.containsKey(key(name)) && !FRIENDS.containsKey(key(name));
	}

	public static boolean isFriend(Entity entity) {
		return entity instanceof Player p && entity != Minecraft.getInstance().player && isFriend(p.getScoreboardName());
	}

	/** Whether the crosshair should look through this entity. */
	public static boolean passThrough(Entity entity) {
		return !pvp && isFriend(entity);
	}

	/** Adds a permanent friend; returns false if they already were one. */
	public static boolean add(String name) {
		name = name.trim();
		TEMP.remove(key(name));
		boolean added = FRIENDS.putIfAbsent(key(name), name) == null;
		save();
		return added;
	}

	public static boolean addTemp(String name) {
		name = name.trim();
		if (FRIENDS.containsKey(key(name))) return false;
		return TEMP.putIfAbsent(key(name), name) == null;
	}

	/** Every other player in render range becomes a temporary friend; returns how many were new. */
	public static int addTempAround() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null) return 0;
		int added = 0;
		for (Player p : mc.level.players()) {
			if (p == mc.player) continue;
			// lobby NPCs are fake players: only count real ones, listed in the tab list with a real name
			String name = p.getName().getString();
			if (!isValidName(name) || mc.getConnection() == null || mc.getConnection().getPlayerInfo(p.getUUID()) == null) continue;
			if (addTemp(name)) added++;
		}
		return added;
	}

	public static boolean remove(String name) {
		boolean removed = FRIENDS.remove(key(name)) != null;
		removed |= TEMP.remove(key(name)) != null;
		if (removed) save();
		return removed;
	}

	public static boolean removeTemp(String name) {
		return TEMP.remove(key(name)) != null;
	}

	public static void clear() {
		FRIENDS.clear();
		save();
	}

	public static void clearTemp() {
		TEMP.clear();
	}

	public static List<String> permanent() {
		return new ArrayList<>(FRIENDS.values());
	}

	public static List<String> temporary() {
		List<String> list = new ArrayList<>();
		for (Map.Entry<String, String> e : TEMP.entrySet()) if (!FRIENDS.containsKey(e.getKey())) list.add(e.getValue());
		return list;
	}

	public static void setPvp(boolean on) {
		pvp = on;
		save();
	}

	public static void load() {
		if (!Files.exists(FILE)) return;
		try {
			JsonObject o = JsonParser.parseString(Files.readString(FILE, StandardCharsets.UTF_8)).getAsJsonObject();
			FRIENDS.clear();
			if (o.has("friends")) {
				for (JsonElement e : o.getAsJsonArray("friends")) {
					String name = e.getAsString();
					if (isValidName(name)) FRIENDS.put(key(name), name.trim());
				}
			}
			pvp = o.has("pvp") && o.get("pvp").getAsBoolean();
		} catch (IOException | RuntimeException e) {
			AetherClient.LOG.error("Could not read friends", e);
		}
	}

	public static void save() {
		JsonObject o = new JsonObject();
		JsonArray list = new JsonArray();
		FRIENDS.values().forEach(list::add);
		o.add("friends", list);
		o.addProperty("pvp", pvp);
		dev.aether.util.SafeFile.later(FILE, () -> GSON.toJson(o));
	}
}
