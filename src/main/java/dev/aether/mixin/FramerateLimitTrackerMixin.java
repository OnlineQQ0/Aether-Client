package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.platform.FramerateLimitTracker;
import dev.aether.module.ModuleManager;
import dev.aether.util.EcoMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * In eco mode the game loop runs ten times a second, like a minimized window: enough for 20 ticks and the network.
 * The menus outside a world get a rate that fits the screen.
 */
@Mixin(FramerateLimitTracker.class)
public abstract class FramerateLimitTrackerMixin {
	@Shadow
	public abstract FramerateLimitTracker.FramerateThrottleReason getThrottleReason();

	@ModifyReturnValue(method = "getFramerateLimit", at = @At("RETURN"))
	private int aether$ecoLimit(int limit) {
		boolean menu = ModuleManager.TITLE_MENU != null && getThrottleReason() == FramerateLimitTracker.FramerateThrottleReason.OUT_OF_LEVEL_MENU;
		return EcoMode.loopLimit(menu ? ModuleManager.TITLE_MENU.menuFrames(limit) : limit);
	}
}
