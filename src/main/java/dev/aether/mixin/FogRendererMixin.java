package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.aether.module.ModuleManager;
import dev.aether.modules.CustomFog;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.nio.ByteBuffer;

/** Custom Fog and Sky: the fog's colour and range are swapped as they are handed to the shaders. */
@Mixin(FogRenderer.class)
public abstract class FogRendererMixin {
	@WrapOperation(method = "setupFog", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/fog/FogRenderer;updateBuffer(Ljava/nio/ByteBuffer;ILorg/joml/Vector4f;FFFFFF)V"))
	private void aether$customFog(FogRenderer self, ByteBuffer buffer, int offset, Vector4f color, float envStart, float envEnd, float distStart, float distEnd, float skyEnd, float cloudEnd,
			Operation<Void> original, @Local(argsOnly = true) Camera camera, @Local(argsOnly = true) ClientLevel level) {
		CustomFog fog = ModuleManager.CUSTOM_FOG;
		// the sky's horizon colour first; a fog colour of the player's own then wins over it
		if (ModuleManager.CUSTOM_SKY != null && camera.getFluidInCamera() == net.minecraft.world.level.material.FogType.NONE) ModuleManager.CUSTOM_SKY.tintFog(level, color);
		if (fog != null && fog.applies(camera)) {
			fog.tint(level, color);
			float[] range = fog.range(distEnd);
			envStart = distStart = range[0];
			envEnd = distEnd = range[1];
		}
		original.call(self, buffer, offset, color, envStart, envEnd, distStart, distEnd, skyEnd, cloudEnd);
	}
}
