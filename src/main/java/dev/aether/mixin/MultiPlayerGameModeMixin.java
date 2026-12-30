package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;

@Mixin(MultiPlayerGameMode.class)
public class MultiPlayerGameModeMixin {
	/** Training bots exist only here: hits and clicks on them never reach the server. */
	@Inject(method = "attack", at = @At("HEAD"), cancellable = true)
	private void aether$hitBot(Player player, Entity entity, CallbackInfo ci) {
		if (!ModuleManager.TRAINING_BOT.isBot(entity)) return;
		ModuleManager.TRAINING_BOT.onHit(entity);
		ci.cancel();
	}

	@Inject(method = "interact", at = @At("HEAD"), cancellable = true)
	private void aether$useBot(Player player, Entity entity, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
		if (ModuleManager.TRAINING_BOT.isBot(entity)) cir.setReturnValue(InteractionResult.PASS);
	}

	@Inject(method = "interactAt", at = @At("HEAD"), cancellable = true)
	private void aether$useBotAt(Player player, Entity entity, net.minecraft.world.phys.EntityHitResult hit, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
		if (ModuleManager.TRAINING_BOT.isBot(entity)) cir.setReturnValue(InteractionResult.PASS);
	}

	@Inject(method = "attack", at = @At("HEAD"))
	private void aether$onAttack(Player player, Entity entity, CallbackInfo ci) {
		ModuleManager.HIT_REG.onAttack(player, entity);
		if (entity instanceof Player && !ModuleManager.TRAINING_BOT.isBot(entity)) dev.aether.util.Combat.blow();
		ModuleManager.AUTO_GG.onHit(entity);
		ModuleManager.DAMAGE_NUMBERS.onHit(entity);
		ModuleManager.KILL_EFFECT.onHit(entity);
		ModuleManager.SWING_TRAIL.onAttack(player, entity);
	}

	@Inject(method = "useItem", at = @At("HEAD"), cancellable = true)
	private void aether$friendlyThrow(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
		if (ModuleManager.FRIENDLY_FIRE.refuseUse()) cir.setReturnValue(InteractionResult.FAIL);
		else dev.aether.util.Cooldowns.used(player.getItemInHand(hand));
	}

	@Inject(method = "useItemOn", at = @At("HEAD"))
	private void aether$useOn(net.minecraft.client.player.LocalPlayer player, InteractionHand hand, net.minecraft.world.phys.BlockHitResult hit, CallbackInfoReturnable<InteractionResult> cir) {
		dev.aether.util.Cooldowns.used(player.getItemInHand(hand));
	}

	@Inject(method = "handleInventoryMouseClick", at = @At("HEAD"))
	private void aether$menuClick(int container, int slot, int button, net.minecraft.world.inventory.ClickType type, Player player, CallbackInfo ci) {
		ModuleManager.SERVER_SHORTCUTS.onClick(slot);
	}

	/** Block Outline: the fill shows how far one's own mining has got; cracks other players make come another way. */
	@ModifyArg(method = "continueDestroyBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;destroyBlockProgress(ILnet/minecraft/core/BlockPos;I)V"), index = 2)
	private int aether$noCracks(int stage) {
		return ModuleManager.BLOCK_OUTLINE.replacesCracks() ? -1 : stage;
	}

	@Inject(method = "releaseUsingItem", at = @At("HEAD"), cancellable = true)
	private void aether$holdRelease(Player player, CallbackInfo ci) {
		if (ModuleManager.ARROW_FIX.shouldHoldRelease(player) || ModuleManager.FRIENDLY_FIRE.holdRelease()) ci.cancel();
	}
}
