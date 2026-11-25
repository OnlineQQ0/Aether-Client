package dev.aether.mixin;

import dev.aether.AetherClient;
import dev.aether.module.ModuleManager;
import dev.aether.ui.L;
import dev.aether.util.ClientGuard;
import dev.aether.util.PacketLog;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Logs the client's packets both ways, and leaves a server that floods the client before the queue of them eats all memory. */
@Mixin(Connection.class)
public abstract class ConnectionMixin {
	@Shadow
	public abstract PacketFlow getReceiving();

	@Shadow
	public abstract boolean isMemoryConnection();

	@Shadow
	public abstract void disconnect(Component reason);

	@Inject(method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/protocol/Packet;)V", at = @At("HEAD"), cancellable = true)
	private void aether$floodGuard(ChannelHandlerContext context, Packet<?> packet, CallbackInfo ci) {
		if (getReceiving() != PacketFlow.CLIENTBOUND) return;
		PacketLog.record(packet, false);
		if (isMemoryConnection()) return;
		if (ModuleManager.PROTECTION == null || !ModuleManager.PROTECTION.leaveOnFlood()) return;
		String flood = ClientGuard.onPacket();
		if (flood == null) return;
		AetherClient.LOG.warn("Left the server: packet flood ({})", flood);
		ClientGuard.resetFlood();
		ci.cancel();
		disconnect(Component.literal(L.tr("aether.protection.flood", "The server flooded the client with packets, so it disconnected before running out of memory.")));
	}

	@Inject(method = "sendPacket", at = @At("HEAD"))
	private void aether$logSent(Packet<?> packet, ChannelFutureListener listener, boolean flush, CallbackInfo ci) {
		if (getReceiving() == PacketFlow.CLIENTBOUND) PacketLog.record(packet, true);
	}
}
