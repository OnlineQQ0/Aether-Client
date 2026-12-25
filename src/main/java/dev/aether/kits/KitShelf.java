package dev.aether.kits;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.aether.AetherClient;
import dev.aether.util.SafeFile;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** The saved kits and which one is chosen, in {@code config/aether/kits.json}. */
public final class KitShelf {
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("aether").resolve("kits.json");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	public final List<Kit> kits = new ArrayList<>();
	/** Kits that couldn't be read, kept in the file as they are. */
	private final List<JsonElement> unread = new ArrayList<>();
	private Kit chosen;

	public KitShelf() {
		try {
			String text = SafeFile.read(FILE);
			if (text == null) return;
			JsonObject root = JsonParser.parseString(text).getAsJsonObject();
			for (JsonElement kit : root.getAsJsonArray("kits")) {
				try {
					kits.add(Kit.read(kit.getAsJsonObject()));
				} catch (RuntimeException e) {
					AetherClient.LOG.warn("A kit could not be read and is left out", e);
					unread.add(kit);
				}
			}
			int index = root.has("chosen") ? root.get("chosen").getAsInt() : -1;
			if (index >= 0 && index < kits.size()) chosen = kits.get(index);
		} catch (IOException | RuntimeException e) {
			AetherClient.LOG.error("Could not read kits", e);
			SafeFile.setAside(FILE);
		}
	}

	public Kit chosen() {
		return chosen;
	}

	/** Null for none. */
	public void choose(Kit kit) {
		chosen = kit;
		save();
	}

	public void add(Kit kit) {
		kits.add(kit);
		choose(kit);
	}

	public void remove(Kit kit) {
		kits.remove(kit);
		if (chosen == kit) chosen = null;
		save();
	}

	/** The first free "Kit 1", "Kit 2" and so on. */
	public String freeName(String pattern) {
		for (int number = 1; ; number++) {
			String name = String.format(pattern, number);
			if (kits.stream().noneMatch(kit -> kit.name.equals(name))) return name;
		}
	}

	public void save() {
		JsonObject root = new JsonObject();
		root.addProperty("chosen", kits.indexOf(chosen));
		JsonArray list = new JsonArray();
		for (Kit kit : kits) list.add(kit.write());
		unread.forEach(list::add);
		root.add("kits", list);
		SafeFile.later(FILE, () -> GSON.toJson(root));
	}
}
