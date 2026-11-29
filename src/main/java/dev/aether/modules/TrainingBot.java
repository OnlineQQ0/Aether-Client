package dev.aether.modules;

import com.mojang.authlib.GameProfile;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.module.ModuleManager;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.ui.L;
import dev.aether.util.Chat;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Training dummies: players that exist only in this client. The server never hears about them; hits on them
 * are caught before a packet is sent and the damage, hurt animation, sounds and invulnerability frames are
 * worked out locally, roughly like vanilla (attack damage, charge, crits, sharpness, armor).
 */
public class TrainingBot extends Module {
	private static final EquipmentSlot[] SLOTS = {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND, EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

	private final NumberSetting health = number("health", "Bot health", 20, 1, 200, 1, " hp");
	private final NumberSetting regen = number("regen", "Heal to full after", 3, 0.5, 30, 0.5, "s");
	private final BoolSetting armor = bool("armor", "Bot armor reduces damage", true);
	private final BoolSetting knockback = bool("knockback", "Knockback", false);
	private final BoolSetting stats = bool("stats", "Combo stats in chat", true);

	private static int nextId = -0x5A000000;

	/** A dummy: a remote player with a borrowed skin and its own little combat state. */
	public static final class Bot extends RemotePlayer {
		private final PlayerSkin skin;
		long lastHitAt, comboStart;
		int lastHitTick = -100, hits;
		float lastDamage, comboDamage;
		/** Knockback motion, moved through the world by us each tick (nothing else moves a dummy). */
		Vec3 motion = Vec3.ZERO;

		Bot(ClientLevel level, GameProfile profile, PlayerSkin skin) {
			super(level, profile);
			this.skin = skin;
		}

		@Override
		public PlayerSkin getSkin() {
			return skin;
		}
	}

	private final List<Bot> bots = new ArrayList<>();

	public TrainingBot() {
		super("training_bot", "Training Bot", "A dummy only you can see and hit", Category.COMBAT, "bot");
	}

	public boolean isBot(Entity e) {
		return e instanceof Bot;
	}

	public List<Bot> bots() {
		bots.removeIf(b -> b.isRemoved() || b.level() != mc.level);
		return bots;
	}

	/** Spawns a bot where you stand, facing you; it wears the skin of the named player if they're online. */
	public Bot spawn(String name) {
		if (mc.level == null || mc.player == null) return null;
		if (name == null || name.isBlank()) name = "Bot";
		PlayerSkin skin = mc.player.getSkin();
		if (mc.getConnection() != null) {
			var info = mc.getConnection().getPlayerInfoIgnoreCase(name);
			if (info != null) skin = info.getSkin();
		}
		Bot bot = new Bot(mc.level, new GameProfile(UUID.randomUUID(), name), skin);
		bot.setId(nextId--);
		Vec3 at = mc.player.position().add(mc.player.getLookAngle().multiply(1, 0, 1).normalize().scale(2.5));
		bot.snapTo(at.x, mc.player.getY(), at.z, mc.player.getYRot() + 180, 0);
		bot.setYHeadRot(mc.player.getYRot() + 180);
		bot.yBodyRot = mc.player.getYRot() + 180;
		bot.getAttribute(Attributes.MAX_HEALTH).setBaseValue(health.get());
		bot.setHealth(health.floatValue());
		mc.level.addEntity(bot);
		bots.add(bot);
		return bot;
	}

	public void removeAll() {
		for (Bot b : bots) if (mc.level != null && !b.isRemoved()) mc.level.removeEntity(b.getId(), Entity.RemovalReason.DISCARDED);
		bots.clear();
	}

	public void forget() {
		bots.clear();
	}

	/** Gives every bot a copy of your armor and the items in your hands. */
	public void equipLikeMe() {
		for (Bot b : bots()) for (EquipmentSlot slot : SLOTS) b.setItemSlot(slot, mc.player.getItemBySlot(slot).copy());
	}

	public void undress() {
		for (Bot b : bots()) for (EquipmentSlot slot : SLOTS) b.setItemSlot(slot, ItemStack.EMPTY);
	}

	public void setHealth(double hp) {
		health.set(hp);
		for (Bot b : bots()) {
			b.getAttribute(Attributes.MAX_HEALTH).setBaseValue(health.get());
			b.setHealth(health.floatValue());
		}
	}

	private static double sumModifier(Bot bot, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute) {
		double[] total = {0};
		for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
			bot.getItemBySlot(slot).forEachModifier(slot, (attr, mod) -> {
				if (attr.equals(attribute) && mod.operation() == AttributeModifier.Operation.ADD_VALUE) total[0] += mod.amount();
			});
		}
		return total[0];
	}

	/** Our swing at a bot: nothing goes to the server, the hit is played out here. */
	public void onHit(Entity entity) {
		if (!(entity instanceof Bot bot) || mc.player == null) return;
		var player = mc.player;
		float charge = player.getAttackStrengthScale(0.5f);
		float damage = (float) player.getAttributeValue(Attributes.ATTACK_DAMAGE) * (0.2f + charge * charge * 0.8f);
		ItemStack weapon = player.getMainHandItem();
		var sharpness = mc.level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.SHARPNESS);
		if (sharpness.isPresent()) {
			int level = EnchantmentHelper.getItemEnchantmentLevel(sharpness.get(), weapon);
			if (level > 0) damage += (0.5f * level + 0.5f) * charge;
		}
		boolean crit = charge > 0.9f && player.fallDistance > 0 && !player.onGround() && !player.onClimbable() && !player.isInWater() && !player.isPassenger() && !player.isSprinting();
		if (crit) damage *= 1.5f;
		DamageSource source = player.damageSources().playerAttack(player);
		if (armor.get()) damage = CombatRules.getDamageAfterAbsorb(bot, damage, source, (float) sumModifier(bot, Attributes.ARMOR), (float) sumModifier(bot, Attributes.ARMOR_TOUGHNESS));
		player.resetAttackStrengthTicker();

