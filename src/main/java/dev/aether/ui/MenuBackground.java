package dev.aether.ui;

import dev.aether.config.ConfigManager;
import dev.aether.config.Theme;
import dev.aether.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.Identifier;

/**
 * The client's own backdrop for menus outside a world: a deep gradient, a few soft colored lights drifting
 * slowly, and faint specks rising through it. Replaces the vanilla panorama.
 */
public final class MenuBackground {
	private static final int SPECKS = 46;
	private static final long START = System.currentTimeMillis();

	private MenuBackground() {
	}

	private static Theme t() {
		return ConfigManager.THEME;
	}

	/** A stable pseudo random number in 0..1 for speck i, value k. */
	private static float rand(int i, int k) {
		long h = (i * 0x9E3779B97F4A7C15L) ^ (k * 0xC2B2AE3D27D4EB4FL);
		h ^= h >>> 31;
		h *= 0xBF58476D1CE4E5B9L;
		h ^= h >>> 29;
		return (h >>> 40) / (float) (1L << 24);
	}

	public static void render(GuiGraphics g, int w, int h) {
		Draw.pixelScale = (float) Minecraft.getInstance().getWindow().getGuiScale();
		Draw.fade = 1;
		float time = (System.currentTimeMillis() - START) / 1000f;
		if (t().menuImage && MenuImage.draw(g, w, h)) {
			if (t().menuImageDim > 0) g.fill(0, 0, w, h, t().menuImageDim << 24);
			if (t().menuImageEffects) air(g, w, h, time);
			return;
		}
		String style = ModuleManager.TITLE_MENU.backdrop().get();
		LiveBackdrop.Scene scene = scene();
		if (scene != null) {
			living(g, w, h, scene);
			vignette(g, w, h);
			return;
		}
		int base = Draw.mix(0xFF09090C, t().bg() | 0xFF000000, 0.45f);
		if (style.equals("Night")) {
			night(g, w, h, time);
			return;
		}
		g.fillGradient(0, 0, w, h, base, Draw.mix(base, 0xFF000000, 0.35f));
		if (style.equals("Aurora")) {
			// soft bands of the theme's two accents drifting on slow, out of step loops
			int r = Math.max(w, h);
			for (int i = 0; i < 5; i++) {
				float k = i * 1.7f;
				int cx = (int) (w * (0.5f + 0.42f * Math.sin(time * (0.05f + i * 0.011f) + k)));
				int cy = (int) (h * (0.45f + 0.35f * Math.cos(time * (0.04f + i * 0.009f) + k * 1.3f)));
				int color = i % 2 == 0 ? t().accent() : t().accent2();
				Draw.glow(g, cx, cy, r * (5 + i) / 14, r * (3 + i % 3) / 12, Draw.withAlpha(color, 0x2C - i * 3));
			}
			air(g, w, h, time);
			vignette(g, w, h);
		}
		Draw.grain(g, 0, 0, w, h);
	}

	/** The living backdrop chosen, or null for one of the pictures. */
	static LiveBackdrop.Scene scene() {
		return switch (ModuleManager.TITLE_MENU.backdrop().get()) {
			case "Lake" -> LiveBackdrop.Scene.LAKE;
			case "Clouds" -> LiveBackdrop.Scene.CLOUDS;
			case "Valley" -> LiveBackdrop.Scene.VALLEY;
			default -> null;
		};
	}

	/** Without the veil the other menus lay over it. */
	static void living(GuiGraphics g, int w, int h, LiveBackdrop.Scene scene) {
		LiveBackdrop.render(g, w, h, scene, switch (ModuleManager.TITLE_MENU.detailNow()) {
			case "Low" -> LiveBackdrop.Detail.LOW;
			case "Still" -> LiveBackdrop.Detail.STILL;
			default -> LiveBackdrop.Detail.HIGH;
		});
		// above the clouds and in the green valley it would fall out of nothing
		if (scene == LiveBackdrop.Scene.LAKE && Winter.on()) Winter.snow(g, w, h, 1, LiveBackdrop.lookX() / 2);
	}

	private static final Identifier SKY = LoadingArt.LAYERS[0], FAR = LoadingArt.LAYERS[1], MID = LoadingArt.LAYERS[2], NEAR = LoadingArt.LAYERS[3];
	private static float lookX, lookY;
	private static long lastFrame = System.currentTimeMillis();

