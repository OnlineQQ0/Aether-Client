package dev.aether.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.aether.module.ModuleManager;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clean Screen: hide or lower the fire overlay, hide the totem pop animation. */
@Mixin(ScreenEffectRenderer.class)
public abstract class ScreenEffectRendererMixin {
	@Inject(method = "renderFire", at = @At("HEAD"), cancellable = true)
	private static void aether$fire(PoseStack pose, MultiBufferSource buffers, TextureAtlasSprite sprite, CallbackInfo ci) {
		if (ModuleManager.CLEAN_SCREEN.hideFire()) {
			ci.cancel();
			return;
		}
		pose.pushPose();
		if (ModuleManager.CLEAN_SCREEN.lowerFire()) pose.translate(0, -0.35f, 0);
	}

	@Inject(method = "renderFire", at = @At("TAIL"))
	private static void aether$fireEnd(PoseStack pose, MultiBufferSource buffers, TextureAtlasSprite sprite, CallbackInfo ci) {
		pose.popPose();
	}

	@Inject(method = "renderItemActivationAnimation", at = @At("HEAD"), cancellable = true)
	private void aether$totem(CallbackInfo ci) {
		if (ModuleManager.CLEAN_SCREEN.hideTotem()) ci.cancel();
	}
}
