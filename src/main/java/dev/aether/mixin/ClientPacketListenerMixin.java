package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.aether.module.ModuleManager;
import dev.aether.util.InventoryUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.particles.ExplosionParticleInfo;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.protocol.game.*;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Packet handlers run twice: once on the network thread (which only re-schedules them) and once on the
 * client thread. Everything here only acts on the client thread pass.
 */
@Mixin(ClientPacketListener.class)
public class ClientPacketListenerMixin {
	/** The server's clock, for the server lag counter; at the end, where it already runs on the game thread. */
	@Inject(method = "handleSetTime", at = @At("TAIL"))
	private void aether$serverClock(net.minecraft.network.protocol.game.ClientboundSetTimePacket packet, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		dev.aether.util.ServerLag.onTime(packet.gameTime());
	}

	/** A proxy moving the player to another server only sends a respawn: start counting that server afresh. */
	@Inject(method = "handleRespawn", at = @At("TAIL"))
	private void aether$serverChange(net.minecraft.network.protocol.game.ClientboundRespawnPacket packet, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		dev.aether.util.ServerLag.reset();
	}

	/** A particle packet with a huge count stalls the game for seconds spawning them one by one. */
	@com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "handleParticleEvent", at = @At(value = "INVOKE", target = "Lnet/minecraft/network/protocol/game/ClientboundLevelParticlesPacket;getCount()I"))
	private int aether$particleCap(int count) {
		return ModuleManager.PROTECTION != null && ModuleManager.PROTECTION.limits() ? Math.min(count, 1000) : count;
	}

	/** Explosion knockback no real explosion gives flings the player out of the world. */
	@com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "handleExplosion", at = @At(value = "INVOKE", target = "Lnet/minecraft/network/protocol/game/ClientboundExplodePacket;playerKnockback()Ljava/util/Optional;"))
	private java.util.Optional<Vec3> aether$knockbackCap(java.util.Optional<Vec3> knockback) {
		if (ModuleManager.PROTECTION == null || !ModuleManager.PROTECTION.limits()) return knockback;
		return knockback.map(push -> push.lengthSqr() > 100 ? push.normalize().scale(10) : push);
	}

	@com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "handleExplosion", at = @At(value = "INVOKE", target = "Lnet/minecraft/network/protocol/game/ClientboundExplodePacket;blockCount()I"))
	private int aether$explosionBlocksCap(int count) {
		return ModuleManager.PROTECTION != null && ModuleManager.PROTECTION.limits() ? Math.min(count, 2000) : count;
	}

	/** Totem Flash: a light in place of the particles and of the totem over the screen. */
	@WrapWithCondition(method = "handleEntityEvent", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/particle/ParticleEngine;createTrackingEmitter(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/particles/ParticleOptions;I)V"))
	private boolean aether$totemParticles(ParticleEngine particles, Entity entity, ParticleOptions kind, int ticks) {
		return !ModuleManager.TOTEM_FLASH.replaces(entity);
	}

	@WrapWithCondition(method = "handleEntityEvent", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;displayItemActivation(Lnet/minecraft/world/item/ItemStack;)V"))
	private boolean aether$totemOverScreen(GameRenderer renderer, ItemStack totem) {
		return !ModuleManager.TOTEM_FLASH.replaces(Minecraft.getInstance().player);
	}

	/** Clean Explosions: a flash and a wave in place of the smoke, and no block dust. */
	@WrapWithCondition(method = "handleExplosion", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"))
	private boolean aether$explosionSprite(ClientLevel level, ParticleOptions sprite, double x, double y, double z, double dx, double dy, double dz, @Local(argsOnly = true) ClientboundExplodePacket packet) {
		return !ModuleManager.EXPLOSIONS.onExplosion(sprite, packet.center(), packet.radius());
	}

	@WrapWithCondition(method = "handleExplosion", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;trackExplosionEffects(Lnet/minecraft/world/phys/Vec3;FILnet/minecraft/util/random/WeightedList;)V"))
	private boolean aether$explosionDust(ClientLevel level, Vec3 center, float radius, int blocks, WeightedList<ExplosionParticleInfo> dust,
			@Local(argsOnly = true) net.minecraft.network.protocol.game.ClientboundExplodePacket packet) {
		return !ModuleManager.EXPLOSIONS.hidesDust(packet.explosionParticle());
	}

	@WrapOperation(method = "handleDamageEvent", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;handleDamageEvent(Lnet/minecraft/world/damagesource/DamageSource;)V"))
	private void aether$damage(Entity entity, DamageSource source, Operation<Void> original) {
		Minecraft mc = Minecraft.getInstance();
		if (source.is(DamageTypes.ARROW) && source.getEntity() == mc.player && entity != mc.player) ModuleManager.ARROW_FIX.onArrowHit();
		if (entity == mc.player) dev.aether.util.Deaths.onDamage(source);
		if (source.getEntity() == mc.player) {
			ModuleManager.AUTO_GG.onHit(entity);
			ModuleManager.DAMAGE_NUMBERS.onHit(entity);
			ModuleManager.HIT_EFFECTS.onHit(entity);
			ModuleManager.KILL_EFFECT.onHit(entity);
		}
		if (ModuleManager.HIT_REG.onServerDamage(entity, source.getEntity())) return;
		original.call(entity, source);
	}

	@Inject(method = "handleAnimate", at = @At("HEAD"), cancellable = true)
	private void aether$animate(ClientboundAnimatePacket packet, CallbackInfo ci) {
		Minecraft mc = Minecraft.getInstance();
		if (!mc.isSameThread() || mc.level == null || packet.getAction() != ClientboundAnimatePacket.CRITICAL_HIT) return;
		if (ModuleManager.HIT_REG.isCritParticleFor(mc.level.getEntity(packet.getId()))) ci.cancel();
	}

	@Inject(method = "handleSoundEvent", at = @At("HEAD"), cancellable = true)
	private void aether$sound(ClientboundSoundPacket packet, CallbackInfo ci) {
		if (!Minecraft.getInstance().isSameThread()) return;
		if (ModuleManager.HIT_REG.isOwnAttackSound(packet.getSound().value())
			&& ModuleManager.HIT_REG.shouldDropServerFeedback(new Vec3(packet.getX(), packet.getY(), packet.getZ()))) {
			ci.cancel();
		}
	}

	@Inject(method = "handleGameEvent", at = @At("HEAD"))
	private void aether$gameEvent(ClientboundGameEventPacket packet, CallbackInfo ci) {
		if (Minecraft.getInstance().isSameThread() && packet.getEvent() == ClientboundGameEventPacket.PLAY_ARROW_HIT_SOUND) {
			ModuleManager.ARROW_FIX.onArrowHitPlayer();
		}
	}

	@Inject(method = "handleEntityEvent", at = @At("HEAD"))
	private void aether$entityEvent(ClientboundEntityEventPacket packet, CallbackInfo ci) {
		Minecraft mc = Minecraft.getInstance();
		if (!mc.isSameThread() || mc.level == null) return;
		if (!(packet.getEntity(mc.level) instanceof net.minecraft.world.entity.player.Player player)) return;
		switch (packet.getEventId()) {
			case 35 -> {
				ModuleManager.TOTEM_POPS.onPop(player);
				ModuleManager.TOTEM_FLASH.onPop(player);
				if (player == mc.player) dev.aether.util.Chime.TOTEM_SELF.play();
			}
			case 3 -> ModuleManager.TOTEM_POPS.onDeath(player);
			case 30 -> ModuleManager.SHIELD_INDICATOR.onShieldDisabled(player);
		}
	}

	@Inject(method = "handlePlayerInfoUpdate", at = @At("TAIL"))
	private void aether$playerJoined(ClientboundPlayerInfoUpdatePacket packet, CallbackInfo ci) {
		if (!Minecraft.getInstance().isSameThread() || !packet.actions().contains(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER)) return;
		for (ClientboundPlayerInfoUpdatePacket.Entry e : packet.newEntries()) {
			if (e.profile() != null) ModuleManager.FRIEND_ALERTS.onJoin(e.profile().name());
		}
	}

	@Inject(method = "handlePlayerInfoRemove", at = @At("HEAD"))
	private void aether$playerLeft(ClientboundPlayerInfoRemovePacket packet, CallbackInfo ci) {
		if (!Minecraft.getInstance().isSameThread()) return;
		ClientPacketListener self = (ClientPacketListener) (Object) this;
		for (java.util.UUID id : packet.profileIds()) {
			var info = self.getPlayerInfo(id);
			if (info != null) ModuleManager.FRIEND_ALERTS.onLeave(info.getProfile().name());
		}
	}

	@Inject(method = "handleContainerSetSlot", at = @At("TAIL"))
	private void aether$setSlot(ClientboundContainerSetSlotPacket packet, CallbackInfo ci) {
		if (packet.getContainerId() == 0 && packet.getSlot() == InventoryUtil.OFFHAND_MENU_SLOT) ModuleManager.TOTEM_FIX.onServerOffhand();
	}

	@Inject(method = "handleSetPlayerInventory", at = @At("TAIL"))
	private void aether$setPlayerInventory(ClientboundSetPlayerInventoryPacket packet, CallbackInfo ci) {
		if (packet.slot() == 40) ModuleManager.TOTEM_FIX.onServerOffhand();
	}

	@Inject(method = "handleContainerContent", at = @At("TAIL"))
	private void aether$content(ClientboundContainerSetContentPacket packet, CallbackInfo ci) {
		if (packet.containerId() == 0) ModuleManager.TOTEM_FIX.onServerOffhand();
		else ModuleManager.CHEST_MEMORY.onContents(packet.containerId());
	}
}
