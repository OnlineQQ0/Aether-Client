package dev.aether.ui;

import net.minecraft.locale.Language;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

/** Translation lookup with the English text in code as the fallback (lang/ru_ru.json holds Russian). */
public final class L {
	private L() {
	}

	public static String tr(String key, String fallback) {
		return Language.getInstance().getOrDefault(key, fallback);
	}

	public static String tr(String key, String fallback, Object... args) {
		return String.format(tr(key, fallback), args);
	}

	/**
	 * Interface texts are asked for on every frame they show, and their keys are put together from pieces: each is looked
	 * up once in a language.
	 */
	private static final Map<String, String> UI = new HashMap<>(), MODES = new HashMap<>();
	private static final Map<Object, String> NAMES = new IdentityHashMap<>(), DESCRIPTIONS = new IdentityHashMap<>();
	private static Language language;

	private static void sameLanguage() {
		Language now = Language.getInstance();
		if (now == language) return;
		language = now;
		UI.clear();
		MODES.clear();
		NAMES.clear();
		DESCRIPTIONS.clear();
	}

	public static String ui(String id, String fallback) {
		sameLanguage();
		String known = UI.get(id);
		if (known == null) UI.put(id, known = tr("aether.ui." + id, fallback));
		return known;
	}

	public static String module(dev.aether.module.Module m) {
		sameLanguage();
		return NAMES.computeIfAbsent(m, k -> tr("aether.module." + m.id, m.name));
	}

	public static String description(dev.aether.module.Module m) {
		sameLanguage();
		return DESCRIPTIONS.computeIfAbsent(m, k -> tr("aether.module." + m.id + ".desc", m.description));
	}

	public static String setting(dev.aether.module.Module m, dev.aether.setting.Setting<?> s) {
		sameLanguage();
		return NAMES.computeIfAbsent(s, k -> tr("aether.setting." + m.id + "." + s.id, s.name));
	}

	public static String mode(String value) {
		sameLanguage();
		return MODES.computeIfAbsent(value, k -> tr("aether.mode." + value.toLowerCase(java.util.Locale.ROOT).replace(' ', '_'), value));
	}
}
