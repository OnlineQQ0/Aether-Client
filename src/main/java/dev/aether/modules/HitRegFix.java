package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.util.NetUtil;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;

/**
 * Hit registration in the style of BetterHitreg: your hit is shown the moment you land it instead of one
 * round trip later, and the server's copy of the same hit is not played a second time.
 * Your attack packet is not changed in any way - only when and how the hit is displayed.
 * Hits the server never confirms are counted as ghost hits.
 */
public class HitRegFix extends Module {
	private final BoolSetting predict = bool("predict", "Instant hit feedback", true);
	private final NumberSetting delay = number("delay", "Feedback delay", 0, 0, 150, 5, "ms");
	private final NumberSetting minCharge = number("min_charge", "Min attack charge", 90, 0, 100, 5, "%");
	private final BoolSetting sounds = bool("sounds", "Hit sounds", true);
	private final BoolSetting particles = bool("particles", "Crit particles", true);
	private final BoolSetting hideDuplicates = bool("hide_duplicates", "Hide server duplicates", true);
	private final BoolSetting skipBlocking = bool("skip_blocking", "Skip shield blocks", true);
	private final BoolSetting ghostAlerts = bool("ghost_alerts", "Ghost hit alerts", false);

	private record Pending(LivingEntity target, long fireAt, SoundEvent sound, boolean crit) {
	}

	private final Deque<Pending> queue = new ArrayDeque<>();
	private LivingEntity lastTarget;
	private long lastPredicted;
	private long awaitingSince = -1;
	public int hits;
	public int ghosts;

	public HitRegFix() {
		super("hit_reg", "Hit Reg", "Hits register the moment you land them", Category.COMBAT, "target");
	}

	/** Called at the start of every attack the client sends. */
	public void onAttack(Player player, Entity entity) {
		if (!isEnabled() || !predict.get() || !(entity instanceof LivingEntity target) || entity instanceof ArmorStand || !target.isAlive()) return;
		float charge = player.getAttackStrengthScale(0.5f);
		if (charge * 100 < minCharge.get()) return;
		// still in its hurt cooldown on our side: the server will most likely ignore this hit too
		if (target.hurtTime > 0 || target.invulnerableTime > 10) return;
		if (skipBlocking.get() && target.isBlocking()) return;

		boolean strong = charge > 0.9f;
		boolean crit = strong && player.fallDistance > 0 && !player.onGround() && !player.onClimbable() && !player.isInWater()
			&& !player.hasEffect(MobEffects.BLINDNESS) && !player.isPassenger() && !player.isSprinting();
		SoundEvent sound;
		if (crit) sound = SoundEvents.PLAYER_ATTACK_CRIT;
		else if (strong && player.isSprinting()) sound = SoundEvents.PLAYER_ATTACK_KNOCKBACK;
		else sound = strong ? SoundEvents.PLAYER_ATTACK_STRONG : SoundEvents.PLAYER_ATTACK_WEAK;

		queue.add(new Pending(target, System.currentTimeMillis() + delay.intValue(), sound, crit));
		if (delay.intValue() == 0) flush();
	}

	private void flush() {
		long now = System.currentTimeMillis();
		Iterator<Pending> it = queue.iterator();
		while (it.hasNext()) {
			Pending p = it.next();
			if (p.fireAt > now) continue;
			it.remove();
			if (!p.target.isAlive() || mc.level == null) continue;
			p.target.handleDamageEvent(mc.level.damageSources().generic());
			if (sounds.get()) mc.level.playLocalSound(p.target.getX(), p.target.getY(), p.target.getZ(), p.sound, mc.player.getSoundSource(), 1f, 1f, false);
			if (particles.get() && p.crit) mc.particleEngine.createTrackingEmitter(p.target, ParticleTypes.CRIT);
			lastTarget = p.target;
			lastPredicted = now;
			if (awaitingSince < 0) awaitingSince = now;
		}
	}

	private long window() {
		return Math.max(250, NetUtil.ping() * 2L + 150);
	}

	private boolean recentlyPredicted(Entity entity) {
		return isEnabled() && hideDuplicates.get() && entity == lastTarget && System.currentTimeMillis() - lastPredicted <= window();
	}

	/**
	 * The server says an entity took damage. Returns true if the event should be dropped because we already
	 * played it. The hit is confirmed either way.
	 */
	public boolean onServerDamage(Entity entity, Entity attacker) {
		if (entity != lastTarget || attacker != mc.player) return false;
		if (awaitingSince >= 0) {
			hits++;
			awaitingSince = -1;
		}
		return recentlyPredicted(entity);
	}

	/** Attack sounds and crit particles the server sends for our own hit. */
	public boolean shouldDropServerFeedback(Vec3 soundPos) {
		if (!recentlyPredicted(lastTarget) || mc.player == null) return false;
		return soundPos == null || soundPos.distanceToSqr(mc.player.position()) < 9 || soundPos.distanceToSqr(lastTarget.position()) < 9;
	}

	public boolean isOwnAttackSound(SoundEvent sound) {
		return sound == SoundEvents.PLAYER_ATTACK_CRIT || sound == SoundEvents.PLAYER_ATTACK_KNOCKBACK || sound == SoundEvents.PLAYER_ATTACK_STRONG
			|| sound == SoundEvents.PLAYER_ATTACK_WEAK || sound == SoundEvents.PLAYER_ATTACK_SWEEP || sound == SoundEvents.PLAYER_ATTACK_NODAMAGE;
	}

	public boolean isCritParticleFor(Entity entity) {
		return entity == lastTarget && recentlyPredicted(entity);
	}

	@Override
	public void onTick() {
		flush();
		if (awaitingSince >= 0 && System.currentTimeMillis() - awaitingSince > window()) {
			awaitingSince = -1;
			ghosts++;
			if (ghostAlerts.get()) mc.player.displayClientMessage(Component.literal("§d[Aether] §7Ghost hit - the server didn't register it"), true);
		}
	}

	public void onFrame() {
		if (isEnabled() && !queue.isEmpty()) flush();
	}

	@Override
	public void onDisable() {
		queue.clear();
		awaitingSince = -1;
	}
}
