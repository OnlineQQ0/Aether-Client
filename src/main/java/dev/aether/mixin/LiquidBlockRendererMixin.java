package dev.aether.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.aether.modules.Nature;
import net.minecraft.client.renderer.block.LiquidBlockRenderer;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Water and Foliage: how transparent the water in a chunk is. Without Sodium; its own renderer is SodiumFluidMixin's. */
@Mixin(LiquidBlockRenderer.class)
public abstract class LiquidBlockRendererMixin {
	@ModifyVariable(method = "tesselate", at = @At("HEAD"), argsOnly = true)
	private VertexConsumer aether$clearWater(VertexConsumer mesh, @Local(argsOnly = true) FluidState fluid) {
		return Nature.clear(mesh, fluid);
	}
}
