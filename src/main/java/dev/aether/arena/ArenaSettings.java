package dev.aether.arena;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import dev.aether.AetherClient;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What the arena plays: the style, the map, how many bots and how well they fight. Kept in
 * {@code config/aether/arena.json}; the menu edits it on the client thread and the arena reads a copy on the
 * server thread when a round starts.
 */
public final class ArenaSettings {
	public enum Style {
		SWORD("Sword & Shield"), SPAM("Spam"), CRYSTAL("Crystals"), MACE("Mace"), POTION("Potions"), NETH_POT("Neth Pot"), OP("OP"), SMP("SMP"), UHC("UHC");

		public final String title;

		Style(String title) {
			this.title = title;
		}
	}

	public enum MapKind {
		FLAT("Platform"), PILLARS("Pillars"), OBSIDIAN("Obsidian"), TERRACES("Terraces");

		public final String title;

		MapKind(String title) {
			this.title = title;
		}
	}

	public enum Preset {
		/** Stands and takes hits: something to practise combos on. */
		DUMMY("Dummy", null),
		EASY("Easy", new Skill(450, 0.35f, 0.4f, 0.1f, 0, 0.15f, 0.2f, 0.05f)),
		MEDIUM("Medium", new Skill(300, 0.6f, 0.65f, 0.4f, 0.3f, 0.45f, 0.55f, 0.3f)),
		HARD("Hard", new Skill(200, 0.8f, 0.85f, 0.7f, 0.65f, 0.7f, 0.8f, 0.55f)),
		MASTER("Master", new Skill(110, 0.95f, 1, 0.9f, 0.9f, 0.9f, 0.95f, 0.8f)),
		CUSTOM("Custom", null);

		public final String title;
		final Skill skill;

		Preset(String title, Skill skill) {
			this.title = title;
			this.skill = skill;
		}
	}

	/**
	 * How a bot fights. Everything but the reaction time runs from 0 to 1: aim is how close to the target it looks and
	 * how fast it turns, timing how charged its swings are (or how fast it clicks in spam), strafe how much it circles,
	 * wtap how often it lets go of forward between hits, shield how often it blocks, heal how early it heals, dodge how
	 * often it backs off from danger.
	 */
	public static final class Skill {
		public int reactionMs;
		public float aim, timing, strafe, wtap, shield, heal, dodge;

		public Skill(int reactionMs, float aim, float timing, float strafe, float wtap, float shield, float heal, float dodge) {
			this.reactionMs = reactionMs;
			this.aim = aim;
			this.timing = timing;
			this.strafe = strafe;
			this.wtap = wtap;
			this.shield = shield;
			this.heal = heal;
			this.dodge = dodge;
		}

		public Skill copy() {
			return new Skill(reactionMs, aim, timing, strafe, wtap, shield, heal, dodge);
		}

		int reactionTicks() {
			return Math.max(1, Math.round(reactionMs / 50f));
		}
	}

	public static final int MAX_BOTS = 4;
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("aether").resolve("arena.json");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static ArenaSettings current;

	public Style style = Style.SWORD;
	public MapKind map = MapKind.FLAT;
	public int bots = 1;
	public Preset preset = Preset.MEDIUM;
	public Skill skill = Preset.MEDIUM.skill.copy();
	/** The player's arrangement of each style's kit, see {@link Kits}. */
	public Map<String, List<int[]>> layouts = new HashMap<>();

	public static ArenaSettings get() {
		if (current == null) current = load();
		return current;
	}

	private static ArenaSettings load() {
		if (!Files.exists(FILE)) return new ArenaSettings();
		try {
			ArenaSettings loaded = GSON.fromJson(Files.readString(FILE), ArenaSettings.class);
			if (loaded == null) return new ArenaSettings();
			if (loaded.style == null) loaded.style = Style.SWORD;
			if (loaded.map == null) loaded.map = MapKind.FLAT;
			if (loaded.preset == null) loaded.preset = Preset.MEDIUM;
			if (loaded.skill == null) loaded.skill = Preset.MEDIUM.skill.copy();
			if (loaded.layouts == null) loaded.layouts = new HashMap<>();
			loaded.bots = Math.clamp(loaded.bots, 1, MAX_BOTS);
			return loaded;
		} catch (IOException | JsonParseException e) {
			AetherClient.LOG.warn("Could not read arena settings, using defaults", e);
			return new ArenaSettings();
		}
	}

	public void save() {
		try {
			Files.createDirectories(FILE.getParent());
			Path tmp = FILE.resolveSibling("arena.json.tmp");
			Files.writeString(tmp, GSON.toJson(this));
			Files.move(tmp, FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (IOException e) {
			AetherClient.LOG.error("Could not save arena settings", e);
		}
	}

	public void usePreset(Preset preset) {
		this.preset = preset;
		if (preset.skill != null) skill = preset.skill.copy();
	}

	/** What a round needs, frozen, so edits in the menu don't reach a fight halfway. */
	ArenaSettings snapshot() {
		ArenaSettings copy = new ArenaSettings();
		copy.style = style;
		copy.map = map;
		copy.bots = bots;
		copy.preset = preset;
		copy.skill = skill.copy();
		copy.layouts = new HashMap<>(layouts);
		return copy;
	}
}
