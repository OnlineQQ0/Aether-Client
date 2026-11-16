package dev.aether.ui;

import net.minecraft.locale.Language;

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

	public static String ui(String id, String fallback) {
		return tr("aether.ui." + id, fallback);
	}

	public static String module(dev.aether.module.Module m) {
		return tr("aether.module." + m.id, m.name);
	}

	public static String description(dev.aether.module.Module m) {
		return tr("aether.module." + m.id + ".desc", m.description);
	}

	public static String setting(dev.aether.module.Module m, dev.aether.setting.Setting<?> s) {
		return tr("aether.setting." + m.id + "." + s.id, s.name);
	}

	public static String mode(String value) {
		return tr("aether.mode." + value.toLowerCase(java.util.Locale.ROOT).replace(' ', '_'), value);
	}
}
