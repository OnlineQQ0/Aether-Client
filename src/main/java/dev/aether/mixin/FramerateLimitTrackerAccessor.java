package dev.aether.mixin;

import com.mojang.blaze3d.platform.FramerateLimitTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** When a key was last pressed or the mouse last moved. */
@Mixin(FramerateLimitTracker.class)
public interface FramerateLimitTrackerAccessor {
	@Accessor("latestInputTime")
	long aether$latestInput();
}
