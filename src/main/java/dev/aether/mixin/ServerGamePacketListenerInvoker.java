package dev.aether.mixin;

import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** For arena bots, which have no client to say it has loaded the world. */
@Mixin(ServerGamePacketListenerImpl.class)
public interface ServerGamePacketListenerInvoker {
	@Invoker("markClientLoaded")
	void aether$markClientLoaded();
}
