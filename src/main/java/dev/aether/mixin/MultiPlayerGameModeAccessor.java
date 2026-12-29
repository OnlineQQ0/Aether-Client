package dev.aether.mixin;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(MultiPlayerGameMode.class)
public interface MultiPlayerGameModeAccessor {
	@Invoker("ensureHasSentCarriedItem")
	void aether$ensureHasSentCarriedItem();

	@Accessor("destroyBlockPos")
	BlockPos aether$destroyPos();

	@Accessor("destroyProgress")
	float aether$destroyProgress();
}
