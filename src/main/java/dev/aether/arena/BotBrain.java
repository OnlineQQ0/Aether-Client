package dev.aether.arena;

import dev.aether.arena.ArenaSettings.Skill;
import dev.aether.arena.ArenaSettings.Style;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.List;
import java.util.function.Predicate;

/**
 * How a bot fights, one server tick at a time. It sees the player as they were a reaction time ago, turns toward them
 * at a limited speed with an aim error that drifts, and lands a hit only if its own line of sight crosses the
 * player's box within reach, so a poor aim really misses. The rest (strafing, w-tap, shield, healing, backing off)
 * is chance per tick scaled by the skill, plus a few moves of its own for each style.
 */
final class BotBrain {
	/** The player as the bot saw them on one tick. */
	private record Seen(Vec3 pos, Vec3 motion, boolean blocking, float charge) {
	}

	private enum MaceState {GROUND, LAUNCHED}

	private final ArenaBot bot;
	private final ArenaSession session;
	private final Style style;
	private final Skill skill;
	private final RandomSource random;
	private final ArrayDeque<Seen> memory = new ArrayDeque<>();

	private float yawError, pitchError;
	private int strafeDir = 1, strafeTicks, wtapTicks, retreatTicks, shieldTicks, itemCooldown, crystalCooldown, spamCooldown;
	private float chargeGoal;
	private boolean eating;
	private MaceState mace = MaceState.GROUND;

	BotBrain(ArenaBot bot, ArenaSession session) {
		this.bot = bot;
		this.session = session;
		this.style = session.settings().style;
		this.skill = session.settings().skill;
		this.random = bot.getRandom();
		this.strafeDir = random.nextBoolean() ? 1 : -1;
		nextChargeGoal();
	}

	void tick() {
		ServerPlayer target = session.target();
		bot.setJumping(false);
		if (!session.fighting() || target == null || !target.isAlive()) {
			idle();
			return;
		}
		if (session.settings().preset == ArenaSettings.Preset.DUMMY) {
			idle();
			lookStraightAt(target.getEyePosition());
			return;
		}
		Seen seen = perceive(target);
		if (seen == null) return;
		double distance = bot.position().distanceTo(target.position());
		countDown();

		boolean busy = keepTotem() || heal(seen, distance) || styleMove(target, seen, distance);
		aimAt(seen.pos.add(0, target.getBbHeight() * 0.7, 0).add(seen.motion.scale(skill.aim * 2)));
		move(target, seen, distance);
		if (!busy) shield(seen, distance);
		// a raised shield comes down for a swing; eating or throwing doesn't
		if (!busy && (!bot.isUsingItem() || isShielding())) melee(target, seen);
	}

	private void idle() {
		bot.xxa = 0;
		bot.zza = 0;
		bot.setSprinting(false);
		if (bot.isUsingItem()) bot.stopUsingItem();
		memory.clear();
	}

	private void countDown() {
		if (strafeTicks > 0) strafeTicks--;
		if (wtapTicks > 0) wtapTicks--;
		if (retreatTicks > 0) retreatTicks--;
		if (itemCooldown > 0) itemCooldown--;
		if (crystalCooldown > 0) crystalCooldown--;
		if (spamCooldown > 0) spamCooldown--;
		if (shieldTicks > 0 && --shieldTicks == 0 && isShielding()) bot.stopUsingItem();
		if (eating && !bot.isUsingItem()) {
			eating = false;
			selectWeapon();
		}
	}

	/** Remembers what the player does now and returns what the bot has had time to notice. */
	private Seen perceive(ServerPlayer target) {
		memory.addLast(new Seen(target.position(), target.getDeltaMovement(), target.isBlocking(), target.getAttackStrengthScale(0.5f)));
		int delay = skill.reactionTicks();
		while (memory.size() > delay + 1) memory.removeFirst();
		return memory.size() > delay ? memory.peekFirst() : null;
	}

	// ---------------------------------------------------------------- looking

