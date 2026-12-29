package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Skin and Cosmetics: your own skin is the chosen account's and comes with the client's cape. */
@Mixin(AbstractClientPlayer.class)
public abstract class AbstractClientPlayerMixin {
	@Inject(method = "getSkin", at = @At("RETURN"), cancellable = true)
	private void aether$cape(CallbackInfoReturnable<PlayerSkin> cir) {
		if ((Object) this != Minecraft.getInstance().player || ModuleManager.SKIN == null) return;
		PlayerSkin chosen = ModuleManager.SKIN.worn();
		cir.setReturnValue(ModuleManager.COSMETICS.dress(chosen == null ? cir.getReturnValue() : chosen));
	}
}
