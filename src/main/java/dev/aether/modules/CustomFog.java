package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.module.ModuleManager;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.ColorSetting;
import dev.aether.setting.ModeSetting;
import dev.aether.setting.NumberSetting;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FogType;
import org.joml.Vector4f;

/**
 * Your own distance fog: how far it starts and ends, and its colour per dimension. Only the fog of open air is
 * changed; water, lava, powder snow, blindness and darkness keep the game's own.
 */
public class CustomFog extends Module {
	private final ModeSetting fog = mode("fog", "Fog", "Custom", "Custom", "Off");
	private final NumberSetting distance = number("distance", "Where the fog ends", 100, 10, 100, 5, "%").visibleWhen(() -> fog.is("Custom"));
	private final NumberSetting start = number("start", "Where the fog begins", 60, 0, 95, 5, "%").visibleWhen(() -> fog.is("Custom"));
	private final BoolSetting overworld = bool("overworld", "Own colour in the Overworld", false);
	private final ColorSetting overworldColor = color("overworld_color", "Overworld fog colour", 0xFF8A5CFF).visibleWhen(overworld::get);
	private final BoolSetting nether = bool("nether", "Own colour in the Nether", false);
	private final ColorSetting netherColor = color("nether_color", "Nether fog colour", 0xFF3A1620).visibleWhen(nether::get);
	private final BoolSetting end = bool("end", "Own colour in the End", false);
	private final ColorSetting endColor = color("end_color", "End fog colour", 0xFF11141D).visibleWhen(end::get);

	public CustomFog() {
		super("custom_fog", "Custom Fog", "Your own fog distance and colour", Category.RENDER, "cloud");
	}

	/** Open air only, and not while an effect is supposed to take your sight. */
	public boolean applies(Camera camera) {
		if (!isEnabled() || camera.getFluidInCamera() != FogType.NONE) return false;
		boolean blinded = camera.entity() instanceof LivingEntity living && (living.hasEffect(MobEffects.BLINDNESS) || living.hasEffect(MobEffects.DARKNESS));
		return !blinded || ModuleManager.CLEAN_SCREEN.noBlindness();
	}

	/** Start and end of the fog for the given render distance, in blocks. */
	public float[] range(float renderDistance) {
		// "Off": pushed far beyond anything that is drawn
		if (fog.is("Off")) return new float[]{renderDistance * 8, renderDistance * 10};
		float to = renderDistance * distance.floatValue() / 100f;
		return new float[]{to * start.floatValue() / 100f, to};
	}

	/** Replaces the colour in place when this dimension has its own. */
	public void tint(ClientLevel level, Vector4f color) {
		ColorSetting own = level.dimension() == Level.OVERWORLD ? (overworld.get() ? overworldColor : null)
				: level.dimension() == Level.NETHER ? (nether.get() ? netherColor : null)
				: level.dimension() == Level.END ? (end.get() ? endColor : null) : null;
		if (own == null) return;
		int rgb = own.rgb();
		color.set((rgb >> 16 & 255) / 255f, (rgb >> 8 & 255) / 255f, (rgb & 255) / 255f, color.w);
	}
}
