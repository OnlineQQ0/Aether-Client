package dev.aether.util;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.StringReader;
import dev.aether.AetherClient;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.arguments.item.ItemInput;
import net.minecraft.commands.arguments.item.ItemParser;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Items saved from the Item Editor, kept as the same text a /give command takes, in {@code config/aether/items.json}.
 * The file is plain enough to hand to a friend.
 */
public final class ItemCollection {
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("aether").resolve("items.json");

	/** A saved item and the folder it was put in ("" for none). */
	public record Saved(ItemStack stack, String folder) {
	}

	private ItemCollection() {
	}

	/** An item as /give writes it: {@code minecraft:stick[custom_name=...]}. */
	public static String write(ItemStack stack, HolderLookup.Provider registries) {
		return new ItemInput(stack.getItemHolder(), stack.getComponentsPatch()).serialize(registries);
	}

	/** The item such a text describes; throws when the text isn't one. */
	public static ItemStack read(String text, int count, HolderLookup.Provider registries) throws Exception {
		String s = text.trim();
		// a whole command is fine too: /give @s minecraft:stick[...] 3
		if (s.startsWith("/")) s = s.substring(1);
		if (s.startsWith("give ")) {
			s = s.substring(5).trim();
			int space = s.indexOf(' ');
			if (space > 0) s = s.substring(space + 1).trim();
		}
		StringReader reader = new StringReader(s);
		ItemParser.ItemResult result = new ItemParser(registries).parse(reader);
		String rest = reader.getRemaining().trim();
		if (!rest.isEmpty()) {
			try {
				count = Integer.parseInt(rest);
			} catch (NumberFormatException ignored) {
			}
		}
		return new ItemInput(result.item(), result.components()).createItemStack(Math.max(1, count), false);
	}

	public static List<Saved> load(HolderLookup.Provider registries) {
		List<Saved> list = new ArrayList<>();
		if (!Files.exists(FILE)) return list;
		try {
			for (JsonElement e : JsonParser.parseString(Files.readString(FILE, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("items")) {
				JsonObject o = e.getAsJsonObject();
				try {
					list.add(new Saved(read(o.get("item").getAsString(), o.has("count") ? o.get("count").getAsInt() : 1, registries), o.has("folder") ? o.get("folder").getAsString() : ""));
				} catch (Exception bad) {
					AetherClient.LOG.warn("Skipped a saved item that no longer reads: {}", o.get("item"));
				}
			}
		} catch (Exception e) {
			AetherClient.LOG.error("Could not read saved items", e);
		}
		return list;
	}

	public static void save(List<Saved> items, HolderLookup.Provider registries) {
		JsonArray array = new JsonArray();
		for (Saved saved : items) {
			ItemStack stack = saved.stack();
			JsonObject o = new JsonObject();
			o.addProperty("item", write(stack, registries));
			o.addProperty("count", stack.getCount());
			if (!saved.folder().isEmpty()) o.addProperty("folder", saved.folder());
			array.add(o);
		}
		JsonObject root = new JsonObject();
		root.add("items", array);
		try {
			Files.createDirectories(FILE.getParent());
			Files.writeString(FILE, new GsonBuilder().setPrettyPrinting().create().toJson(root), StandardCharsets.UTF_8);
		} catch (Exception e) {
			AetherClient.LOG.error("Could not save items", e);
		}
	}
}
