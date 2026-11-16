package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import dev.aether.util.InventoryUtil;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Watches outgoing packets that change the offhand or close a container. */
@Mixin(ClientCommonPacketListenerImpl.class)
public class ClientCommonPacketListenerImplMixin {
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