	/** Turns toward a point at the skill's speed, off by an error that wanders like a hand that isn't steady. */
	private void aimAt(Vec3 point) {
		float spread = (1 - skill.aim) * 9;
		yawError = yawError * 0.85f + (float) random.nextGaussian() * spread * 0.4f;
		pitchError = pitchError * 0.85f + (float) random.nextGaussian() * spread * 0.25f;
		Vec3 eye = bot.getEyePosition();
		Vec3 to = point.subtract(eye);
		float yaw = (float) (Mth.atan2(to.z, to.x) * Mth.RAD_TO_DEG) - 90 + yawError;
		float pitch = (float) -(Mth.atan2(to.y, to.horizontalDistance()) * Mth.RAD_TO_DEG) + pitchError;
		float maxTurn = 12 + skill.aim * 48;
		turn(yaw, pitch, maxTurn);
	}

	private void turn(float yaw, float pitch, float maxTurn) {
		float dy = Mth.clamp(Mth.wrapDegrees(yaw - bot.getYRot()), -maxTurn, maxTurn);
		float dp = Mth.clamp(pitch - bot.getXRot(), -maxTurn, maxTurn);
		look(bot.getYRot() + dy, Mth.clamp(bot.getXRot() + dp, -90, 90));
	}

	private void look(float yaw, float pitch) {
		bot.setYRot(yaw);
		bot.setXRot(pitch);
		bot.setYHeadRot(yaw);
	}

	private void lookStraightAt(Vec3 point) {
		Vec3 to = point.subtract(bot.getEyePosition());
		look((float) (Mth.atan2(to.z, to.x) * Mth.RAD_TO_DEG) - 90, (float) -(Mth.atan2(to.y, to.horizontalDistance()) * Mth.RAD_TO_DEG));
	}

	/** True when the bot's line of sight crosses the player's box within its reach. */
	private boolean onTarget(ServerPlayer target) {
		Vec3 eye = bot.getEyePosition();
		AABB box = target.getBoundingBox();
		if (box.contains(eye)) return true;
		return box.clip(eye, eye.add(bot.getViewVector(1).scale(bot.entityInteractionRange()))).isPresent();
	}

	// ---------------------------------------------------------------- moving

	private void move(ServerPlayer target, Seen seen, double distance) {
		float forward, side = 0;
		if (style == Style.MACE && mace == MaceState.LAUNCHED) {
			// in the air: drift over the player and drop on them
			bot.zza = horizontal(target.position()) > 0.8 ? 1 : 0;
			bot.xxa = 0;
			bot.setSprinting(false);
			return;
		}
		if (retreatTicks > 0) forward = -1;
		else if (style == Style.CRYSTAL && distance < 3.5 && skill.dodge > 0.4f) forward = -0.6f;
		else if (distance > 2.6) forward = 1;
		else forward = distance > 1.6 ? 0.4f : 0;
		if (wtapTicks > 0) forward = 0;

		if (distance < 7 && skill.strafe > 0) {
			if (strafeTicks == 0 || bot.horizontalCollision && random.nextFloat() < 0.5f) {
				strafeDir = -strafeDir;
				// a good player changes direction often and unevenly
				strafeTicks = 8 + random.nextInt(Math.max(1, Math.round(40 * (1 - skill.strafe) + 8)));
			}
			side = strafeDir * skill.strafe;
		}
		if (nearWall() && forward < 0) {
			forward = 0;
			side = strafeDir;
		}
		if (bot.isUsingItem()) {
			forward *= 0.2f;
			side *= 0.2f;
		}
		bot.zza = forward;
		bot.xxa = side;
		bot.setSprinting(forward > 0.8f && !bot.isUsingItem());
		if (bot.onGround() && bot.horizontalCollision && forward > 0) bot.setJumping(true);
		// closing a long gap by sprint jumping
		if (bot.onGround() && distance > 6 && forward > 0.8f && random.nextFloat() < skill.strafe * 0.3f) bot.setJumping(true);
		dodge(target, seen, distance);
	}

	private boolean nearWall() {
		double edge = ArenaMaps.RADIUS - 1.5;
		return Math.abs(bot.getX()) > edge || Math.abs(bot.getZ()) > edge;
	}

	private void dodge(ServerPlayer target, Seen seen, double distance) {
		if (skill.dodge <= 0 || retreatTicks > 0) return;
		boolean threat = distance < 3.6 && seen.charge > 0.9f;
		if (style == Style.MACE) threat |= seen.pos.y - bot.getY() > 2 && seen.motion.y < 0 && horizontal(seen.pos) < 4;
		if (style == Style.CRYSTAL) threat |= crystalNear(bot.position(), 3.5) != null;
		if (!threat || random.nextFloat() > skill.dodge * 0.12f) return;
		retreatTicks = 3 + random.nextInt(5);
		strafeDir = -strafeDir;
		strafeTicks = 10;
	}

