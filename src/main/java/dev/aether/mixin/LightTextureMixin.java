package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import net.minecraft.client.renderer.LightTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Fullbright: the lightmap's night vision factor (4th value) and gamma (7th value) as they are uploaded. */
@Mixin(LightTexture.class)
public abstract class LightTextureMixin {
	/** Clean Screen: the darkness effect doesn't dim the light. */
	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "updateLightTexture", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;getEffectBlendFactor(Lnet/minecraft/core/Holder;F)F"))
	private float aether$noDarkness(net.minecraft.client.player.LocalPlayer player, net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> effect, float partial,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Float> original) {
		boolean off = effect == net.minecraft.world.effect.MobEffects.DARKNESS && ModuleManager.CLEAN_SCREEN != null && ModuleManager.CLEAN_SCREEN.noBlindness();
		return off ? 0 : original.call(player, effect, partial);
	}

	@ModifyArg(method = "updateLightTexture", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/buffers/Std140Builder;putFloat(F)Lcom/mojang/blaze3d/buffers/Std140Builder;", ordinal = 3))
	private float aether$nightVision(float value) {
		return ModuleManager.FULLBRIGHT.nightVision(value);
	}

	@ModifyArg(method = "updateLightTexture", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/buffers/Std140Builder;putFloat(F)Lcom/mojang/blaze3d/buffers/Std140Builder;", ordinal = 6))
	private float aether$gamma(float value) {
		return ModuleManager.FULLBRIGHT.gamma(value);
	}
}
