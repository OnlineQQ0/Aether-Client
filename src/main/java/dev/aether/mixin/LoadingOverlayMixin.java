package dev.aether.mixin;

import dev.aether.ui.LoadingArt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The Aether loading screen in place of the Mojang one. Fades are the game's own (in when reloading in game, out over a
 * second, gone after two). The line follows the real progress by time instead of the game's per-frame smoothing, which
 * lagged so far behind that the screen began to fade with the line still short of the end.
 */
@Mixin(LoadingOverlay.class)
public abstract class LoadingOverlayMixin {
	@Shadow
	@Final
	private Minecraft minecraft;

	@Shadow
	@Final
	private ReloadInstance reload;

	@Shadow
	@Final
	private boolean fadeIn;

	@Shadow
	private long fadeOutStart;

	@Shadow
	private long fadeInStart;

	@Unique
	private final LoadingArt.Follower aether$shown = new LoadingArt.Follower();
	@Unique
	private float aether$finishFrom = -1;
	@Unique
	private long aether$shownAt = -1;

	@Inject(method = "registerTextures", at = @At("TAIL"))
	private static void aether$logo(TextureManager textures, CallbackInfo ci) {
		LoadingArt.JarTexture.registerAll(textures);
	}

	@Inject(method = "<init>", at = @At("TAIL"))
	private void aether$layers(CallbackInfo ci) {
		LoadingArt.JarTexture.loadLayers(minecraft.getTextureManager());
	}

	@Inject(method = "render", at = @At("HEAD"), cancellable = true)
	private void aether$render(GuiGraphics g, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
		ci.cancel();
		int width = g.guiWidth(), height = g.guiHeight();
		long now = Util.getMillis();
		if (aether$shownAt < 0) aether$shownAt = now;
		long since = now - aether$shownAt;
		if (fadeIn && fadeInStart == -1L) fadeInStart = now;
		float out = fadeOutStart > -1L ? (now - fadeOutStart) / 1000.0F : -1.0F;
		float in = fadeInStart > -1L ? (now - fadeInStart) / 500.0F : -1.0F;
		float sky, content;
		if (out >= 1.0F) {
			renderScreenBelow(g, 0, 0, partialTick);
			sky = 1.0F - Mth.clamp(out - 1.0F, 0.0F, 1.0F);
			content = sky;
		} else if (fadeIn) {
			if (minecraft.screen != null && in < 1.0F) minecraft.screen.renderWithTooltipAndSubtitles(g, mouseX, mouseY, partialTick);
			else minecraft.gui.renderDeferredSubtitles();
			g.nextStratum();
			sky = Mth.clamp(in, 0.15F, 1.0F);
			content = Mth.clamp(in, 0.0F, 1.0F);
		} else {
			sky = 1.0F;
			content = 1.0F;
		}
		LoadingArt.background(g, width, height, sky, since);

		int logoWidth = Math.min(220, Math.round(width * 0.42F));
		int cy = Math.round(height * 0.45F);
		LoadingArt.logo(g, width / 2, cy, logoWidth, content, since);

		float progress, lineAlpha = content;
		if (out < 0) {
			progress = aether$shown.follow(reload.getActualProgress(), 6);
		} else {
			// done: the line runs to the end in the first quarter second, then fades with the rest
			if (aether$finishFrom < 0) aether$finishFrom = aether$shown.follow(1, 6);
			float finish = Mth.clamp(out / 0.25F, 0, 1);
			progress = Mth.lerp(1 - (1 - finish) * (1 - finish), aether$finishFrom, 1);
			lineAlpha *= 1 - Mth.clamp((out - 0.25F) / 0.75F, 0, 1);
		}
		if (lineAlpha > 0) {
			int barWidth = Math.round(logoWidth * 0.7F);
			int barY = cy + Math.round(logoWidth * 112F / 591F / 2F) + 18;
			LoadingArt.progress(g, width / 2 - barWidth / 2, barY, barWidth, progress, lineAlpha);
		}
		if (out >= 2.0F) {
			minecraft.setOverlay(null);
			LoadingArt.JarTexture.releaseLayers(minecraft.getTextureManager());
		}
	}

	private void renderScreenBelow(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
		if (minecraft.screen != null) minecraft.screen.renderWithTooltipAndSubtitles(g, mouseX, mouseY, partialTick);
		else minecraft.gui.renderDeferredSubtitles();
		g.nextStratum();
	}
}
