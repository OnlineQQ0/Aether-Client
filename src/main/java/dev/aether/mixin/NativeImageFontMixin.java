package dev.aether.mixin;

import com.mojang.blaze3d.platform.NativeImage;
import dev.aether.module.ModuleManager;
import dev.aether.util.ClientGuard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** The glyph is loaded a second time to draw it; it must use the same flags as when it was measured, or the sizes differ. */
@Mixin(NativeImage.class)
public abstract class NativeImageFontMixin {
	private static final int FT_LOAD_NO_HINTING = 0x2;

	@ModifyArg(method = "copyFromFont", at = @At(value = "INVOKE", target = "Lorg/lwjgl/util/freetype/FreeType;FT_Load_Glyph(Lorg/lwjgl/util/freetype/FT_Face;II)I"), index = 2)
	private int aether$noHinting(int flags) {
		boolean guard = ModuleManager.PROTECTION == null || ModuleManager.PROTECTION.safeFonts();
		return guard && ClientGuard.oldFreeType() ? flags | FT_LOAD_NO_HINTING : flags;
	}
}
