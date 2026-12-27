package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.contextualbar.ExperienceBarRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Bars draws the experience itself; the jump bar of a horse and the locator, which share its place, stay the game's. */
@Mixin(ExperienceBarRenderer.class)
public abstract class ExperienceBarRendererMixin {
	@Inject(method = "renderBackground", at = @At("HEAD"), cancellable = true)
	private void aether$experience(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
		if (ModuleManager.BARS != null && ModuleManager.BARS.drawExperience(g)) ci.cancel();
	}
}
