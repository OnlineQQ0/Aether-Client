package dev.aether.prices;

import dev.aether.AetherClient;
import dev.aether.util.SafeFile;
import dev.aether.util.WorldFile;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/**
 * What things cost on the server one is on, from the lots seen there: {@code config/aether/prices/<server>-<seed>.json}.
 * The file is read and written on other threads; until it is read nothing is known and nothing is taken down.
 */
public final class Prices {
	private static final Path FOLDER = FabricLoader.getInstance().getConfigDir().resolve("aether").resolve("prices");
	private static final String WORLDS = "worlds.json";
	private static final long SAVE_EVERY = 30_000, KEPT = 14 * 86_400_000L;

	private final Markets markets = new Markets(FOLDER.resolve(WORLDS));
	private String address;
	/** Null outside of servers. */
	private Path file;
	private CompletableFuture<PriceBook> reading;
	/** Seen on this stay before it turned out whose market it is. */
	private PriceBook carried;
	private PriceBook book;
	private boolean unsaved;
	private long savedAt;
	private int revision;

	/** Getting onto a server, also onto another one behind the same address: every game mode has a market of its own. */
	public void enter(String address, ClientLevel level) {
		this.address = address;
		open(markets.of(WorldFile.name(FOLDER, address, level)));
	}

	/** Another world of the server one is on: it may have a seed of its own, but the auction is the same. */
	public void visit(ClientLevel level) {
		if (file != null) meet(WorldFile.name(FOLDER, address, level));
	}

	void meet(String world) {
		String here = file.getFileName().toString(), there = markets.of(world);
		if (there.equals(here)) return;
		if (!SafeFile.exists(FOLDER.resolve(there))) {
			markets.join(there, here);
			return;
		}
		markets.join(here, there);
		PriceBook met = book == null ? carried : book;
		open(there);
		carried = met;
	}

	private void open(String name) {
		Path wanted = FOLDER.resolve(name);
		if (wanted.equals(file)) return;
		leave();
		file = wanted;
	}

	public void leave() {
		save();
		file = null;
		reading = null;
		carried = null;
		if (book == null) return;
		book = null;
		revision++;
	}

	/** Once a tick, while prices are wanted at all. */
	public void tick() {
		if (file == null) return;
		if (book == null) {
			if (reading == null) reading = read(file, carried);
			if (!reading.isDone()) return;
			book = reading.join();
			reading = null;
			unsaved = carried != null;
			carried = null;
			savedAt = System.currentTimeMillis();
			revision++;
		}
		if (unsaved && System.currentTimeMillis() - savedAt >= SAVE_EVERY) save();
	}

	/** Whether the prices of this server are at hand. */
	public boolean ready() {
		return book != null;
	}

	/** Goes up whenever a usual price may have changed. */
	public int revision() {
		return revision;
	}

	/** Takes down a lot; the same one seen again counts once. */
	public void remember(Lot lot) {
		if (book == null || lot.goods() == null || !book.add(lot, minute())) return;
		unsaved = true;
		revision++;
	}

	/** What one of these usually costs, or 0 when that isn't known. */
	public double usual(String goods, String currency) {
		return book == null ? 0 : book.usual(goods, currency);
	}

	/** The currencies a thing has a usual price in, the most common first. */
	public List<String> currenciesOf(String goods) {
		return book == null ? List.of() : book.currenciesOf(goods);
	}

	/** An amount as this server writes it. */
	public String format(double amount, String currency) {
		return PriceLine.format(amount, book == null ? "" : book.written(currency));
	}

	private static int minute() {
		return (int) (System.currentTimeMillis() / 60_000);
	}

	public void save() {
		if (!unsaved) return;
		unsaved = false;
		savedAt = System.currentTimeMillis();
		SafeFile.later(file, book.text(minute()));
	}

	private static CompletableFuture<PriceBook> read(Path file, PriceBook carried) {
		return CompletableFuture.supplyAsync(() -> {
			PriceBook book = read(file);
			if (carried != null) book.take(carried);
			return book;
		}, Util.ioPool());
	}

	private static PriceBook read(Path file) {
		sweep(file);
		try {
			String text = SafeFile.read(file);
			if (text != null) return PriceBook.read(text, minute());
		} catch (IOException | RuntimeException e) {
			AetherClient.LOG.error("Could not read the prices in {}", file, e);
			SafeFile.setAside(file);
		}
		return new PriceBook();
	}

	/** Every lot of a server not visited for two weeks is too old: its file goes. */
	private static void sweep(Path current) {
		if (!Files.isDirectory(FOLDER)) return;
		try (Stream<Path> files = Files.list(FOLDER)) {
			for (Path file : files.toList()) {
				// the list of worlds isn't written again for months
				if (!file.equals(current) && !file.endsWith(WORLDS) && Files.getLastModifiedTime(file).toMillis() < System.currentTimeMillis() - KEPT) Files.deleteIfExists(file);
			}
		} catch (IOException e) {
			AetherClient.LOG.warn("Old prices not removed: {}", e.toString());
		}
	}
}
