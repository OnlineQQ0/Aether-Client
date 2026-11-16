package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.util.NetUtil;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Arrow unregs. The server counts bow charge with its own ticks, starting when it receives the use packet.
 * With jitter it can count fewer ticks than the client did, so a quick spam shot is dropped entirely
 * (under 3 ticks no arrow is fired) and a "full" shot leaves as a weaker, non-critical arrow.
 * We hold the release back for the few ticks needed for the server to reach the same charge.
 * Arrows that hit a target during its hurt cooldown bounce off; optionally the release waits for that too.
 */
public class ArrowFix extends Module {
	private final BoolSetting chargeSync = bool("charge_sync", "Charge sync", true);
	private final NumberSetting buffer = number("buffer", "Jitter buffer", 1, 0, 4, 1, " ticks");
	private final BoolSetting pingScale = bool("ping_scale", "Scale buffer with ping", true);
	private final BoolSetting fullChargeGuard = bool("full_charge", "Full charge guard", true);
	private final NumberSetting fullFrom = number("full_from", "Guard from", 16, 10, 19, 1, " ticks");
	private final BoolSetting crossbowSync = bool("crossbow_sync", "Crossbow load sync", true);
	private final BoolSetting hurtGuard = bool("hurt_guard", "Wait out hurt cooldown", false);
	private final BoolSetting hitSound = bool("hit_sound", "Hit sound on any target", false);
	private final NumberSetting maxHold = number("max_hold", "Max hold", 8, 1, 20, 1, " ticks");

	private int heldFor;
	public int confirmedHits;

	public ArrowFix() {
		super("arrow_fix", "Arrow Fix", "Bow shots the server actually counts", Category.COMBAT, "bow");
	}

	private int bufferTicks() {
		int extra = pingScale.get() ? NetUtil.ping() / 100 : 0;
		return buffer.intValue() + Math.min(extra, 3);
	}

	/** Called when vanilla wants to release the item in use. Return true to keep holding it for now. */
	public boolean shouldHoldRelease(Player player) {
		if (!isEnabled()) return false;
		ItemStack stack = player.getUseItem();
		int ticks = player.getTicksUsingItem();
		boolean hold = false;

		if (stack.getItem() instanceof BowItem) {
			int minimum = 3 + bufferTicks();
			if (chargeSync.get() && ticks < minimum) hold = true;
			if (fullChargeGuard.get() && ticks >= fullFrom.intValue() && ticks < BowItem.MAX_DRAW_DURATION + bufferTicks()) hold = true;
			if (hurtGuard.get() && targetStillHurt(player, ticks)) hold = true;
		} else if (stack.getItem() instanceof CrossbowItem && crossbowSync.get() && !CrossbowItem.isCharged(stack)) {
			int needed = CrossbowItem.getChargeDuration(stack, player);
			if (ticks >= needed - 2 && ticks < needed + bufferTicks()) hold = true;
		}

		if (!hold) {
			heldFor = 0;
			return false;
		}
		if (++heldFor > maxHold.intValue()) {
			heldFor = 0;
			return false;
		}
		return true;
	}

	private boolean targetStillHurt(Player player, int ticks) {
		HitResult hit = mc.hitResult;
		Entity target = hit instanceof EntityHitResult e ? e.getEntity() : null;
		if (!(target instanceof LivingEntity living)) return false;
		float velocity = BowItem.getPowerForTime(ticks) * 3.0f;
		if (velocity <= 0) return false;
		int flightTicks = (int) Math.ceil(player.distanceTo(target) / velocity);
		return living.hurtTime > flightTicks + 1;
	}

	/** The server told us one of our arrows hit a player. */
	public void onArrowHitPlayer() {
		confirmedHits++;
	}

	/** One of our arrows damaged something (player or mob); vanilla only dings for players. */
	public void onArrowHit() {
		if (isEnabled() && hitSound.get()) mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.6f, 0.35f));
	}
}
