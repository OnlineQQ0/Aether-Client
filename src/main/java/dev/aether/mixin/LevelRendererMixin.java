package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Clean Screen: blindness and darkness don't hide the sky. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
	@Inject(method = "doesMobEffectBlockSky", at = @At("HEAD"), cancellable = true)
	private void aether$keepSky(Camera camera, CallbackInfoReturnable<Boolean> cir) {
		if (ModuleManager.CLEAN_SCREEN != null && ModuleManager.CLEAN_SCREEN.noBlindness()) cir.setReturnValue(false);
	}
}