	private double horizontal(Vec3 point) {
		return Math.sqrt(Mth.square(point.x - bot.getX()) + Mth.square(point.z - bot.getZ()));
	}

	// ---------------------------------------------------------------- hitting

	private void melee(ServerPlayer target, Seen seen) {
		if (style == Style.MACE && mace == MaceState.LAUNCHED) return;
		selectWeapon();
		if ((style == Style.SWORD || style == Style.OP || style == Style.SMP || style == Style.UHC) && seen.blocking) {
			int axe = hotbar(s -> s.is(ItemTags.AXES));
			if (axe >= 0) select(axe);
		}
		double reach = bot.entityInteractionRange() + 0.4;
		if (bot.position().distanceTo(target.position()) > reach + 1) return;
		if (style == Style.SPAM) {
			if (spamCooldown > 0) return;
			float cps = 5 + skill.timing * 9;
			spamCooldown = Math.max(1, Math.round(20 / (cps + (float) random.nextGaussian())));
			swing(target);
			return;
		}
		if (bot.getAttackStrengthScale(0.5f) < chargeGoal) return;
		// a crit: jump when charged and swing on the way down
		boolean wantsCrit = style == Style.SWORD && random.nextFloat() < skill.timing * 0.8f;
		if (wantsCrit && bot.onGround()) {
			bot.setJumping(true);
			return;
		}
		if (wantsCrit && bot.getDeltaMovement().y > 0) return;
		swing(target);
		nextChargeGoal();
	}

	private void swing(ServerPlayer target) {
		if (isShielding()) bot.stopUsingItem();
		bot.swing(InteractionHand.MAIN_HAND);
		if (onTarget(target)) {
			bot.attack(target);
			if (random.nextFloat() < skill.wtap) wtapTicks = 1 + random.nextInt(2);
		} else {
			bot.resetAttackStrengthTicker();
		}
	}

	/** How charged the next swing waits to be: near full for a skilled bot, early and uneven for a weak one. */
	private void nextChargeGoal() {
		chargeGoal = Mth.clamp(0.5f + skill.timing * 0.5f - random.nextFloat() * 0.25f * (1 - skill.timing), 0.3f, 1);
	}

	private void selectWeapon() {
		if (eating) return;
		Predicate<ItemStack> weapon = switch (style) {
			case MACE -> s -> s.is(ItemTags.SWORDS);
			case SWORD, SPAM, CRYSTAL, POTION, NETH_POT, OP, SMP, UHC -> s -> s.is(ItemTags.SWORDS);
		};
		int slot = hotbar(weapon);
		if (slot >= 0) select(slot);
	}

	// ---------------------------------------------------------------- shield

	private boolean isShielding() {
		return bot.isUsingItem() && bot.getUseItem().has(DataComponents.BLOCKS_ATTACKS);
	}

	private void shield(Seen seen, double distance) {
		ItemStack offhand = bot.getOffhandItem();
		if (!offhand.has(DataComponents.BLOCKS_ATTACKS) || bot.getCooldowns().isOnCooldown(offhand) || bot.isUsingItem()) return;
		boolean incoming = distance < 4 && seen.charge > 0.85f && bot.getAttackStrengthScale(0.5f) < chargeGoal;
		if (style == Style.MACE) incoming |= seen.pos.y - bot.getY() > 1.5 && seen.motion.y < 0 && horizontal(seen.pos) < 3;
		if (!incoming || random.nextFloat() > skill.shield * 0.3f) return;
		useItem(InteractionHand.OFF_HAND);
		shieldTicks = 6 + random.nextInt(10);
	}

	// ---------------------------------------------------------------- healing

