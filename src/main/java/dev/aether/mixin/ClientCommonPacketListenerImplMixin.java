package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import dev.aether.util.InventoryUtil;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.aether.AetherClient;
import dev.aether.util.ClientGuard;
import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.net.URL;

/** Watches outgoing packets that change the offhand or close a container. */
@Mixin(ClientCommonPacketListenerImpl.class)
public class ClientCommonPacketListenerImplMixin {
	@Shadow
	@Final
	protected Connection connection;

	/**
	 * A pack address on the player's own machine or home network lets the server probe what runs there. Such a pack is
	 * refused as an invalid address, unless the server itself is local (a LAN game or one's own test server).
	 */
	@WrapOperation(method = "handleResourcePackPush", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientCommonPacketListenerImpl;parseResourcePackUrl(Ljava/lang/String;)Ljava/net/URL;"))
	private URL aether$noInsidePacks(String address, Operation<URL> original) {
		URL url = original.call(address);
		if (url == null || ModuleManager.PROTECTION == null || !ModuleManager.PROTECTION.blockInsidePacks()) return url;
		if (connection.isMemoryConnection() || ClientGuard.isInside(connection.getRemoteAddress()) || !ClientGuard.pointsInside(url)) return url;
		AetherClient.LOG.warn("Refused a server resource pack at a local address: {}", url.getHost());
		return null;
	}

	@Inject(method = "send", at = @At("HEAD"))
	private void aether$onSend(Packet<?> packet, CallbackInfo ci) {
		if (packet instanceof ServerboundPlayerActionPacket action && action.getAction() == ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND) {
			ModuleManager.TOTEM_FIX.markPending(true);
		} else if (packet instanceof ServerboundContainerClickPacket click && click.containerId() == 0
			&& (click.changedSlots().containsKey(InventoryUtil.OFFHAND_MENU_SLOT) || click.buttonNum() == InventoryUtil.OFFHAND_SWAP_BUTTON)) {
			ModuleManager.TOTEM_FIX.markPending(false);
		} else if (packet instanceof ServerboundContainerClosePacket && !dev.aether.util.Resync.closing) {
			ModuleManager.SLOT_FIX.onContainerClosed();
		}
	}
}
