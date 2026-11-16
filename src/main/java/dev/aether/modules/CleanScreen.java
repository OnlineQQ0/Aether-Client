package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.ModeSetting;

/** Removes screen clutter: the fire overlay, the camera jolt when hurt, nausea and portal wobble, your own effect icons and particles. */
public class CleanScreen extends Module {
	private final ModeSetting fire = mode("fire", "Fire on screen", "Lower", "Vanilla", "Lower", "Hidden");
	private final BoolSetting hurtShake = bool("hurt_shake", "No camera jolt when hurt", true);
	private final BoolSetting nausea = bool("nausea", "No nausea and portal wobble", true);
	private final BoolSetting totem = bool("totem", "Hide totem pop animation", false);
	private final BoolSetting vignette = bool("vignette", "No dark vignette at screen edges", true);
	private final BoolSetting effectIcons = bool("effect_icons", "Hide my effect icons", false);
	private final BoolSetting ownParticles = bool("own_particles", "Hide my own potion particles", true);
	private final BoolSetting blindness = bool("blindness", "No blindness and darkness on screen", false);

	public CleanScreen() {
		super("clean_screen", "Clean Screen", "Less clutter, clearer view", Category.RENDER, "scan");
	}

	public boolean hideFire() {
		return isEnabled() && fire.is("Hidden");
	}

	public boolean lowerFire() {
		return isEnabled() && fire.is("Lower");
	}

	public boolean noHurtShake() {
		return isEnabled() && hurtShake.get();
	}

	public boolean noNausea() {
		return isEnabled() && nausea.get();
	}

	public boolean noVignette() {
		return isEnabled() && vignette.get();
	}

	public boolean hideEffectIcons() {
		return isEnabled() && effectIcons.get();
	}

	public boolean hideOwnParticles() {
		return isEnabled() && ownParticles.get();
	}

	/** Only what is drawn changes: the effects still slow, stop sprinting and so on, exactly as the server says. */
	public boolean noBlindness() {
		return isEnabled() && blindness.get();
	}

	public boolean hideTotem() {
		return isEnabled() && totem.get();
	}
}
