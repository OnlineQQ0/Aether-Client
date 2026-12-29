package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.aether.modules.Nature;
import net.minecraft.client.renderer.BiomeColors;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Water and Foliage: the colours chunks are built with. The game's renderers and Sodium's both ask here, after blending the biomes. */
@Mixin(BiomeColors.class)
public abstract class BiomeColorsMixin {
	@ModifyReturnValue(method = "getAverageWaterColor", at = @At("RETURN"))
	private static int aether$water(int biome) {
		return Nature.water(biome);
	}

	@ModifyReturnValue(method = {"getAverageGrassColor", "getAverageFoliageColor", "getAverageDryFoliageColor"}, at = @At("RETURN"))
	private static int aether$foliage(int biome) {
		return Nature.foliage(biome);
	}
}
