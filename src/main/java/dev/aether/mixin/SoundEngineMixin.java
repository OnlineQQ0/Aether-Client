package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.aether.module.ModuleManager;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Sound Volume: a sound's own share when it starts, and later for those whose volume is worked out again. */
@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin {
	@ModifyExpressionValue(method = "play", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/sounds/SoundEngine;calculateVolume(FLnet/minecraft/sounds/SoundSource;)F"))
	private float aether$start(float volume, @Local(argsOnly = true) SoundInstance sound) {
		return volume * ModuleManager.SOUND_VOLUME.started(sound);
	}

	@ModifyReturnValue(method = "calculateVolume(Lnet/minecraft/client/resources/sounds/SoundInstance;)F", at = @At("RETURN"))
	private float aether$goOn(float volume, SoundInstance sound) {
		return volume * ModuleManager.SOUND_VOLUME.of(sound.getIdentifier());
	}
}
