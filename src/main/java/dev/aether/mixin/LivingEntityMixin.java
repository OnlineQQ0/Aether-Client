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
	@WrapWithCondition(method = "tickEffects", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"))
	private boolean aether$ownParticles(Level level, ParticleOptions particle, double x, double y, double z, double dx, double dy, double dz) {
		return !((Object) this == Minecraft.getInstance().player && ModuleManager.CLEAN_SCREEN != null && ModuleManager.CLEAN_SCREEN.hideOwnParticles());
	}
}
