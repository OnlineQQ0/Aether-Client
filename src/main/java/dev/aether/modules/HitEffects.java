package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.ColorSetting;
import dev.aether.setting.ModeSetting;
import dev.aether.setting.NumberSetting;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import dev.aether.util.FxParticles;

/**
 * Your own sound and particles when a hit of yours lands (the server confirmed the damage, so misses and
 * blocked hits stay quiet). Only you see and hear them.
 */
public class HitEffects extends Module {
	private final ModeSetting sound = mode("sound", "Hit sound", "Ding", "None", "Ding", "Bell", "Chime", "XP", "Click", "Bass", "Pling");
	private final NumberSetting volume = number("volume", "Volume", 80, 5, 100, 5, "%").visibleWhen(() -> !sound.is("None"));
	private final NumberSetting pitch = number("pitch", "Pitch", 1, 0.5, 2, 0.05, "x").visibleWhen(() -> !sound.is("None"));
	/** The first ones are the client's own animated particles, the rest are the game's. */
	private static final java.util.List<String> CUSTOM = java.util.List.of("Sparks", "Stars", "Ring", "Shards", "Orbs", "Hearts", "Slash");
	private final ModeSetting particles = mode("particles", "Particles", "Sparks", "None", "Sparks", "Stars", "Ring", "Shards", "Orbs", "Hearts", "Slash", "Crit", "Magic", "Flame", "Soul", "Totem", "Color");
	private final ModeSetting palette = mode("palette", "Particle colors", "Auto", "Auto", "Accent", "Rainbow", "Fire", "Ice", "Custom").visibleWhen(() -> CUSTOM.contains(particles.get()));
	private final ColorSetting color = color("color", "Particle color", 0xFFB79CFF).visibleWhen(() -> particles.is("Color") || CUSTOM.contains(particles.get()) && palette.is("Custom"));
	private final NumberSetting count = number("count", "Particle count", 12, 1, 60, 1, "").visibleWhen(() -> !particles.is("None") && !particles.is("Ring") && !particles.is("Slash"));
	private final NumberSetting size = number("size", "Particle size", 1, 0.4, 2.5, 0.1, "x").visibleWhen(() -> CUSTOM.contains(particles.get()));
	private final BoolSetting onlyPlayers = bool("only_players", "Only on players", false);

	public HitEffects() {
		super("hit_effects", "Hit Effects", "Your own sound and particles on hit", Category.EFFECTS, "sparkles");
	}

	private SoundEvent soundEvent() {
		return switch (sound.get()) {
			case "Ding" -> SoundEvents.ARROW_HIT_PLAYER;
			case "Bell" -> SoundEvents.NOTE_BLOCK_BELL.value();
			case "Chime" -> SoundEvents.AMETHYST_BLOCK_CHIME;
			case "XP" -> SoundEvents.EXPERIENCE_ORB_PICKUP;
			case "Click" -> SoundEvents.NOTE_BLOCK_HAT.value();
			case "Bass" -> SoundEvents.NOTE_BLOCK_BASS.value();
			case "Pling" -> SoundEvents.NOTE_BLOCK_PLING.value();
			default -> null;
		};
	}

	private ParticleOptions particle() {
		return switch (particles.get()) {
			case "Crit" -> ParticleTypes.CRIT;
			case "Magic" -> ParticleTypes.ENCHANTED_HIT;
			case "Flame" -> ParticleTypes.FLAME;
			case "Soul" -> ParticleTypes.SOUL_FIRE_FLAME;
			case "Totem" -> ParticleTypes.TOTEM_OF_UNDYING;
			case "Color" -> new DustParticleOptions(color.get() & 0xFFFFFF, 1.2f);
			default -> null;
		};
	}

	/** A hit of ours on this entity was confirmed. */
	public void onHit(Entity target) {
		if (!isEnabled() || mc.level == null || target == mc.player) return;
		if (onlyPlayers.get() && !(target instanceof Player)) return;
		SoundEvent s = soundEvent();
		if (s != null) {
			// played at the player, so it's heard the same at any distance
			mc.level.playLocalSound(mc.player.getX(), mc.player.getEyeY(), mc.player.getZ(), s, SoundSource.PLAYERS, volume.floatValue() / 100f, pitch.floatValue(), false);
		}
		if (CUSTOM.contains(particles.get())) {
			custom(target);
			return;
		}
		ParticleOptions p = particle();
		if (p == null) return;
		var box = target.getBoundingBox();
		var random = mc.level.getRandom();
		for (int i = 0; i < count.intValue(); i++) {
			double x = box.minX + random.nextDouble() * box.getXsize();
			double y = box.minY + box.getYsize() * (0.3 + random.nextDouble() * 0.6);
			double z = box.minZ + random.nextDouble() * box.getZsize();
			double spread = 0.25;
			mc.level.addParticle(p, x, y, z, (random.nextDouble() - 0.5) * spread, random.nextDouble() * spread, (random.nextDouble() - 0.5) * spread);
		}
	}

	/** The client's own particles, from the side of the target facing you. */
	private void custom(Entity target) {
		var box = target.getBoundingBox();
		Vec3 center = box.getCenter();
		Vec3 eye = mc.player.getEyePosition();
		Vec3 toward = eye.subtract(center).multiply(1, 0, 1);
		toward = toward.lengthSqr() < 1e-4 ? Vec3.ZERO : toward.normalize();
		Vec3 at = new Vec3(center.x, box.minY + box.getYsize() * 0.62, center.z).add(toward.scale(box.getXsize() * 0.55));
		Vec3 away = toward.add(0, 0.35, 0);
		FxParticles.Palette colors = FxParticles.Palette.of(palette.is("Auto") ? particles.is("Hearts") ? "Love" : "Accent" : palette.get(), color.get());
		int n = count.intValue();
		float k = size.floatValue();
		switch (particles.get()) {
			case "Sparks" -> FxParticles.sparks(at, away, n, k, colors);
			case "Stars" -> FxParticles.stars(at, away, n, k, colors);
			case "Ring" -> FxParticles.ring(at, away, 9, k, colors);
			case "Shards" -> FxParticles.shards(at, away, n, k, colors);
			case "Orbs" -> FxParticles.orbs(at, center, box.getXsize(), n, k, colors);
			case "Hearts" -> FxParticles.hearts(at, away, Math.max(1, n / 2), k, colors);
			case "Slash" -> FxParticles.slash(at, away, 9, k, colors);
			default -> {
			}
		}
	}
}
