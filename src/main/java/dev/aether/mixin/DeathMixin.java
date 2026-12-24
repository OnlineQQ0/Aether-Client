package dev.aether.mixin;

import dev.aether.util.Deaths;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatKillPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The signs of the player's death, each where the game already works on it on its own thread. */
@Mixin(ClientPacketListener.class)
public abstract class DeathMixin {
	/** Known to be about this player here, and neither the death screen nor an instant respawn has started yet. */
	@Inject(method = "handlePlayerCombatKill", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;shouldShowDeathScreen()Z"))
	private void aether$killed(ClientboundPlayerCombatKillPacket packet, CallbackInfo ci) {
		Deaths.onKilled(packet.message());
	}

	@Inject(method = "handleSetHealth", at = @At("TAIL"))
	private void aether$health(ClientboundSetHealthPacket packet, CallbackInfo ci) {
		Deaths.onHealth(packet.getHealth());
	}

	@Inject(method = "handleRespawn", at = @At("TAIL"))
	private void aether$respawned(ClientboundRespawnPacket packet, CallbackInfo ci) {
		Deaths.onRespawn();
	}
}
