package dev.aether.util;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.aether.AetherClient;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * What happened to a game nobody was watching: getting onto servers, kicks and ways back, deaths, messages. One JSON
 * line per event in {@code config/aether/journal/<date>.jsonl}, for the launcher to read. The line is put together
 * where the event happens and written by the files' own thread. Only multiplayer is told, besides the game's own start
 * and stop.
 */
public final class Journal {
	private static final Path FOLDER = FabricLoader.getInstance().getConfigDir().resolve("aether").resolve("journal");
	private static final int KEEP_DAYS = 30;
	private static final int TEXT_LIMIT = 300;
	private static final Pattern COLOUR = Pattern.compile("§.?");
	private static final Pattern SPACES = Pattern.compile("\\s+");

	private Journal() {
	}

	public static void init() {
		ClientLifecycleEvents.CLIENT_STARTED.register(client -> {
			add("start", "version", AetherClient.VERSION);
			Util.ioPool().execute(Journal::sweep);
		});
		Deaths.register();
		PrivateMessages.register();
		Nearby.register();
	}

	/** A line about now: names and values by turns, a null value is left out. */
	public static void add(String type, Object... fields) {
		addAt(System.currentTimeMillis(), type, fields);
	}

	/** The same for something in the world, where singleplayer isn't told. */
	public static void addOnline(String type, Object... fields) {
		if (online()) add(type, fields);
	}

	public static void addAt(long at, String type, Object... fields) {
		if (AetherClient.TRIAL) return;
		JsonObject line = new JsonObject();
		line.addProperty("at", at);
		line.addProperty("type", type);
		line.addProperty("nick", Minecraft.getInstance().getUser().getName());
		for (int i = 0; i < fields.length; i += 2) {
			String name = (String) fields[i];
			switch (fields[i + 1]) {
				case null -> {
				}
				case Number number -> line.add(name, new JsonPrimitive(number));
				case Boolean flag -> line.addProperty(name, flag);
				case Object text -> line.addProperty(name, text.toString());
			}
		}
		LocalDate day = LocalDate.ofInstant(Instant.ofEpochMilli(at), ZoneId.systemDefault());
		SafeFile.append(FOLDER.resolve(day + ".jsonl"), line.toString());
	}

	public static boolean online() {
		Minecraft mc = Minecraft.getInstance();
		return mc.getCurrentServer() != null && !mc.isLocalServer();
	}

	/** Text as a person reads it: no colour codes, one line, not endless; null when nothing is left. */
	public static String plain(String text) {
		String clean = text.indexOf('§') < 0 ? text : COLOUR.matcher(text).replaceAll("");
		clean = SPACES.matcher(clean).replaceAll(" ").trim();
		if (clean.isEmpty()) return null;
		return clean.length() > TEXT_LIMIT ? clean.substring(0, TEXT_LIMIT - 1) + "…" : clean;
	}

	/** The launcher's files lie here too and start with the date all the same. */
	private static void sweep() {
		if (!Files.isDirectory(FOLDER)) return;
		LocalDate oldest = LocalDate.now().minusDays(KEEP_DAYS);
		try (Stream<Path> files = Files.list(FOLDER)) {
			for (Path file : files.toList()) {
				LocalDate day = dayOf(file.getFileName().toString());
				if (day != null && day.isBefore(oldest)) Files.deleteIfExists(file);
			}
		} catch (IOException e) {
			AetherClient.LOG.warn("Journal: old files not removed: {}", e.toString());
		}
	}

	private static LocalDate dayOf(String name) {
		if (name.length() < 10 || !name.endsWith(".jsonl")) return null;
		try {
			return LocalDate.parse(name.substring(0, 10));
		} catch (DateTimeParseException e) {
			return null;
		}
	}
}
