package dev.aether.modules;

import com.google.gson.JsonObject;
import dev.aether.config.ConfigManager;
import dev.aether.input.Bind;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BindSetting;
import dev.aether.ui.SoundScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** A volume for every single sound, on top of the game's own for whole groups of them. */
public class SoundVolume extends Module {
	private static final int HEARD = 100;

	private final BindSetting list = bindSetting("list", "Sound list", Bind.NONE);

	/** Only those that aren't at their full volume. */
	private final LinkedHashMap<Identifier, Float> volumes = new LinkedHashMap<>();
	/** What was heard lately and which of the game's volumes it goes by, the latest at the end. */
	private final LinkedHashMap<Identifier, SoundSource> heard = new LinkedHashMap<>();

	public SoundVolume() {
		super("sound_volume", "Sound Volume", "Each sound as loud as you like", Category.MISC, "volume-2");
		enabledByDefault = true;
	}

	/** A sound is about to start: its share of the volume. */
	public float started(SoundInstance sound) {
		if (!isEnabled()) return 1;
		heard.putLast(sound.getIdentifier(), sound.getSource());
		if (heard.size() > HEARD) heard.pollFirstEntry();
		return of(sound.getIdentifier());
	}

	public float of(Identifier sound) {
		return isEnabled() ? volumes.getOrDefault(sound, 1f) : 1;
	}

	public void set(Identifier sound, float volume) {
		if (volume == of(sound)) return;
		if (volume < 1) volumes.put(sound, volume);
		else volumes.remove(sound);
		ConfigManager.markDirty();
		applyToPlaying();
	}

	/** What the list starts with: the changed ones, then what was heard lately. */
	public List<Identifier> atHand() {
		List<Identifier> sounds = new ArrayList<>(volumes.sequencedKeySet().reversed());
		for (Identifier sound : heard.sequencedKeySet().reversed()) if (!volumes.containsKey(sound)) sounds.add(sound);
		return sounds;
	}

	public int changed() {
		return volumes.size();
	}

	public SoundSource sourceOf(Identifier sound) {
		return heard.getOrDefault(sound, SoundSource.MASTER);
	}

	public void openList(Screen from, int key) {
		if (!isEnabled()) setEnabled(true);
		mc.setScreen(new SoundScreen(this, from, key));
	}

	@Override
	public boolean onBindPressed(int bind) {
		if (bind != list.get()) return false;
		openList(null, bind);
		return true;
	}

	@Override
	public void onEnable() {
		applyToPlaying();
	}

	@Override
	public void onDisable() {
		applyToPlaying();
	}

	private static void applyToPlaying() {
		// the settings are read before the game has made its sounds
		if (mc.getSoundManager() != null) mc.getSoundManager().refreshCategoryVolume(SoundSource.MASTER);
	}

	@Override
	public void resetSettings() {
		super.resetSettings();
		volumes.clear();
		applyToPlaying();
	}

	@Override
	protected void saveExtra(JsonObject o) {
		JsonObject sounds = new JsonObject();
		volumes.forEach((sound, volume) -> sounds.addProperty(sound.toString(), volume));
		o.add("sounds", sounds);
	}

	@Override
	protected void loadExtra(JsonObject o) {
		if (!o.has("sounds")) return;
		for (var sound : o.getAsJsonObject("sounds").entrySet()) {
			Identifier id = Identifier.tryParse(sound.getKey());
			float volume = sound.getValue().getAsFloat();
			if (id != null && volume < 1) volumes.put(id, Mth.clamp(volume, 0, 1));
		}
		applyToPlaying();
	}
}