		// vanilla invulnerability: within 10 ticks only the part above the last hit counts
		int ticksSince = bot.tickCount - bot.lastHitTick;
		float dealt;
		if (ticksSince < 10) {
			if (damage <= bot.lastDamage) return;
			dealt = damage - bot.lastDamage;
		} else {
			dealt = damage;
			bot.lastHitTick = bot.tickCount;
			bot.handleDamageEvent(source);
		}
		bot.lastDamage = damage;

		long now = System.currentTimeMillis();
		if (bot.hits == 0) bot.comboStart = now;
		bot.hits++;
		bot.comboDamage += dealt;
		bot.lastHitAt = now;
		ModuleManager.DAMAGE_NUMBERS.onHit(bot);
		ModuleManager.HIT_EFFECTS.onHit(bot);
		bot.setHealth(Math.max(0, bot.getHealth() - dealt));

		if (crit) {
			mc.particleEngine.createTrackingEmitter(bot, ParticleTypes.CRIT);
			mc.level.playLocalSound(bot.getX(), bot.getY(), bot.getZ(), SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 1, 1, false);
		} else {
			mc.level.playLocalSound(bot.getX(), bot.getY(), bot.getZ(), charge > 0.9f ? SoundEvents.PLAYER_ATTACK_STRONG : SoundEvents.PLAYER_ATTACK_WEAK, SoundSource.PLAYERS, 1, 1, false);
		}
		if (knockback.get() && ticksSince >= 10) {
			// as the game does it: every hit pushes 0.4 away from where the attacker stands, then a sprinting full hit
			// and the Knockback enchantment push again, 0.5 a level, the way the attacker faces
			Vec3 away = new Vec3(bot.getX() - player.getX(), 0, bot.getZ() - player.getZ());
			if (away.lengthSqr() < 1.0E-4) away = player.getLookAngle().multiply(1, 0, 1);
			push(bot, 0.4, away);
			int extra = (player.isSprinting() && charge > 0.9f ? 1 : 0) + knockbackLevel(weapon);
			if (extra > 0) {
				float yaw = player.getYRot() * Mth.DEG_TO_RAD;
				push(bot, extra * 0.5, new Vec3(-Mth.sin(yaw), 0, Mth.cos(yaw)));
			}
		}
		if (bot.getHealth() <= 0) {
			mc.level.playLocalSound(bot.getX(), bot.getY(), bot.getZ(), SoundEvents.PLAYER_DEATH, SoundSource.PLAYERS, 1, 1, false);
			ModuleManager.KILL_EFFECT.play(bot.position());
			finishCombo(bot, true);
		}
	}

	/** LivingEntity.knockback: half the motion so far plus the push, and a hop of up to 0.4 from the ground. */
	private static void push(Bot bot, double strength, Vec3 direction) {
		Vec3 along = direction.normalize().scale(strength);
		double up = bot.onGround() ? Math.min(0.4, bot.motion.y / 2 + strength) : bot.motion.y;
		bot.motion = new Vec3(bot.motion.x / 2 + along.x, up, bot.motion.z / 2 + along.z);
	}

	private int knockbackLevel(ItemStack weapon) {
		var enchantment = mc.level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.KNOCKBACK);
		return enchantment.map(e -> EnchantmentHelper.getItemEnchantmentLevel(e, weapon)).orElse(0);
	}

	private void finishCombo(Bot bot, boolean killed) {
		if (stats.get() && bot.hits > 0) {
			float secs = Math.max(0.05f, (bot.lastHitAt - bot.comboStart) / 1000f);
			String text = L.tr(killed ? "aether.training_bot.killed" : "aether.training_bot.combo",
				killed ? "Bot down: %d hits, %.1f damage in %.1fs (%.1f/s)" : "Combo: %d hits, %.1f damage in %.1fs (%.1f/s)",
				bot.hits, bot.comboDamage, secs, bot.hits > 1 ? bot.comboDamage / secs : bot.comboDamage);
			dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.CLIENT, text);
		}
		bot.hits = 0;
		bot.comboDamage = 0;
		bot.setHealth(bot.getMaxHealth());
	}

	@Override
	public void onTick() {
		long now = System.currentTimeMillis();
		for (Bot b : bots()) {
			if (b.hits > 0 && now - b.lastHitAt > regen.get() * 1000) finishCombo(b, false);
			if (b.motion != Vec3.ZERO) {
				b.move(net.minecraft.world.entity.MoverType.SELF, b.motion);
				// air drag and gravity in the air, ground friction once landed
				double friction = b.onGround() ? 0.546 : 0.91;
				double y = b.onGround() && b.motion.y <= 0 ? 0 : (b.motion.y - 0.08) * 0.98;
				b.motion = new Vec3(b.motion.x * friction, y, b.motion.z * friction);
				if (b.onGround() && b.motion.horizontalDistanceSqr() < 1.0E-4) b.motion = Vec3.ZERO;
			}
		}
	}

	@Override
	public void onDisable() {
		removeAll();
	}
}
