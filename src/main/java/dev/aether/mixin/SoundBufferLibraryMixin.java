package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.aether.util.HitSoundShaper;
import net.minecraft.client.sounds.FiniteAudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.nio.ByteBuffer;

/** Juicy Hits: reshapes the hit sounds' samples as they're loaded (see HitSoundShaper). */
@Mixin(SoundBufferLibrary.class)
public abstract class SoundBufferLibraryMixin {
	@WrapOperation(method = "method_19747", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/sounds/FiniteAudioStream;readAll()Ljava/nio/ByteBuffer;"))
	private ByteBuffer aether$shapeHits(FiniteAudioStream stream, Operation<ByteBuffer> original, @Local(argsOnly = true) Identifier location) {
		ByteBuffer data = original.call(stream);
		if (!HitSoundShaper.wants(location.getPath())) return data;
		try {
			ByteBuffer shaped = HitSoundShaper.process(data, stream.getFormat());
			dev.aether.AetherClient.LOG.debug("Juicy Hits: reshaped {}", location);
			return shaped;
		} catch (RuntimeException e) {
			dev.aether.AetherClient.LOG.warn("Juicy Hits: could not reshape {}", location, e);
			return data;
		}
	}
}
