package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.aether.module.ModuleManager;
import net.minecraft.client.renderer.rendertype.TextureTransform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Enchantment Glint: how fast the glint moves over things. */
@Mixin(TextureTransform.class)
public abstract class TextureTransformMixin {
	@ModifyExpressionValue(method = "setupGlintTexturing", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Util;getMillis()J"))
	private static long aether$glintTime(long now) {
		return ModuleManager.GLINT == null ? now : ModuleManager.GLINT.time(now);
	}
}
