package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.aether.module.ModuleManager;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Stretched resolution (projection aspect), Clean Screen (hurt jolt, nausea and portal wobble) and Motion Blur. */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
	/** View Model: the walking bob is left off the hands only; the camera still bobs if the game's setting says so. */
	@com.llamalad7.mixinextras.injector.v2.WrapWithCondition(method = "renderItemInHand", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;bobView(Lcom/mojang/blaze3d/vertex/PoseStack;F)V"))
	private boolean aether$handBob(GameRenderer renderer, PoseStack pose, float partial) {
		return ModuleManager.VIEW_MODEL == null || !ModuleManager.VIEW_MODEL.handsStill();
	}

	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	private net.minecraft.client.Minecraft minecraft;
	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	private com.mojang.blaze3d.resource.CrossFrameResourcePool resourcePool;

	/** Motion Blur: runs over the finished world picture, before the HUD is drawn on top. */
	@Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/fog/FogRenderer;endFrame()V"))
	private void aether$motionBlur(net.minecraft.client.DeltaTracker delta, boolean tick, CallbackInfo ci) {
		if (minecraft.level == null || ModuleManager.MOTION_BLUR == null || !ModuleManager.MOTION_BLUR.isEnabled()) return;
		ModuleManager.MOTION_BLUR.render(resourcePool);
	}

	@ModifyArg(method = "getProjectionMatrix", at = @At(value = "INVOKE", target = "Lorg/joml/Matrix4f;perspective(FFFF)Lorg/joml/Matrix4f;"), index = 1)
	private float aether$aspect(float aspect) {
		return ModuleManager.STRETCHED_RES.aspect(aspect);
	}

	@Inject(method = "bobHurt", at = @At("HEAD"), cancellable = true)
	private void aether$noHurtShake(PoseStack pose, float partial, CallbackInfo ci) {
		if (ModuleManager.CLEAN_SCREEN.noHurtShake()) ci.cancel();
	}

	@WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;getEffectBlendFactor(Lnet/minecraft/core/Holder;F)F"))
	private float aether$noNausea(LocalPlayer player, Holder<MobEffect> effect, float partial, Operation<Float> original) {
		return ModuleManager.CLEAN_SCREEN.noNausea() ? 0 : original.call(player, effect, partial);
	}

	@ModifyExpressionValue(method = "renderLevel", at = @At(value = "FIELD", target = "Lnet/minecraft/client/player/LocalPlayer;portalEffectIntensity:F"))
	private float aether$noPortal(float value) {
		return ModuleManager.CLEAN_SCREEN.noNausea() ? 0 : value;
	}

	@ModifyExpressionValue(method = "renderLevel", at = @At(value = "FIELD", target = "Lnet/minecraft/client/player/LocalPlayer;oPortalEffectIntensity:F"))
	private float aether$noPortalOld(float value) {
		return ModuleManager.CLEAN_SCREEN.noNausea() ? 0 : value;
	}
}
