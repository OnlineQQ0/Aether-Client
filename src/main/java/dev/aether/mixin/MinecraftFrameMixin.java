package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.textures.GpuTexture;
import dev.aether.util.Answers;
import dev.aether.util.EcoMode;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Frames nobody sees are not drawn: a minimized window draws none (the game draws ten a second there and only skips
 * showing them), eco mode one a second. The loop itself goes on, so packets and ticks run as usual. The main target is
 * not cleared on a skipped frame, so a visible window keeps showing the last picture.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftFrameMixin {
	@Unique
	private boolean aether$drawing = true;

	@Inject(method = "runTick", at = @At("HEAD"))
	private void aether$decideFrame(boolean tick, CallbackInfo ci) {
		aether$drawing = EcoMode.drawsFrame((Minecraft) (Object) this);
	}

	@WrapWithCondition(method = "runTick", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/CommandEncoder;clearColorAndDepthTextures(Lcom/mojang/blaze3d/textures/GpuTexture;ILcom/mojang/blaze3d/textures/GpuTexture;D)V"))
	private boolean aether$clearIfDrawing(CommandEncoder encoder, GpuTexture color, int clearColor, GpuTexture depth, double clearDepth) {
		return aether$drawing;
	}

	@WrapWithCondition(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;render(Lnet/minecraft/client/DeltaTracker;Z)V"))
	private boolean aether$renderIfDrawing(GameRenderer renderer, DeltaTracker delta, boolean tick) {
		return aether$drawing;
	}

	/** Here and not where the frame is shown: a minimized window never gets that far. */
	@Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;render(Lnet/minecraft/client/DeltaTracker;Z)V", shift = At.Shift.AFTER))
	private void aether$frameDrawn(boolean tick, CallbackInfo ci) {
		if (aether$drawing) Answers.frameDrawn((Minecraft) (Object) this);
	}
}
