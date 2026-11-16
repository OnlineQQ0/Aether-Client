package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.ModeSetting;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/** A show where a player you hit just died: lightning, a totem burst, an explosion and so on. Only you see it. */
public class KillEffect extends Module {
	private final ModeSetting effect = mode("effect", "Effect", "Lightning", "Lightning", "Nova", "Starfall", "Totem", "Explosion", "Hearts", "Souls", "Flames");
	private final BoolSetting sound = bool("sound", "Sound", true);
	private final BoolSetting onlyPlayers = bool("only_players", "Only players", true);

	private final Map<Integer, Long> hitAt = new HashMap<>();
	/** Our visual-only lightning bolts and the game tick they go away. */
	private final Map<LightningBolt, Long> bolts = new HashMap<>();
	private static int nextId = -0x5B000000;

	public KillEffect() {
		super("kill_effect", "Kill Effect", "A little show when you get a kill", Category.EFFECTS, "zap");
	}

	public void onHit(Entity entity) {
		if (isEnabled()) hitAt.put(entity.getId(), System.currentTimeMillis());
	}

	@Override
	public void onTick() {
		long now = System.currentTimeMillis();
		for (Iterator<Map.Entry<Integer, Long>> it = hitAt.entrySet().iterator(); it.hasNext(); ) {
			var e = it.next();
			if (now - e.getValue() > 8000) {
				it.remove();
				continue;
			}
			Entity entity = mc.level.getEntity(e.getKey());
			if (entity instanceof LivingEntity living && living.isDeadOrDying()) {
				it.remove();
				if (!onlyPlayers.get() || entity instanceof Player) play(entity.position());
			}
		}
		long tick = mc.level.getGameTime();
		bolts.entrySet().removeIf(e -> {
			if (tick < e.getValue()) return false;
			mc.level.removeEntity(e.getKey().getId(), Entity.RemovalReason.DISCARDED);
			return true;
		});
	}

	private void sound(Vec3 at, SoundEvent s, SoundSource source) {
		if (sound.get()) mc.level.playLocalSound(at.x, at.y, at.z, s, source, 0.6f, 1, false);
	}

	/** Plays the effect at a position (also used by the training bot). */
	public void play(Vec3 at) {
		if (!isEnabled() || mc.level == null) return;
		switch (effect.get()) {
			case "Lightning" -> {
				LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(mc.level, EntitySpawnReason.TRIGGERED);
				if (bolt == null) return;
				bolt.setId(nextId--);
				bolt.setVisualOnly(true);
				bolt.setPos(at);
				mc.level.addEntity(bolt);
				bolts.put(bolt, mc.level.getGameTime() + 20);
				sound(at, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER);
			}
			case "Explosion" -> {
				mc.level.addParticle(ParticleTypes.EXPLOSION_EMITTER, at.x, at.y + 1, at.z, 0, 0, 0);
				sound(at, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS);
			}
			case "Nova" -> {
				Vec3 c = at.add(0, 1, 0);
				var colors = dev.aether.util.FxParticles.Palette.of("Accent", 0);
				dev.aether.util.FxParticles.ring(c, new Vec3(0, 0.6, 0), 30, 2.2f, colors);
				dev.aether.util.FxParticles.ring(c, null, 0, 3.2f, colors);
				dev.aether.util.FxParticles.stars(c, new Vec3(0, 0.5, 0), 22, 1.4f, colors);
				sound(at, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS);
				sound(at, SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.PLAYERS);
			}
			case "Starfall" -> {
				var colors = dev.aether.util.FxParticles.Palette.of("Rainbow", 0);
				dev.aether.util.FxParticles.orbs(at.add(0, 0.2, 0), at, 1.6, 26, 1.5f, colors);
				dev.aether.util.FxParticles.stars(at.add(0, 1.2, 0), new Vec3(0, 1, 0), 26, 1.3f, colors);
				sound(at, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS);
			}
			default -> burst(at);
		}
	}

	private void burst(Vec3 at) {
		ParticleOptions p = switch (effect.get()) {
			case "Totem" -> ParticleTypes.TOTEM_OF_UNDYING;
			case "Hearts" -> ParticleTypes.HEART;
			case "Souls" -> ParticleTypes.SOUL;
			default -> ParticleTypes.FLAME;
		};
		var random = mc.level.getRandom();
		for (int i = 0; i < 60; i++) {
			double a = random.nextDouble() * Math.PI * 2, s = 0.15 + random.nextDouble() * 0.35;
			mc.level.addParticle(p, at.x, at.y + 0.2 + random.nextDouble() * 1.6, at.z, Math.cos(a) * s, 0.1 + random.nextDouble() * 0.3, Math.sin(a) * s);
		}
		SoundEvent s = switch (effect.get()) {
			case "Totem" -> SoundEvents.TOTEM_USE;
			case "Hearts" -> SoundEvents.AMETHYST_BLOCK_RESONATE;
			case "Souls" -> SoundEvents.SOUL_ESCAPE.value();
			default -> SoundEvents.BLAZE_SHOOT;
		};
		sound(at, s, SoundSource.PLAYERS);
	}
}
