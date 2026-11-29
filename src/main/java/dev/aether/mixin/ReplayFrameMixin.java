package dev.aether.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.aether.module.ModuleManager;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Instant Replay takes the frame here: drawn in full, HUD and menus included, and not yet shown. */
@Mixin(Minecraft.class)
public abstract class ReplayFrameMixin {
	@Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/pipeline/RenderTarget;blitToScreen()V"))
	private void aether$replayFrame(boolean tick, CallbackInfo ci) {
		if (ModuleManager.INSTANT_REPLAY != null) ModuleManager.INSTANT_REPLAY.frame(((Minecraft) (Object) this).getMainRenderTarget());
	}
}
