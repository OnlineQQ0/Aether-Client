package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import net.minecraft.client.renderer.fog.environment.MobEffectFogEnvironment;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Clean Screen: the fog of blindness and darkness is not drawn. */
@Mixin(MobEffectFogEnvironment.class)
public abstract class MobEffectFogEnvironmentMixin {
	@Inject(method = "isApplicable", at = @At("HEAD"), cancellable = true)
	private void aether$noBlindnessFog(FogType fog, Entity entity, CallbackInfoReturnable<Boolean> cir) {
		if (ModuleManager.CLEAN_SCREEN == null || !ModuleManager.CLEAN_SCREEN.noBlindness()) return;
		var effect = ((MobEffectFogEnvironment) (Object) this).getMobEffect();
		if (effect == MobEffects.BLINDNESS || effect == MobEffects.DARKNESS) cir.setReturnValue(false);
	}
}