	private boolean heal(Seen seen, double distance) {
		if (eating) return true;
		if (skill.heal <= 0 || itemCooldown > 0 || bot.isUsingItem()) return false;
		float healAt = 4 + skill.heal * 8;
		if (bot.getHealth() + bot.getAbsorptionAmount() >= healAt) return false;
		if (style == Style.POTION || style == Style.NETH_POT) return throwPotion(s -> isPotion(s, MobEffects.INSTANT_HEALTH));
		// the enchanted apple is kept for when it's close
		boolean critical = bot.getHealth() + bot.getAbsorptionAmount() < healAt * 0.6f;
		int apple = critical ? hotbar(s -> s.is(Items.ENCHANTED_GOLDEN_APPLE)) : -1;
		if (apple < 0) apple = hotbar(s -> s.is(Items.GOLDEN_APPLE) || s.is(Items.ENCHANTED_GOLDEN_APPLE));
		boolean offhand = apple < 0 && bot.getOffhandItem().is(Items.GOLDEN_APPLE);
		if (apple < 0 && !offhand || bot.hasEffect(MobEffects.REGENERATION)) return false;
		if (offhand) useItem(InteractionHand.OFF_HAND);
		else {
			select(apple);
			useItem(InteractionHand.MAIN_HAND);
		}
		eating = bot.isUsingItem();
		// a careful bot backs off to eat
		if (eating && random.nextFloat() < skill.dodge) retreatTicks = 25;
		itemCooldown = 10;
		return eating;
	}

	private static boolean isPotion(ItemStack stack, net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> effect) {
		PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
		if (contents == null) return false;
		for (var instance : contents.getAllEffects()) if (instance.getEffect().equals(effect)) return true;
		return false;
	}

	/** Splashes itself with an effect it has run out of. */
	private boolean buff(net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> effect) {
		if (bot.hasEffect(effect) || itemCooldown > 0 || bot.isUsingItem()) return false;
		return throwPotion(s -> isPotion(s, effect));
	}

	/** Throws a splash potion at its own feet, taking one from the inventory into the hotbar if none is there. */
	private boolean throwPotion(Predicate<ItemStack> potion) {
		int slot = hotbar(potion);
		if (slot < 0) {
			Inventory inventory = bot.getInventory();
			for (int i = Inventory.getSelectionSize(); i < Inventory.INVENTORY_SIZE; i++) {
				if (!potion.test(inventory.getItem(i))) continue;
				int free = emptyHotbarSlot();
				ItemStack moved = inventory.getItem(free);
				inventory.setItem(free, inventory.getItem(i));
				inventory.setItem(i, moved);
				// refilling the hotbar takes a moment
				itemCooldown = 4 + Math.round((1 - skill.heal) * 8);
				return true;
			}
			return false;
		}
		select(slot);
		look(bot.getYRot(), 90);
		useItem(InteractionHand.MAIN_HAND);
		itemCooldown = 5 + Math.round((1 - skill.heal) * 12);
		return true;
	}

