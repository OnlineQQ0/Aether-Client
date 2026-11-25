package dev.aether.mixin;

import com.mojang.blaze3d.font.TrueTypeGlyphProvider;
import dev.aether.module.ModuleManager;
import dev.aether.util.ClientGuard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** On FreeType older than 2.15 glyphs load without hinting, so a font's hinting program (minecraft2shell) never runs. */
@Mixin(TrueTypeGlyphProvider.class)
public abstract class TrueTypeGlyphProviderMixin {
	private static final int FT_LOAD_NO_HINTING = 0x2;

	@ModifyArg(method = "loadGlyph", at = @At(value = "INVOKE", target = "Lorg/lwjgl/util/freetype/FreeType;FT_Load_Glyph(Lorg/lwjgl/util/freetype/FT_Face;II)I"), index = 2)
	private int aether$noHinting(int flags) {
		boolean guard = ModuleManager.PROTECTION == null || ModuleManager.PROTECTION.safeFonts();
		return guard && ClientGuard.oldFreeType() ? flags | FT_LOAD_NO_HINTING : flags;
	}
}
