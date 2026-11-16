package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Nametags: the vanilla player name tag is replaced by ours. */
@Mixin(AvatarRenderer.class)
public abstract class AvatarRendererMixin {
	@Inject(method = "shouldShowName", at = @At("HEAD"), cancellable = true)
	private void aether$hideName(CallbackInfoReturnable<Boolean> cir) {
		if (ModuleManager.NAMETAGS != null && ModuleManager.NAMETAGS.hidesVanilla()) cir.setReturnValue(false);
	}
}
