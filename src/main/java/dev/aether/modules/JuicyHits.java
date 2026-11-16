package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.NumberSetting;
import dev.aether.util.HitSoundShaper;

/**
 * The game's own hit sounds made juicier: less piercing, more weight. The samples are reshaped as the game
 * loads them, so a change takes effect once the sounds are reloaded, which this does by itself.
 */
public class JuicyHits extends Module {
	private final NumberSetting amount = number("amount", "Strength", 100, 10, 100, 5, "%");
	private long changedAt;

	public JuicyHits() {
		super("juicy_hits", "Juicy Hits", "Vanilla hit sounds, softer on top and punchier", Category.EFFECTS, "sparkles");
		enabledByDefault = true;
	}

	private float wanted() {
		return isEnabled() ? amount.floatValue() / 100f : 0;
	}

	@Override
	public void onEnable() {
		apply();
	}

	@Override
	public void onDisable() {
		apply();
	}

	@Override
	public void onTick() {
		// a moved slider settles for a moment before the sounds are reloaded
		if (wanted() != HitSoundShaper.strength) {
			if (changedAt == 0) changedAt = System.currentTimeMillis();
			else if (System.currentTimeMillis() - changedAt > 800) apply();
		}
	}

	private void apply() {
		changedAt = 0;
		HitSoundShaper.strength = wanted();
		// at start-up the sounds aren't loaded yet; later they have to be reloaded to pick up the change
		try {
			if (mc != null && mc.getOverlay() == null && (mc.screen != null || mc.level != null) && mc.getSoundManager() != null) mc.getSoundManager().reload();
		} catch (RuntimeException e) {
			// another mod can refuse the overlay query during start-up; the sounds load right after anyway
		}
	}
}
