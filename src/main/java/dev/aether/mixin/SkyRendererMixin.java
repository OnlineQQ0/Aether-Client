package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.SkyRenderState;
import com.mojang.blaze3d.buffers.GpuBuffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sky: colours and star brightness are replaced in the sky's state, the client's own pictures are drawn onto it, and the star field is built with more stars. */
@Mixin(SkyRenderer.class)
public abstract class SkyRendererMixin {
	@Mutable
	@Shadow
	@Final
	private GpuBuffer starBuffer;

	@Shadow
	protected abstract GpuBuffer buildStars();

	/** How many stars the field was built with; -1 until the first frame looks. */
	@Unique
	private int aether$builtStars = -1;

	/** A changed star count takes effect at once: the field is built again, the old one let go. */
	@Inject(method = "renderSunMoonAndStars", at = @At("HEAD"))
	private void aether$rebuildStars(CallbackInfo ci) {
		if (ModuleManager.CUSTOM_SKY == null) return;
		int wanted = ModuleManager.CUSTOM_SKY.starCount(1500);
		if (aether$builtStars < 0) {
			// the field from the start was built by the same rule
			aether$builtStars = wanted;
			return;
		}
		if (wanted == aether$builtStars) return;
		aether$builtStars = wanted;
		GpuBuffer old = starBuffer;
		starBuffer = buildStars();
		old.close();
	}
	@Inject(method = "extractRenderState", at = @At("TAIL"))
	private void aether$sky(ClientLevel level, float partial, Camera camera, SkyRenderState state, CallbackInfo ci) {
		if (ModuleManager.CUSTOM_SKY != null) ModuleManager.CUSTOM_SKY.apply(level, state);
	}

	@Inject(method = "renderSunMoonAndStars", at = @At("TAIL"))
	private void aether$pictures(com.mojang.blaze3d.vertex.PoseStack pose, float sunAngle, float moonAngle, float starAngle, net.minecraft.world.level.MoonPhase phase, float rain, float stars, CallbackInfo ci) {
		if (ModuleManager.CUSTOM_SKY != null) ModuleManager.CUSTOM_SKY.draw(pose, sunAngle, moonAngle, starAngle);
	}

	@ModifyConstant(method = "buildStars", constant = @Constant(intValue = 1500))
	private int aether$starCount(int vanilla) {
		return ModuleManager.CUSTOM_SKY == null ? vanilla : ModuleManager.CUSTOM_SKY.starCount(vanilla);
	}
}
