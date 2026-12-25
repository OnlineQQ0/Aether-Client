package dev.aether.chests;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;
import dev.aether.AetherClient;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * A container and what lay in it when it was last closed. Never changed once made: the file is written and the search
 * put together from it on other threads.
 */
public final class Place {
	/** A block in a dimension; the ender chest is the same one wherever it stands. */
	record Spot(String dimension, BlockPos pos) {
		private static final Spot ENDER_CHEST = new Spot("", BlockPos.ZERO);
	}

	/** Equal stacks together: one of them and how many there are. */
	record Pile(ItemStack stack, int count) {
	}

	/** Closer than this the server shows the player what really stands there. */
	private static final double IN_PLAIN_SIGHT = 6;

	public final ContainerKind kind;
	/** Null for the ender chest, like the position. */
	final String dimension;
	/** The blocks it stands on: two for a double chest. */
	final List<BlockPos> blocks;
	/** When it was closed, epoch milliseconds. */
	final long seen;
	final List<Pile> piles;
	/** The way it is written in the file: what couldn't be read here stays in it, and it is put together only once. */
	private volatile String written;

	Place(ContainerKind kind, String dimension, List<BlockPos> blocks, long seen, List<Pile> piles) {
		this.kind = kind;
		this.dimension = dimension;
		this.blocks = blocks;
		this.seen = seen;
		this.piles = piles;
	}

	static String dimension(Level level) {
		return level.dimension().identifier().toString();
	}

	List<Spot> spots() {
		if (kind == ContainerKind.ENDER_CHEST) return List.of(Spot.ENDER_CHEST);
		return blocks.stream().map(pos -> new Spot(dimension, pos)).toList();
	}

	/** Nothing to find here, not even something that can't be read on this server. */
	boolean isEmpty() {
		return piles.isEmpty() && written == null;
	}

	/** The middle of it, of both halves of a double chest. */
	Vec3 middle() {
		return Vec3.atCenterOf(blocks.getFirst()).add(Vec3.atCenterOf(blocks.getLast())).scale(0.5);
	}

	/** Whether the world is loaded there and has no such container any more; half a double chest is still one. */
	boolean isGone(ClientLevel level, Vec3 player) {
		for (BlockPos pos : blocks) {
			if (!level.isLoaded(pos)) return false;
			BlockState state = level.getBlockState(pos);
			if (ContainerKind.of(state) == kind) return false;
			// against x-ray some servers show stone in place of chests that are out of sight
			if (state.isSolidRender() && !pos.closerToCenterThan(player, IN_PLAIN_SIGHT)) return false;
		}
		return !blocks.isEmpty();
	}

	// ------------------------------------------------------------------ in the file

	String write(HolderLookup.Provider registries) {
		if (written != null) return written;
		JsonObject place = new JsonObject();
		place.addProperty("kind", kind.id);
		if (dimension != null) place.addProperty("dimension", dimension);
		JsonArray at = new JsonArray();
		for (BlockPos pos : blocks) {
			at.add(pos.getX());
			at.add(pos.getY());
			at.add(pos.getZ());
		}
		if (!at.isEmpty()) place.add("at", at);
		place.addProperty("seen", seen);
		var ops = registries.createSerializationContext(JsonOps.INSTANCE);
		JsonArray items = new JsonArray();
		for (Pile pile : piles) {
			ItemStack.CODEC.encodeStart(ops, pile.stack)
					.resultOrPartial(problem -> AetherClient.LOG.warn("Chest memory: {} not saved whole: {}", pile.stack, problem))
					.ifPresent(item -> {
						JsonObject entry = new JsonObject();
						entry.add("item", item);
						entry.addProperty("count", pile.count);
						items.add(entry);
					});
		}
		place.add("items", items);
		return written = place.toString();
	}

	static Place read(JsonObject place, HolderLookup.Provider registries) {
		ContainerKind kind = ContainerKind.valueOf(place.get("kind").getAsString().toUpperCase(java.util.Locale.ROOT));
		List<BlockPos> blocks = new ArrayList<>(2);
		if (place.has("at")) {
			int[] at = place.getAsJsonArray("at").asList().stream().mapToInt(JsonElement::getAsInt).toArray();
			for (int i = 0; i + 2 < at.length; i += 3) blocks.add(new BlockPos(at[i], at[i + 1], at[i + 2]));
		}
		String dimension = place.has("dimension") ? place.get("dimension").getAsString() : null;
		if (kind != ContainerKind.ENDER_CHEST && (dimension == null || blocks.isEmpty())) throw new IllegalArgumentException("a place that is nowhere");
		var ops = registries.createSerializationContext(JsonOps.INSTANCE);
		List<Pile> piles = new ArrayList<>();
		for (JsonElement element : place.getAsJsonArray("items")) {
			JsonObject entry = element.getAsJsonObject();
			int count = entry.get("count") instanceof JsonPrimitive number ? number.getAsInt() : 1;
			ItemStack.CODEC.parse(ops, entry.get("item"))
					.resultOrPartial(problem -> AetherClient.LOG.debug("Chest memory: left out here: {}", problem))
					.ifPresent(stack -> piles.add(new Pile(stack, count)));
		}
		Place read = new Place(kind, dimension, List.copyOf(blocks), place.get("seen").getAsLong(), List.copyOf(piles));
		read.written = place.toString();
		return read;
	}
}
