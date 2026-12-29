package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import dev.aether.util.SoftWeather;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.client.renderer.state.WeatherRenderState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sky: the falling rain and snow in the client's own way; where they fall, the splashes and the sound stay the game's.
 * Applied late, so that a mod with its own switch for the weather (Sodium Extra) can still turn it off.
 */
@Mixin(value = WeatherEffectRenderer.class, priority = 1500)
public abstract class WeatherEffectRendererMixin {
	@Inject(method = "render", at = @At("HEAD"), cancellable = true)
	private void aether$softWeather(MultiBufferSource buffers, Vec3 camera, WeatherRenderState state, CallbackInfo ci) {
		if (ModuleManager.CUSTOM_SKY == null || !ModuleManager.CUSTOM_SKY.softWeather()) return;
		SoftWeather.render(buffers, camera, state);
		ci.cancel();
	}
}
