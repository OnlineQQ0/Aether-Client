package dev.aether.ui;

import com.mojang.blaze3d.platform.NativeImage;
import dev.aether.AetherClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.MipmapStrategy;
import net.minecraft.client.renderer.texture.ReloadableTexture;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.client.resources.metadata.texture.TextureMetadataSection;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.ARGB;
import net.minecraft.util.Util;

import java.io.IOException;
import java.io.InputStream;
import java.util.Random;

/**
 * The loading screen: the night sky of the menu, the mark and the wordmark, a thin violet progress line. It is drawn
 * while the game loads its resources, so nothing here may depend on them: the sky is plain shapes and the logo is a
 * picture read straight from the mod's jar, the way the game reads its own Mojang logo.
 */
public final class LoadingArt {
	public static final Identifier LOGO = Identifier.fromNamespaceAndPath(AetherClient.MOD_ID, "textures/gui/loading_logo.png");
	private static final int LOGO_W = 591, LOGO_H = 112;

	private static final int SKY_TOP = 0x0A0C14, SKY_BOTTOM = 0x171330, GROUND = 0x11141D;
	private static final int AURORA_TEAL = 0x5FE0B8, AURORA_VIOLET = 0x8A5CFF;
	private static final int ACCENT = 0x8A5CFF, ACCENT_2 = 0x4CC9F0;
	private static final float[][] STARS = stars(140);

	private LoadingArt() {
	}

	private static float[][] stars(int count) {
		Random random = new Random(0xAE7E4L);
		float[][] stars = new float[count][];
		for (int i = 0; i < count; i++) {
			// x, y (share of the screen, denser up top), size, twinkle phase
			stars[i] = new float[]{random.nextFloat(), (float) Math.pow(random.nextFloat(), 1.6) * 0.8f, random.nextFloat() < 0.12f ? 2 : 1, random.nextFloat() * 6.28f};
		}
		return stars;
	}

	/** The sky, at the given opacity (0-1). */
	public static void background(GuiGraphics g, int width, int height, float alpha) {
		int a = Math.round(alpha * 255);
		if (a <= 0) return;
		g.fillGradient(0, 0, width, height, ARGB.color(a, SKY_TOP), ARGB.color(a, SKY_BOTTOM));
		// two soft aurora bands across the upper third, teal over violet
		int band = Math.max(8, height / 7);
		int teal = Math.round(alpha * 34), violet = Math.round(alpha * 30);
		g.fillGradient(0, height / 5 - band, width, height / 5, ARGB.color(0, AURORA_TEAL), ARGB.color(teal, AURORA_TEAL));
		g.fillGradient(0, height / 5, width, height / 5 + band, ARGB.color(teal, AURORA_TEAL), ARGB.color(0, AURORA_TEAL));
		g.fillGradient(0, height / 3 - band, width, height / 3, ARGB.color(0, AURORA_VIOLET), ARGB.color(violet, AURORA_VIOLET));
		g.fillGradient(0, height / 3, width, height / 3 + band, ARGB.color(violet, AURORA_VIOLET), ARGB.color(0, AURORA_VIOLET));
		// the ground fades in at the bottom, as the menu's mountains do
		g.fillGradient(0, height * 3 / 4, width, height, ARGB.color(0, GROUND), ARGB.color(Math.round(alpha * 200), GROUND));
		double time = Util.getMillis() / 1000.0;
		for (float[] star : STARS) {
			float twinkle = 0.55f + 0.45f * (float) Math.sin(time * 1.3 + star[3]);
			int x = Math.round(star[0] * width), y = Math.round(star[1] * height), size = (int) star[2];
			g.fill(x, y, x + size, y + size, ARGB.color(Math.round(alpha * twinkle * 200), 0xFFFFFF));
		}
	}

