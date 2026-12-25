package dev.aether.util;

import dev.aether.AetherClient;
import dev.aether.config.ConfigManager;
import dev.aether.mixin.BiomeManagerAccessor;
import net.minecraft.client.multiplayer.ClientLevel;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

/**
 * Names the file for what is remembered about one world of a server. A proxy holds several game modes behind one
 * address, and their dimensions have the same names; the seed the server sends for its biomes, already hashed, tells
 * them apart.
 */
public final class WorldFile {
	private static final int LONGEST = 60;
	/** More worlds than this and the seed is another one at every login, which some servers do to hide it: the rest share a file. */
	private static final int MOST = 12;

	private WorldFile() {
	}

	/** @param world the server's address or the folder of a singleplayer world */
	public static String name(Path folder, String world, ClientLevel level) {
		return name(folder, world, ((BiomeManagerAccessor) level.getBiomeManager()).aether$seed());
	}

	static String name(Path folder, String world, long seed) {
		StringBuilder start = new StringBuilder();
		ConfigManager.serverKey(world).codePoints().limit(LONGEST).forEach(c -> start.appendCodePoint(Character.isLetterOrDigit(c) || c == '.' || c == '-' ? c : '_'));
		String own = start + "-" + Long.toHexString(seed) + ".json", shared = start + ".json";
		if (SafeFile.exists(folder.resolve(own))) return own;
		return SafeFile.exists(folder.resolve(shared)) || count(folder, start + "-") >= MOST ? shared : own;
	}

	private static long count(Path folder, String start) {
		if (!Files.isDirectory(folder)) return 0;
		try (Stream<Path> files = Files.list(folder)) {
			return files.map(file -> file.getFileName().toString()).filter(name -> name.startsWith(start) && name.substring(start.length()).matches("[0-9a-f]{1,16}\\.json")).count();
		} catch (IOException e) {
			AetherClient.LOG.warn("Could not look through {}: {}", folder, e.toString());
			return 0;
		}
	}
}
