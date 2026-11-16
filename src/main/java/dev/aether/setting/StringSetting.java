package dev.aether.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

public class StringSetting extends Setting<String> {
	public final int maxLength;
	public final String placeholder;

	public StringSetting(String id, String name, String defaultValue, int maxLength, String placeholder) {
		super(id, name, defaultValue);
		this.maxLength = maxLength;
		this.placeholder = placeholder;
	}

	@Override
	public void set(String value) {
		this.value = value == null ? "" : value.length() > maxLength ? value.substring(0, maxLength) : value;
	}

	@Override
	public JsonElement save() {
		return new JsonPrimitive(value);
	}

	@Override
	public void load(JsonElement element) {
		if (element.isJsonPrimitive()) set(element.getAsString());
	}
}
