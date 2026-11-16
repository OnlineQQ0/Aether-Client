package dev.aether.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import dev.aether.input.Bind;

public class BindSetting extends Setting<Integer> {
	public BindSetting(String id, String name, int defaultValue) {
		super(id, name, defaultValue);
	}

	public boolean isBound() {
		return value != Bind.NONE;
	}

	@Override
	public JsonElement save() {
		return new JsonPrimitive(value);
	}

	@Override
	public void load(JsonElement element) {
		if (element.isJsonPrimitive()) set(element.getAsInt());
	}
}
