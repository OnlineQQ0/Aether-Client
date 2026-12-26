package dev.aether.util;

import dev.aether.AetherClient;
import dev.aether.config.ConfigManager;
import dev.aether.mixin.BiomeManagerAccessor;
import net.minecraft.client.Minecraft;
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
	/** More worlds than this in two weeks and the seed is another one at every login, which some servers do to hide it: the rest share a file. */
	private static final int MOST = 12;
	private static final long LATELY = 14 * 86_400_000L;

	private WorldFile() {
	}

	/** @param world the server's address or the folder of a singleplayer world */
	public static String name(Path folder, String world, ClientLevel level) {
		return name(folder, world, ((BiomeManagerAccessor) level.getBiomeManager()).aether$seed(), Minecraft.getInstance().hasSingleplayerServer());
	}

	/** @param own a world of one's own: its seed is never hidden, and many a "New World" comes and goes under one name */
	static String name(Path folder, String world, long seed, boolean own) {
		StringBuilder start = new StringBuilder();
		ConfigManager.serverKey(world).codePoints().limit(LONGEST).forEach(c -> start.appendCodePoint(Character.isLetterOrDigit(c) || c == '.' || c == '-' ? c : '_'));
		String single = start + "-" + Long.toHexString(seed) + ".json", shared = start + ".json";
		if (own || SafeFile.exists(folder.resolve(single))) return single;
		return SafeFile.exists(folder.resolve(shared)) || seedsLately(folder, start + "-") >= MOST ? shared : single;
	}

	private static int seedsLately(Path folder, String start) {
		if (!Files.isDirectory(folder)) return 0;
		int seeds = 0;
		try (Stream<Path> files = Files.list(folder)) {
			for (Path file : files.toList()) {
				String name = file.getFileName().toString();
				if (!name.startsWith(start) || !name.substring(start.length()).matches("[0-9a-f]{1,16}\\.json")) continue;
				if (Files.getLastModifiedTime(file).toMillis() > System.currentTimeMillis() - LATELY) seeds++;
			}
		} catch (IOException e) {
			AetherClient.LOG.warn("Could not look through {}: {}", folder, e.toString());
		}
		return seeds;
	}
}
