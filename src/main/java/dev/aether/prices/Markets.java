package dev.aether.prices;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import dev.aether.AetherClient;
import dev.aether.util.SafeFile;
import net.minecraft.util.Util;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Which worlds share their prices. A file goes by the seed of the world one arrives in, and a server can hold several
 * worlds with seeds of their own: one leaves in the wilds and comes back there, while the auction is the one from the
 * spawn. Whatever is met on one stay is one market, and that is remembered here.
 */
final class Markets {
	private static final int MOST = 500;

	private final Path file;
	private final CompletableFuture<LinkedHashMap<String, String>> reading;

	Markets(Path file) {
		this.file = file;
		reading = CompletableFuture.supplyAsync(() -> read(file), Util.ioPool());
	}

	/** The file with the prices of a world, by the name that world's own file would have. */
	String of(String world) {
		return reading.join().getOrDefault(world, world);
	}

	/** From now on the first one's prices are those of the second one, and so are those of all worlds that shared the first. */
	void join(String world, String market) {
		LinkedHashMap<String, String> markets = reading.join();
		markets.replaceAll((other, theirs) -> theirs.equals(world) ? market : theirs);
		markets.remove(market);
		markets.putLast(world, market);
		if (markets.size() > MOST) markets.pollFirstEntry();
		Map<String, String> now = new LinkedHashMap<>(markets);
		SafeFile.later(file, () -> new Gson().toJson(now));
	}

	private static LinkedHashMap<String, String> read(Path file) {
		try {
			String text = SafeFile.read(file);
			LinkedHashMap<String, String> markets = text == null ? null : new Gson().fromJson(text, new TypeToken<LinkedHashMap<String, String>>() {
			}.getType());
			if (markets != null) return markets;
		} catch (IOException | JsonParseException e) {
			AetherClient.LOG.error("Could not read which worlds share their prices", e);
		}
		return new LinkedHashMap<>();
	}
}
