package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.platform.FramerateLimitTracker;
import dev.aether.util.EcoMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** In eco mode the game loop runs ten times a second, like a minimized window: enough for 20 ticks and the network. */
@Mixin(FramerateLimitTracker.class)
public abstract class FramerateLimitTrackerMixin {
	@ModifyReturnValue(method = "getFramerateLimit", at = @At("RETURN"))
	private int aether$ecoLimit(int limit) {
		return EcoMode.active() ? Math.min(limit, EcoMode.LOOP_FPS) : limit;
	}
}
