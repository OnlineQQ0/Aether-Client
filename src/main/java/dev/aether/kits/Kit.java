package dev.aether.kits;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import dev.aether.AetherClient;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.Arrays;

/**
 * What a player wore and carried, slot by slot, with everything the items had on them. Kept the way it is written to
 * the file: enchantments and the like belong to the server one is on, so the items are made out of it anew on each, and
 * one that doesn't exist there is only left out for the time being.
 */
public final class Kit {
	public String name;
	/** Replaced as a whole, never changed: the file may be written from it at any moment. */
	private JsonArray saved;
	private ItemStack[] items;
	private HolderLookup.Provider madeFor;

	private Kit(String name, JsonArray saved) {
		this.name = name;
		this.saved = saved;
	}

	public static Kit of(String name, Inventory inventory, HolderLookup.Provider registries) {
		Kit kit = new Kit(name, new JsonArray());
		kit.save(inventory, registries);
		return kit;
	}

	public void save(Inventory inventory, HolderLookup.Provider registries) {
		var ops = registries.createSerializationContext(JsonOps.INSTANCE);
		JsonArray slots = new JsonArray();
		for (int slot = 0; slot < Pockets.SIZE; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty()) continue;
			int at = slot;
			ItemStack.CODEC.encodeStart(ops, stack)
					.resultOrPartial(problem -> AetherClient.LOG.warn("Kit {}: {} in slot {} not saved whole: {}", name, stack, at, problem))
					.ifPresent(item -> {
						JsonObject entry = new JsonObject();
						entry.addProperty("slot", at);
						entry.add("item", item);
						slots.add(entry);
					});
		}
		saved = slots;
		items = null;
	}

	/** The 41 slots with the registries of the server one is on. */
	public ItemStack[] items(HolderLookup.Provider registries) {
		if (items != null && madeFor == registries) return items;
		ItemStack[] made = new ItemStack[Pockets.SIZE];
		Arrays.fill(made, ItemStack.EMPTY);
		var ops = registries.createSerializationContext(JsonOps.INSTANCE);
		for (JsonElement element : saved) {
			JsonObject entry = element.getAsJsonObject();
			int slot = entry.get("slot").getAsInt();
			ItemStack.CODEC.parse(ops, entry.get("item"))
					.resultOrPartial(problem -> AetherClient.LOG.warn("Kit {}: slot {} left out here: {}", name, slot, problem))
					.ifPresent(stack -> made[slot] = stack);
		}
		items = made;
		madeFor = registries;
		return made;
	}

	JsonObject write() {
		JsonObject o = new JsonObject();
		o.addProperty("name", name);
		o.add("items", saved);
		return o;
	}

	static Kit read(JsonObject o) {
		JsonArray slots = new JsonArray();
		for (JsonElement element : o.getAsJsonArray("items")) {
			JsonObject entry = element.getAsJsonObject();
			int slot = entry.get("slot").getAsInt();
			if (slot >= 0 && slot < Pockets.SIZE && entry.has("item")) slots.add(entry);
		}
		return new Kit(o.get("name").getAsString(), slots);
	}
}
