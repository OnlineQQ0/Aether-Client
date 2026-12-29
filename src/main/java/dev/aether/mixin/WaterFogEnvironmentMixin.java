package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.aether.modules.Nature;
import net.minecraft.client.renderer.fog.environment.WaterFogEnvironment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Water and Foliage: the fog under water goes with the water's colour. */
@Mixin(WaterFogEnvironment.class)
public abstract class WaterFogEnvironmentMixin {
	@ModifyReturnValue(method = "getBaseColor", at = @At("RETURN"))
	private int aether$waterFog(int biome) {
		return Nature.waterFog(biome);
	}
}
