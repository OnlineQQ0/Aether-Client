package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.aether.module.ModuleManager;
import net.minecraft.client.renderer.entity.EnderDragonRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** End Crystals: the beam that heals the dragon starts from the middle of a smaller or larger crystal too. */
@Mixin(EnderDragonRenderer.class)
public abstract class EnderDragonRendererMixin {
	@ModifyExpressionValue(method = "extractRenderState(Lnet/minecraft/world/entity/boss/enderdragon/EnderDragon;Lnet/minecraft/client/renderer/entity/state/EnderDragonRenderState;F)V",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/EndCrystalRenderer;getY(F)F"))
	private float aether$beam(float height) {
		return ModuleManager.CRYSTALS.beam(height);
	}
}
