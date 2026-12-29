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

/** Stretched resolution (projection aspect), Clean Screen (hurt jolt, nausea and portal wobble), Motion Blur and Color Grading. */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
	/** View Model: the walking bob is left off the hands only; the camera still bobs if the game's setting says so. */
	@com.llamalad7.mixinextras.injector.v2.WrapWithCondition(method = "renderItemInHand", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;bobView(Lcom/mojang/blaze3d/vertex/PoseStack;F)V"))
	private boolean aether$handBob(GameRenderer renderer, PoseStack pose, float partial) {
		return ModuleManager.VIEW_MODEL == null || !ModuleManager.VIEW_MODEL.handsStill();
	}

	/** Main Menu: what is left of the loading screen, over the HUD and under the toasts. */
	@Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;getToastManager()Lnet/minecraft/client/gui/components/toasts/ToastManager;"))
	private void aether$worldEntry(net.minecraft.client.DeltaTracker delta, boolean world, CallbackInfo ci, @com.llamalad7.mixinextras.sugar.Local net.minecraft.client.gui.GuiGraphics g) {
		dev.aether.ui.WorldEntry.render(g);
	}

	/** Motion Blur: right after the world is drawn, while the depth buffer still holds it and before the hand. */
	@WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/Camera;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lorg/joml/Vector4f;Z)V"))
	private void aether$motionBlur(net.minecraft.client.renderer.LevelRenderer level, com.mojang.blaze3d.resource.GraphicsResourceAllocator pool, net.minecraft.client.DeltaTracker delta, boolean outline, net.minecraft.client.Camera camera,
			org.joml.Matrix4f view, org.joml.Matrix4f projection, org.joml.Matrix4f culling, com.mojang.blaze3d.buffers.GpuBufferSlice fog, org.joml.Vector4f fogColor, boolean sky, Operation<Void> original) {
		var blur = ModuleManager.MOTION_BLUR;
		if (blur == null || !blur.isEnabled()) {
			original.call(level, pool, delta, outline, camera, view, projection, culling, fog, fogColor, sky);
			return;
		}
		// copies: the level renderer may change the matrices it is given
		org.joml.Matrix4f viewAtStart = new org.joml.Matrix4f(view), projectionAtStart = new org.joml.Matrix4f(projection);
		original.call(level, pool, delta, outline, camera, view, projection, culling, fog, fogColor, sky);
		blur.render(projectionAtStart, viewAtStart, camera.position());
	}

	/** Color Grading: when the hand and what covers the eyes (fire, water) are drawn, before anything of the HUD. */
	@Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;endBatch()V", shift = At.Shift.AFTER))
	private void aether$grade(net.minecraft.client.DeltaTracker delta, CallbackInfo ci) {
		var grade = ModuleManager.COLOR_GRADE;
		if (grade != null && grade.active()) grade.render();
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
