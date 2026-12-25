package dev.aether.chests;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import dev.aether.AetherClient;
import dev.aether.util.SafeFile;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.HolderLookup;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * The containers of one world, in {@code config/aether/chests/<server>-<seed>.json}, one place per line. The file is read
 * and written on other threads; everything else happens on the game's.
 */
public final class WorldMemory {
	private static final Path FOLDER = FabricLoader.getInstance().getConfigDir().resolve("aether").resolve("chests");
	private static final int LIMIT = 600, LONGEST_NAME = 60;
	private static final long SAVE_PAUSE = 30_000;

	/** What a file holds: the places, and those that couldn't be made out, to be written back as they are. */
	private record Shelf(List<Place> places, List<String> unread) {
	}

	private final Path file;
	private final HolderLookup.Provider registries;
	/** The one not opened for the longest first. */
	private final Set<Place> places = new LinkedHashSet<>();
	private final Map<Place.Spot, Place> at = new HashMap<>();
	private List<String> unread = List.of();
	private CompletableFuture<Shelf> reading;
	/** Closed while the file was still being read, so newer than anything in it. */
	private final List<Place> early = new ArrayList<>();
	private boolean changed;
	private long savedAt;

	public WorldMemory(String name, HolderLookup.Provider registries) {
		this.file = FOLDER.resolve(name);
		this.registries = registries;
		reading = CompletableFuture.supplyAsync(() -> read(file, registries), Util.ioPool());
	}

	/**
	 * One proxy address holds several game modes whose dimensions have the same names; the seed the server sends for its
	 * biomes, already hashed, tells them apart.
	 */
	public static String fileName(String world, long seed) {
		StringBuilder name = new StringBuilder();
		world.codePoints().limit(LONGEST_NAME).forEach(c -> name.appendCodePoint(Character.isLetterOrDigit(c) || c == '.' || c == '-' ? c : '_'));
		return name + "-" + Long.toHexString(seed) + ".json";
	}

	/** Items belong to the registries of one connection: after another one the same world is read anew. */
	public boolean isFor(String name, HolderLookup.Provider registries) {
		return this.registries == registries && file.getFileName().toString().equals(name);
	}

	// ------------------------------------------------------------------ the places

	public boolean isReady() {
		if (reading != null && reading.isDone()) takeRead();
		return reading == null;
	}

	/** Everything that is still there by kinds, put together on another thread. */
	public CompletableFuture<List<Find>> finds(ClientLevel level, Vec3 player) {
		forgetGone(level, player);
		List<Place> now = List.copyOf(places);
		return CompletableFuture.supplyAsync(() -> Find.all(now), Util.backgroundExecutor());
	}

	public void remember(Place place) {
		if (isReady()) put(place);
		else early.add(place);
	}

	void forget(Place place) {
		if (places.contains(place)) drop(place);
	}

	private void forgetGone(ClientLevel level, Vec3 player) {
		String here = Place.dimension(level);
		for (Place place : List.copyOf(places)) if (here.equals(place.dimension) && place.isGone(level, player)) drop(place);
	}

	private void put(Place place) {
		for (Place.Spot spot : place.spots()) {
			// also one that was joined to another chest since, or split
			Place before = at.get(spot);
			if (before != null) drop(before);
		}
		if (place.isEmpty()) return;
		places.add(place);
		for (Place.Spot spot : place.spots()) at.put(spot, place);
		if (places.size() > LIMIT) drop(places.iterator().next());
		changed = true;
	}

	private void drop(Place place) {
		places.remove(place);
		for (Place.Spot spot : place.spots()) at.remove(spot);
		changed = true;
	}

	// ------------------------------------------------------------------ the file

	public void tick() {
		if (isReady() && changed && Util.getMillis() - savedAt >= SAVE_PAUSE) save();
	}

	/** The last thing that is asked of it. */
	public void close() {
		// a chest closed before the file was read: rare, and the file is about to be there
		if (!early.isEmpty()) takeRead();
		if (changed) save();
	}

	private void takeRead() {
		Shelf shelf = reading.join();
		reading = null;
		unread = shelf.unread;
		shelf.places.forEach(this::put);
		changed = false;
		early.forEach(this::put);
		early.clear();
	}

	private void save() {
		changed = false;
		savedAt = Util.getMillis();
		if (places.isEmpty() && unread.isEmpty()) {
			SafeFile.delete(file);
			return;
		}
		List<Place> now = List.copyOf(places);
		SafeFile.later(file, () -> write(now));
	}

	private String write(List<Place> places) {
		StringBuilder text = new StringBuilder("{\"places\":[");
		String between = "\n";
		for (Place place : places) {
			text.append(between).append(place.write(registries));
			between = ",\n";
		}
		for (String place : unread) {
			text.append(between).append(place);
			between = ",\n";
		}
		return text.append("\n]}\n").toString();
	}

	private static Shelf read(Path file, HolderLookup.Provider registries) {
		List<Place> places = new ArrayList<>();
		List<String> unread = new ArrayList<>();
		try {
			String text = SafeFile.read(file);
			if (text == null) return new Shelf(places, unread);
			for (JsonElement place : JsonParser.parseString(text).getAsJsonObject().getAsJsonArray("places")) {
				try {
					places.add(Place.read(place.getAsJsonObject(), registries));
				} catch (RuntimeException e) {
					AetherClient.LOG.warn("Chest memory: a place could not be read and is left out: {}", e.toString());
					unread.add(place.toString());
				}
			}
		} catch (IOException | RuntimeException e) {
			AetherClient.LOG.error("Could not read {}", file, e);
			SafeFile.setAside(file);
		}
		return new Shelf(places, unread);
	}
}
