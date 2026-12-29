package dev.aether.module;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.aether.input.Bind;
import dev.aether.setting.*;
import dev.aether.util.Chime;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;

public abstract class Module {
	protected static final Minecraft mc = Minecraft.getInstance();

	public final String id;
	public final String name;
	public final String description;
	public final Category category;
	/** One of the icon names drawn by {@code Icons}. */
	public final String icon;

	private final List<Setting<?>> settings = new ArrayList<>();
	private boolean enabled;
	public int bind = Bind.NONE;
	/** Enabled state for configs that don't mention this module yet (new modules). */
	protected boolean enabledByDefault;
	public boolean favorite;

	protected Module(String id, String name, String description, Category category, String icon) {
		this.id = id;
		this.name = name;
		this.description = description;
		this.category = category;
		this.icon = icon;
	}

	protected <S extends Setting<?>> S add(S setting) {
		settings.add(setting);
		return setting;
	}

	protected BoolSetting bool(String id, String name, boolean value) {
		return add(new BoolSetting(id, name, value));
	}

	protected NumberSetting number(String id, String name, double value, double min, double max, double step, String unit) {
		return add(new NumberSetting(id, name, value, min, max, step, unit));
	}

	protected ModeSetting mode(String id, String name, String value, String... modes) {
		return add(new ModeSetting(id, name, value, modes));
	}

	protected ColorSetting color(String id, String name, int argb) {
		return add(new ColorSetting(id, name, argb, true));
	}

	protected BindSetting bindSetting(String id, String name, int value) {
		return add(new BindSetting(id, name, value));
	}

	public List<Setting<?>> getSettings() {
		return settings;
	}

	public boolean isEnabled() {
		return enabled;
	}

	public void setEnabled(boolean enabled) {
		if (this.enabled == enabled) return;
		this.enabled = enabled;
		if (enabled) onEnable();
		else onDisable();
	}

	/** By a person's hand, which is heard; a config being loaded isn't. */
	public void toggle() {
		setEnabled(!enabled);
		(enabled ? Chime.ON : Chime.OFF).play();
	}

	protected boolean inGame() {
		return mc.player != null && mc.level != null && mc.gameMode != null;
	}

	public void onEnable() {
	}

	public void onDisable() {
	}

	public void onTick() {
	}

	/** A bind went down while no screen was open. Return true to consume it. */
	public boolean onBindPressed(int bind) {
		return false;
	}

	public void onBindReleased(int bind) {
	}

	/** Restores every setting to its default (enabled state and binds are kept). */
	public void resetSettings() {
		settings.forEach(Setting::reset);
	}

	public JsonObject save() {
		JsonObject o = new JsonObject();
		o.addProperty("enabled", enabled);
		o.addProperty("bind", bind);
		o.addProperty("favorite", favorite);
		JsonObject values = new JsonObject();
		for (Setting<?> s : settings) values.add(s.id, s.save());
		o.add("settings", values);
		saveExtra(o);
		return o;
	}

	public void load(JsonObject o) {
		resetSettings();
		if (o.has("settings")) {
			JsonObject values = o.getAsJsonObject("settings");
			for (Setting<?> s : settings) {
				JsonElement e = values.get(s.id);
				if (e != null) s.load(e);
			}
		}
		bind = o.has("bind") ? o.get("bind").getAsInt() : Bind.NONE;
		favorite = o.has("favorite") && o.get("favorite").getAsBoolean();
		loadExtra(o);
		setEnabled(o.has("enabled") ? o.get("enabled").getAsBoolean() : enabledByDefault);
	}

	protected void saveExtra(JsonObject o) {
	}

	protected void loadExtra(JsonObject o) {
	}
}
