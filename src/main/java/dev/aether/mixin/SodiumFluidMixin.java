package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.aether.modules.Nature;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Water and Foliage: how transparent the water is in the chunks Sodium builds. A Sodium that does it differently just keeps its own water. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.DefaultFluidRenderer", remap = false)
public abstract class SodiumFluidMixin {
	@ModifyExpressionValue(method = "updateQuad", at = @At(value = "INVOKE", target = "Lnet/caffeinemc/mods/sodium/api/util/ColorARGB;toABGR(I)I"), require = 0)
	private int aether$clearWater(int abgr, @Local(argsOnly = true) FluidState fluid) {
		float alpha = Nature.alpha(fluid);
		return alpha == 1 ? abgr : abgr & 0xFFFFFF | Math.round((abgr >>> 24) * alpha) << 24;
	}
}
