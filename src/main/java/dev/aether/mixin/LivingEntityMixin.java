package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.aether.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Clean Screen: the potion swirls around your own character are not spawned (other players' stay). */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
	/** View Model: your own swing plays faster or slower on your screen; attacks and the server are not touched. */
	@org.spongepowered.asm.mixin.injection.Inject(method = "getCurrentSwingDuration", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), cancellable = true)
	private void aether$swingSpeed(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Integer> cir) {
		if ((Object) this == net.minecraft.client.Minecraft.getInstance().player && dev.aether.module.ModuleManager.VIEW_MODEL != null)
			cir.setReturnValue(dev.aether.module.ModuleManager.VIEW_MODEL.swingTicks(cir.getReturnValue()));
	}

	@WrapWithCondition(method = "tickEffects", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"))
	private boolean aether$ownParticles(Level level, ParticleOptions particle, double x, double y, double z, double dx, double dy, double dz) {
		return !((Object) this == Minecraft.getInstance().player && ModuleManager.CLEAN_SCREEN != null && ModuleManager.CLEAN_SCREEN.hideOwnParticles());
	}
}