	/**
	 * Our own picture: a night sky with an aurora over three ranges of mountains. The layers shift a little with
	 * the mouse (nearer ones more) and sway slowly on their own, and stars twinkle over the sky.
	 */
	private static void night(GuiGraphics g, int w, int h, float time) {
		Minecraft mc = Minecraft.getInstance();
		// follow the mouse only while the window has it; outside (alt-tab) the cursor can be anywhere, so ease back to the middle
		float mx = 0, my = 0;
		if (mc.isWindowActive()) {
			mx = Math.max(-0.5f, Math.min(0.5f, (float) (mc.mouseHandler.xpos() / Math.max(1, mc.getWindow().getScreenWidth())) - 0.5f));
			my = Math.max(-0.5f, Math.min(0.5f, (float) (mc.mouseHandler.ypos() / Math.max(1, mc.getWindow().getScreenHeight())) - 0.5f));
		}
		long now = System.currentTimeMillis();
		float k = 1 - (float) Math.exp(-Math.min(100, now - lastFrame) / 250.0);
		lastFrame = now;
		lookX += (mx - lookX) * k;
		lookY += (my - lookY) * k;
		// cover the screen with a little to spare for the shifting
		float cover = Math.max(w / 1920f, h / 1080f) * 1.06f;
		layer(g, SKY, w, h, cover, 0.15f, time, 0);
		LoadingArt.aurora(g, LoadingArt.AURORA, w, h, 1, time);
		boolean winter = Winter.on();
		if (!winter) specks(g, w, h / 2, time);
		layer(g, FAR, w, h, cover, 0.35f, time, 1);
		layer(g, MID, w, h, cover, 0.6f, time, 2);
		layer(g, NEAR, w, h, cover, 1f, time, 3);
		if (winter) Winter.snow(g, w, h, 1, lookX);
		vignette(g, w, h);
		Draw.grain(g, 0, 0, w, h);
	}

	private static void layer(GuiGraphics g, Identifier id, int w, int h, float cover, float depth, float time, int i) {
		float iw = 1920 * cover, ih = 1080 * cover;
		float sway = (float) Math.sin(time * 0.05f + i * 1.3f) * 4 * depth;
		float x = (w - iw) / 2 - lookX * w * 0.025f * depth + sway, y = (h - ih) / 2 - lookY * h * 0.015f * depth;
		g.pose().pushMatrix();
		g.pose().translate(x, y);
		g.pose().scale(cover, cover);
		g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, id, 0, 0, 0, 0, 1920, 1080, 1920, 1080, 1920, 1080, 0xFFFFFFFF);
		if (i > 0 && Winter.on()) g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, Winter.COVERS[i - 1], 0, Winter.COVER_TOP, 0, 0, 1920, Winter.COVER_H, 1920, Winter.COVER_H, 1920, Winter.COVER_H, 0xFFFFFFFF);
		g.pose().popMatrix();
	}

	/** A veil over the picture, so it stays behind the menu, and darker edges that pull the eye to the middle. */
	private static void vignette(GuiGraphics g, int w, int h) {
		g.fill(0, 0, w, h, 0x5C14161E);
		g.fillGradient(0, 0, w, h / 3, 0x50000000, 0);
		g.fillGradient(0, h * 2 / 3, w, h, 0, 0x70000000);
	}

	private static void air(GuiGraphics g, int w, int h, float time) {
		if (Winter.on()) Winter.snow(g, w, h, 1, 0);
		else specks(g, w, h, time);
	}

	/** Faint specks drift upwards and twinkle. */
	private static void specks(GuiGraphics g, int w, int h, float time) {
		Draw.begin(g);
		for (int i = 0; i < SPECKS; i++) {
			float speed = 4 + rand(i, 1) * 10;
			float x = rand(i, 2) * w + (float) Math.sin(time * 0.3f + i) * 6;
			float y = h - ((rand(i, 3) * (h + 20) + time * speed) % (h + 20)) + 10;
			float twinkle = 0.5f + 0.5f * (float) Math.sin(time * (0.8f + rand(i, 4)) + i * 1.3f);
			int a = (int) (40 + 120 * twinkle * rand(i, 5));
			int size = rand(i, 6) > 0.85f ? 2 : 1;
			int color = rand(i, 7) > 0.5f ? t().accent2() : 0xFFFFFF;
			Draw.solid(g, (int) x, (int) y, (int) x + size, (int) y + size, Draw.withAlpha(color, a));
		}
		Draw.end(g);
	}
}