	/** Puts a fresh totem in the off hand after one pops. */
	private boolean keepTotem() {
		// a shield or the apples in the off hand stay there; the totem is held only where the kit starts with one
		if (style != Style.CRYSTAL && style != Style.MACE && style != Style.NETH_POT || bot.getOffhandItem().is(Items.TOTEM_OF_UNDYING) || itemCooldown > 0) return false;
		Inventory inventory = bot.getInventory();
		for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
			if (!inventory.getItem(i).is(Items.TOTEM_OF_UNDYING)) continue;
			ItemStack held = bot.getOffhandItem();
			bot.setItemSlot(EquipmentSlot.OFFHAND, inventory.getItem(i));
			inventory.setItem(i, held);
			itemCooldown = skill.reactionTicks();
			return true;
		}
		return false;
	}

	// ---------------------------------------------------------------- styles

	private boolean styleMove(ServerPlayer target, Seen seen, double distance) {
		if (pearl(seen, distance)) return true;
		return switch (style) {
			case CRYSTAL -> crystal(target, distance);
			case MACE -> buff(MobEffects.STRENGTH) || buff(MobEffects.SPEED) || mace(target, distance);
			case POTION -> buff(MobEffects.SPEED) || buff(MobEffects.STRENGTH);
			case OP -> buff(MobEffects.STRENGTH) || buff(MobEffects.SPEED);
			case NETH_POT -> buff(MobEffects.STRENGTH) || buff(MobEffects.SPEED);
			case SMP -> buff(MobEffects.STRENGTH) || buff(MobEffects.SPEED) || buff(MobEffects.FIRE_RESISTANCE);
			case SWORD, SPAM, UHC -> false;
		};
	}

	/** Across a long gap, a pearl thrown in a high arc toward where the player was. */
	private boolean pearl(Seen seen, double distance) {
		if (distance < 10 || itemCooldown > 0 || bot.isUsingItem() || !bot.onGround()) return false;
		int slot = hotbar(s -> s.is(Items.ENDER_PEARL));
		if (slot < 0 || bot.getCooldowns().isOnCooldown(bot.getInventory().getItem(slot))) return false;
		if (random.nextFloat() > skill.timing * 0.05f) return false;
		Vec3 to = seen.pos.subtract(bot.getEyePosition());
		float yaw = (float) (Mth.atan2(to.z, to.x) * Mth.RAD_TO_DEG) - 90;
		// a pearl drops about a block over ten: lift the throw with the distance
		float pitch = (float) -(Mth.atan2(to.y, to.horizontalDistance()) * Mth.RAD_TO_DEG) - (float) distance * 0.9f;
		select(slot);
		look(yaw + yawError, pitch + pitchError);
		useItem(InteractionHand.MAIN_HAND);
		itemCooldown = 10;
		selectWeapon();
		return true;
	}

	/** Place a crystal by the player, then hit it; or hit one already standing near them. */
	private boolean crystal(ServerPlayer target, double distance) {
		if (crystalCooldown > 0 || distance > 7 || bot.isUsingItem()) return false;
		double reach = bot.blockInteractionRange();
		EndCrystal ready = crystalNear(target.position(), 4);
		if (ready != null && bot.getEyePosition().distanceTo(ready.position()) <= bot.entityInteractionRange() + 0.5) {
			// a careful bot doesn't blow itself up when low
			boolean selfRisk = ready.distanceTo(bot) < 3 && bot.getHealth() < 8;
			if (selfRisk && random.nextFloat() < skill.dodge) return false;
			lookStraightAt(ready.position().add(0, 0.5, 0));
			selectWeapon();
			bot.swing(InteractionHand.MAIN_HAND);
			bot.attack(ready);
			crystalCooldown = crystalDelay();
			return true;
		}
		int crystals = hotbar(s -> s.is(Items.END_CRYSTAL));
		if (crystals < 0) return false;
		BlockPos base = crystalBase(target, reach);
		if (base != null) {
			placeOn(base, crystals);
			crystalCooldown = crystalDelay();
			return true;
		}
		int obsidian = hotbar(s -> s.is(Items.OBSIDIAN));
		BlockPos floor = obsidianSpot(target, reach);
		if (obsidian < 0 || floor == null) return false;
		placeOn(floor, obsidian);
		crystalCooldown = crystalDelay();
		return true;
	}

	private int crystalDelay() {
		return 2 + Math.round((1 - skill.timing) * 12) + random.nextInt(3);
	}

	private EndCrystal crystalNear(Vec3 point, double radius) {
		List<EndCrystal> crystals = level().getEntitiesOfClass(EndCrystal.class, new AABB(point, point).inflate(radius));
		EndCrystal best = null;
		for (EndCrystal crystal : crystals) if (best == null || crystal.distanceToSqr(point) < best.distanceToSqr(point)) best = crystal;
		return best;
	}

	/** Obsidian or bedrock next to the player that a crystal can stand on, as close to them as the bot can reach. */
	private BlockPos crystalBase(ServerPlayer target, double reach) {
		BlockPos feet = target.blockPosition();
		BlockPos best = null;
		double bestScore = Double.MAX_VALUE;
		for (int dy = -1; dy <= 0; dy++) {
			for (int dx = -2; dx <= 2; dx++) {
				for (int dz = -2; dz <= 2; dz++) {
					BlockPos pos = feet.offset(dx, dy, dz);
					BlockState state = level().getBlockState(pos);
					if (!state.is(Blocks.OBSIDIAN) && !state.is(Blocks.BEDROCK)) continue;
					if (!level().isEmptyBlock(pos.above()) || !level().isEmptyBlock(pos.above(2))) continue;
					Vec3 top = Vec3.atBottomCenterOf(pos.above());
					if (bot.getEyePosition().distanceTo(top) > reach) continue;
					if (!level().getEntities(null, new AABB(pos.above()).expandTowards(0, 1, 0)).isEmpty()) continue;
					double score = top.distanceTo(target.position()) - top.distanceTo(bot.position()) * 0.3;
					if (score < bestScore) {
						bestScore = score;
						best = pos;
					}
				}
			}
		}
		return best;
	}

	/** The floor next to the player, where a block of obsidian would make room for a crystal. */
	private BlockPos obsidianSpot(ServerPlayer target, double reach) {
		BlockPos feet = target.blockPosition();
		Direction toBot = Direction.getApproximateNearest(bot.getX() - target.getX(), 0, bot.getZ() - target.getZ());
		for (Direction side : new Direction[]{toBot, toBot.getClockWise(), toBot.getCounterClockWise()}) {
			BlockPos floor = feet.relative(side).below();
			if (level().isEmptyBlock(floor) || !level().isEmptyBlock(floor.above()) || !level().isEmptyBlock(floor.above(2))) continue;
			if (!level().getEntities(null, new AABB(floor.above())).isEmpty()) continue;
			if (bot.getEyePosition().distanceTo(Vec3.atCenterOf(floor.above())) <= reach) return floor;
		}
		return null;
	}

	private void placeOn(BlockPos block, int slot) {
		Vec3 top = Vec3.atBottomCenterOf(block.above());
		select(slot);
		lookStraightAt(top);
		bot.swing(InteractionHand.MAIN_HAND);
		bot.gameMode.useItemOn(bot, level(), bot.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(top, Direction.UP, block, false));
	}

	/** A wind charge at its own feet throws it up; on the way down it smashes with the mace. */
	private boolean mace(ServerPlayer target, double distance) {
		if (mace == MaceState.LAUNCHED) {
			if (bot.onGround() && bot.getDeltaMovement().y <= 0) {
				mace = MaceState.GROUND;
				selectWeapon();
				return false;
			}
			select(smashMace());
			if (bot.getDeltaMovement().y < 0 && bot.fallDistance > 1.5 && onTarget(target)) {
				bot.swing(InteractionHand.MAIN_HAND);
				bot.attack(target);
			}
			return false;
		}
		if (!bot.onGround() || itemCooldown > 0 || distance < 1.5 || distance > 4.5 || bot.isUsingItem()) return false;
		int charges = hotbar(s -> s.is(Items.WIND_CHARGE));
		if (charges < 0 || bot.getCooldowns().isOnCooldown(bot.getInventory().getItem(charges))) return false;
		if (random.nextFloat() > skill.timing * 0.12f) return false;
		select(charges);
		look(bot.getYRot(), 90);
		bot.jumpFromGround();
		useItem(InteractionHand.MAIN_HAND);
		mace = MaceState.LAUNCHED;
		itemCooldown = 20;
		return true;
	}

	// ---------------------------------------------------------------- items

	private ServerLevel level() {
		return bot.level();
	}

	private int emptyHotbarSlot() {
		Inventory inventory = bot.getInventory();
		for (int i = 0; i < Inventory.getSelectionSize(); i++) if (inventory.getItem(i).isEmpty()) return i;
		return Inventory.getSelectionSize() - 1;
	}

	/** The mace for falling on someone: Density and Wind Burst, not the Breach one. */
	private int smashMace() {
		int slot = hotbar(s -> s.is(Items.MACE) && enchanted(s, net.minecraft.world.item.enchantment.Enchantments.DENSITY));
		return slot >= 0 ? slot : hotbar(s -> s.is(Items.MACE));
	}

	private static boolean enchanted(ItemStack stack, net.minecraft.resources.ResourceKey<net.minecraft.world.item.enchantment.Enchantment> key) {
		for (var holder : stack.getEnchantments().keySet()) if (holder.is(key)) return true;
		return false;
	}

	private int hotbar(Predicate<ItemStack> wanted) {
		Inventory inventory = bot.getInventory();
		int selected = inventory.getSelectedSlot();
		if (wanted.test(inventory.getItem(selected))) return selected;
		for (int i = 0; i < Inventory.getSelectionSize(); i++) if (wanted.test(inventory.getItem(i))) return i;
		return -1;
	}

	private void select(int slot) {
		if (slot < 0 || bot.getInventory().getSelectedSlot() == slot) return;
		if (bot.isUsingItem() && bot.getUsedItemHand() == InteractionHand.MAIN_HAND) bot.stopUsingItem();
		bot.getInventory().setSelectedSlot(slot);
	}

	private void useItem(InteractionHand hand) {
		bot.gameMode.useItem(bot, level(), bot.getItemInHand(hand), hand);
	}
}
