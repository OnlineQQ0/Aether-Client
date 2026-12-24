package dev.aether.mixin;

import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The game draws the icon of every enchanted item (hotbar, armor, inventory) anew whenever this number changes, which is
 * every frame: two textures cleared and a model drawn per item, five hundred times a second at 500 FPS, for a glint
 * that crawls by a pixel at a time. Thirty times a second looks the same.
 */
@Mixin(GuiRenderer.class)
public class GuiRendererMixin {
	@Unique
	private static final long GLINT_MS = 33;
	@Unique
	private long aether$glintAt;

	@Inject(method = "incrementFrameNumber", at = @At("HEAD"), cancellable = true)
	private void aether$slowGlint(CallbackInfo ci) {
		long now = Util.getMillis();
		if (now - aether$glintAt < GLINT_MS) ci.cancel();
		else aether$glintAt = now;
	}
}
