package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.aether.util.EcoMode;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** In eco mode the frame a second shows the HUD and screens over black: the world, and its chunk building, is skipped. */
@Mixin(GameRenderer.class)
public abstract class GameRendererEcoMixin {
	@WrapWithCondition(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;)V"))
	private boolean aether$worldOutsideEco(GameRenderer renderer, DeltaTracker delta) {
		return !EcoMode.active();
	}
}