	/** The mark and the wordmark, centred on (cx, cy), the given width wide. */
	public static void logo(GuiGraphics g, int cx, int cy, int width, float alpha) {
		int height = Math.round(width * (float) LOGO_H / LOGO_W);
		g.blit(RenderPipelines.GUI_TEXTURED, LOGO, cx - width / 2, cy - height / 2, 0, 0, width, height, LOGO_W, LOGO_H, LOGO_W, LOGO_H, ARGB.white(alpha));
	}

	/** A one-pixel line: a faint track and the loaded share filled from violet into the second accent. */
	public static void progress(GuiGraphics g, int left, int y, int width, float progress, float alpha) {
		if (alpha <= 0) return;
		g.fill(left, y, left + width, y + 1, ARGB.color(Math.round(alpha * 30), 0xFFFFFF));
		lit(g, left, y, width, 0, Math.max(0, Math.min(1, progress)), alpha);
	}

	/** A one-pixel line with a short violet segment gliding along it, for waits that have no progress to show. */
	public static void waiting(GuiGraphics g, int left, int y, int width) {
		g.fill(left, y, left + width, y + 1, ARGB.color(30, 0xFFFFFF));
		float t = (Util.getMillis() % 1400L) / 1400f;
		float eased = t < 0.5f ? 2 * t * t : 1 - (float) Math.pow(-2 * t + 2, 2) / 2;
		float from = eased * (1 - 1 / 3f);
		lit(g, left, y, width, from, from + 1 / 3f, 1);
	}

	/**
	 * The lit part of a line, between two shares of its width. Drawn in real screen pixels with the edge pixels
	 * partly covered: in GUI units a moving end steps by two or three pixels at a time and reads as jerky.
	 */
	private static void lit(GuiGraphics g, int left, int y, int width, float from, float to, float alpha) {
		float scale = (float) Minecraft.getInstance().getWindow().getGuiScale();
		float start = (left + width * from) * scale, end = (left + width * to) * scale;
		int top = Math.round(y * scale), bottom = top + Math.max(1, Math.round(scale));
		g.pose().pushMatrix();
		g.pose().scale(1 / scale, 1 / scale);
		for (int x = (int) Math.floor(start); x < end; x++) {
			float cover = Math.min(x + 1, end) - Math.max(x, start);
			float along = (x + 0.5f - left * scale) / (width * scale);
			g.fill(x, top, x + 1, bottom, ARGB.color(Math.round(alpha * cover * 255), mix(ACCENT, ACCENT_2, along)));
		}
		g.pose().popMatrix();
	}

	/**
	 * Eases a shown value toward a target by time rather than per frame, so it moves at the same pace at any frame
	 * rate and glides over the steps of a value that only changes on game ticks.
	 */
	public static final class Follower {
		private float value = -1;
		private long last;

		public float follow(float target, float perSecond) {
			long now = Util.getMillis();
			if (value < 0) value = target;
			else value += (target - value) * (1 - (float) Math.exp(-(now - last) / 1000f * perSecond));
			last = now;
			return value;
		}
	}

	private static int mix(int from, int to, float t) {
		int r = Math.round((from >> 16 & 255) + ((to >> 16 & 255) - (from >> 16 & 255)) * t);
		int g = Math.round((from >> 8 & 255) + ((to >> 8 & 255) - (from >> 8 & 255)) * t);
		int b = Math.round((from & 255) + ((to & 255) - (from & 255)) * t);
		return r << 16 | g << 8 | b;
	}

	/** The logo picture, read from the jar: the resource manager is what is being loaded when this is first drawn. */
	public static final class LogoTexture extends ReloadableTexture {
		public LogoTexture() {
			super(LOGO);
		}

		@Override
		public TextureContents loadContents(ResourceManager resources) throws IOException {
			try (InputStream in = LoadingArt.class.getResourceAsStream("/assets/aether/textures/gui/loading_logo.png")) {
				if (in == null) throw new IOException("loading_logo.png is missing from the jar");
				return new TextureContents(NativeImage.read(in), new TextureMetadataSection(true, true, MipmapStrategy.MEAN, 0.0F));
			}
		}
	}
}
