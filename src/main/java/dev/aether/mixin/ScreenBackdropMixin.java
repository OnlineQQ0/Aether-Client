package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import dev.aether.ui.MenuBackground;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Main Menu: the client's backdrop instead of the panorama, and no dark tiled texture over it. */
@Mixin(Screen.class)
public abstract class ScreenBackdropMixin {
	@Shadow
	public int width;
	@Shadow
	public int height;

	private static boolean aether$custom() {
		if (ModuleManager.TITLE_MENU == null || !ModuleManager.TITLE_MENU.customBackground()) return false;
		// the loading screen stays up after the world is there: without it the night would turn into the panorama halfway
		Minecraft mc = Minecraft.getInstance();
		return mc.level == null || mc.screen instanceof LevelLoadingScreen;
	}

	@Inject(method = "renderPanorama", at = @At("HEAD"), cancellable = true)
	private void aether$panorama(GuiGraphics g, float delta, CallbackInfo ci) {
		if (!aether$custom()) return;
		MenuBackground.render(g, width, height);
		ci.cancel();
	}

	@Inject(method = "renderMenuBackground(Lnet/minecraft/client/gui/GuiGraphics;IIII)V", at = @At("HEAD"), cancellable = true)
	private void aether$menuTexture(GuiGraphics g, int x, int y, int w, int h, CallbackInfo ci) {
		if (!aether$custom()) return;
		// a light veil instead of the dark tiles, so the backdrop still shows
		g.fill(x, y, x + w, y + h, 0x30000000);
		ci.cancel();
	}
}
