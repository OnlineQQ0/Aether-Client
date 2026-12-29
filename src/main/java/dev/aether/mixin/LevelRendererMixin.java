package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.aether.module.ModuleManager;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.state.BlockOutlineRenderState;
import net.minecraft.client.renderer.state.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Clean Screen: blindness and darkness don't hide the sky. Block Outline: its own drawing instead of the game's lines. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
	@Inject(method = "doesMobEffectBlockSky", at = @At("HEAD"), cancellable = true)
	private void aether$keepSky(Camera camera, CallbackInfoReturnable<Boolean> cir) {
		if (ModuleManager.CLEAN_SCREEN != null && ModuleManager.CLEAN_SCREEN.noBlindness()) cir.setReturnValue(false);
	}

	/** The game draws the outline twice when its high contrast option is on, a broad dark one first; ours is drawn once. */
	@WrapOperation(method = "renderBlockOutline", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;renderHitOutline(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;DDDLnet/minecraft/client/renderer/state/BlockOutlineRenderState;IF)V", ordinal = 0))
	private void aether$noContrastOutline(LevelRenderer renderer, PoseStack pose, VertexConsumer lines, double x, double y, double z, BlockOutlineRenderState outline, int color, float width, Operation<Void> original) {
		if (!ModuleManager.BLOCK_OUTLINE.isEnabled()) original.call(renderer, pose, lines, x, y, z, outline, color, width);
	}

	@WrapOperation(method = "renderBlockOutline", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;renderHitOutline(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;DDDLnet/minecraft/client/renderer/state/BlockOutlineRenderState;IF)V", ordinal = 1))
	private void aether$blockOutline(LevelRenderer renderer, PoseStack pose, VertexConsumer lines, double x, double y, double z, BlockOutlineRenderState outline, int color, float width, Operation<Void> original,
			@Local(argsOnly = true) MultiBufferSource.BufferSource buffers, @Local(argsOnly = true) LevelRenderState level) {
		var module = ModuleManager.BLOCK_OUTLINE;
		if (module.isEnabled()) module.render(pose.last(), buffers, outline.pos(), outline.shape(), level.cameraRenderState.pos);
		else original.call(renderer, pose, lines, x, y, z, outline, color, width);
	}

	@Inject(method = "extractBlockOutline", at = @At("TAIL"))
	private void aether$nothingLookedAt(Camera camera, LevelRenderState level, CallbackInfo ci) {
		if (level.blockOutlineRenderState == null) ModuleManager.BLOCK_OUTLINE.forget();
	}
}
