package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Time & Weather: the day time the client shows. */
@Mixin(ClientLevel.ClientLevelData.class)
public abstract class ClientLevelDataMixin {
	@Shadow
	private long dayTime;

	@Inject(method = "getDayTime", at = @At("HEAD"), cancellable = true)
	private void aether$dayTime(CallbackInfoReturnable<Long> cir) {
		if (ModuleManager.CLIENT_WORLD == null) return;
		long t = ModuleManager.CLIENT_WORLD.dayTime(dayTime);
		if (t >= 0) cir.setReturnValue(t);
	}
}
