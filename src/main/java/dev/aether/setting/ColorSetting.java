package dev.aether.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

/** ARGB color. */
public class ColorSetting extends Setting<Integer> {
	public final boolean alpha;

	public ColorSetting(String id, String name, int defaultValue, boolean alpha) {
		super(id, name, defaultValue);
		this.alpha = alpha;
	}

	public int rgb() {
		return value & 0xFFFFFF;
	}

	public int a() {
		return value >>> 24;
	}

	@Override
	public JsonElement save() {
		return new JsonPrimitive(String.format("#%08X", value));
	}

	@Override
	public void load(JsonElement element) {
		if (!element.isJsonPrimitive()) return;
		try {
			set((int) Long.parseLong(element.getAsString().replace("#", ""), 16));
		} catch (NumberFormatException ignored) {
		}
	}
}
