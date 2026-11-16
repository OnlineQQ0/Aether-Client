package dev.aether.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import java.util.List;

public class ModeSetting extends Setting<String> {
	public final List<String> modes;

	public ModeSetting(String id, String name, String defaultValue, String... modes) {
		super(id, name, defaultValue);
		this.modes = List.of(modes);
	}

	public boolean is(String mode) {
		return value.equals(mode);
	}

	public void cycle(int direction) {
		int index = Math.floorMod(modes.indexOf(value) + direction, modes.size());
		set(modes.get(index));
	}

	@Override
	public JsonElement save() {
		return new JsonPrimitive(value);
	}

	@Override
	public void load(JsonElement element) {
		if (element.isJsonPrimitive() && modes.contains(element.getAsString())) set(element.getAsString());
	}
}
