package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.ModeSetting;
import dev.aether.setting.NumberSetting;

/**
 * See in the dark. "Night vision" lights the world like the potion (no effect is added, nothing is sent);
 * "Gamma" pushes brightness past the vanilla slider instead.
 */
public class Fullbright extends Module {
	private final ModeSetting mode = mode("mode", "Mode", "Night vision", "Night vision", "Gamma");
	private final NumberSetting gamma = number("gamma", "Gamma strength", 1000, 100, 1600, 50, "%").visibleWhen(() -> mode.is("Gamma"));

	public Fullbright() {
		super("fullbright", "Fullbright", "See clearly in caves and at night", Category.RENDER, "sun");
	}

	public float nightVision(float vanilla) {
		return isEnabled() && mode.is("Night vision") ? 1 : vanilla;
	}

	public float gamma(float vanilla) {
		return isEnabled() && mode.is("Gamma") ? Math.max(vanilla, gamma.floatValue() / 100f) : vanilla;
	}
}
