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
	/** Where the mark ends and each letter of the wordmark lies in the logo picture, in its pixels. */
	private static final int MARK_END = 124;
	private static final int[][] LETTERS = {{140, 224}, {224, 289}, {289, 364}, {364, 441}, {441, 511}, {511, 591}};
	private static final String[] LAYER_NAMES = {"sky", "mountains_far", "mountains_mid", "mountains_near"};
	/** The aurora that drifts over the sky, here and in the menu; drawn by branding/make_aurora.py. */
	public static final Identifier AURORA = Identifier.fromNamespaceAndPath(AetherClient.MOD_ID, "loading/aurora_band");
	private static final int BAND_W = 2048, BAND_H = 512, STRIPS = 160;
	/**
	 * The sky and mountains, here and in the menu. They are read from the jar, because the first loading screen shows
	 * before any resources are loaded; the menu draws the same textures, so its first frame has nothing left to read.
	 */
	public static final Identifier[] LAYERS = java.util.Arrays.stream(LAYER_NAMES)
			.map(name -> Identifier.fromNamespaceAndPath(AetherClient.MOD_ID, "loading/" + name)).toArray(Identifier[]::new);
	private static final int LAYER_W = 1920, LAYER_H = 1080;

	private static final int SKY_TOP = 0x08090E, GROUND = 0x0E1016;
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

	/**
	 * The night of the menu, settling: the sky, then the mountain layers rising a few units into place one after
	 * another, nearer ones further, under twinkling stars. since is the time in ms since the screen first showed.
	 */
	public static void background(GuiGraphics g, int width, int height, float alpha, long since) {
		int a = Math.round(alpha * 255);
		if (a <= 0) return;
		g.fill(0, 0, width, height, ARGB.color(a, GROUND));
		float settle = at(since, 0, 1400);
		float scale = Math.max(width / (float) LAYER_W, height / (float) LAYER_H);
		int w = (int) Math.ceil(LAYER_W * scale), h = (int) Math.ceil(LAYER_H * scale);
		boolean winter = Winter.on();
		for (int i = 0; i < LAYERS.length; i++) {
			float lift = i == 0 ? 0 : (2 + 4f * i) * (1 - settle);
			float shown = i == 0 ? 1 : at(since, i * 120, 700);
			g.pose().pushMatrix();
			g.pose().translate((width - w) / 2f, height - h + lift);
			g.blit(RenderPipelines.GUI_TEXTURED, LAYERS[i], 0, 0, 0, 0, w, h, LAYER_W, LAYER_H, LAYER_W, LAYER_H, ARGB.white(alpha * shown));
			if (winter && i > 0) {
				float top = Winter.COVER_TOP * scale;
				g.pose().translate(0, top);
				g.blit(RenderPipelines.GUI_TEXTURED, Winter.COVERS[i - 1], 0, 0, 0, 0, w, Math.round(h - top), LAYER_W, Winter.COVER_H, LAYER_W, Winter.COVER_H, ARGB.white(alpha * shown));
			}
			g.pose().popMatrix();
			if (i == 0) aurora(g, AURORA, width, height, alpha * at(since, 120, 700), since / 1000.0);
		}
		g.fillGradient(0, Math.round(height * 0.35f), width, height, ARGB.color(0, GROUND), ARGB.color(Math.round(alpha * 230), GROUND));
		g.fill(0, 0, width, height, ARGB.color(Math.round(alpha * 90), SKY_TOP));
		double time = since / 1000.0;
		float starsIn = at(since, 0, 600);
		if (winter) {
			// the twinkling squares would pass for square flakes; the sky's picture has stars of its own
			Winter.snow(g, width, height, alpha * starsIn, 0);
			return;
		}
		Draw.begin(g);
		for (float[] star : STARS) {
			float twinkle = 0.45f + 0.55f * (0.5f + 0.5f * (float) Math.sin(time * 2.4 + star[3]));
			int x = Math.round(star[0] * width), y = Math.round(star[1] * height), size = (int) star[2];
			Draw.solid(g, x, y, x + size, y + size, ARGB.color(Math.round(alpha * starsIn * twinkle * 200), 0xFFFFFF));
		}
		Draw.end(g);
	}

	/**
	 * The aurora band in narrow upright strips, each lifted by a slow wave of its own place along the band, so the
	 * curtains ripple while the band drifts sideways; a second, fainter copy drifts the other way. The band wraps around
	 * seamlessly, so it drifts for ever. Same movement as the launcher's sky.
	 */
	public static void aurora(GuiGraphics g, Identifier band, int width, int height, float alpha, double seconds) {
		if (alpha <= 0) return;
		float top = height * 0.01f, tall = height * 0.46f, scale = tall / BAND_H;
		float stripWidth = (float) width / STRIPS;
		int source = Math.max(1, Math.round(stripWidth / scale));
		Quads strips = new Quads(g, Tex.setup(band), STRIPS * 2 + 4);
		for (int copy = 0; copy < 2; copy++) {
			float speed = copy == 0 ? 7 : -4.5f, strength = alpha * (copy == 0 ? 0.6f : 0.32f);
			for (int i = 0; i < STRIPS; i++) {
				float x = i * stripWidth;
				int u = Math.floorMod(Math.round(x / scale + (float) seconds * speed + copy * 731), BAND_W);
				double turn = (double) u / BAND_W * 2 * Math.PI;
				double wave = Math.sin(turn * 3 + seconds * 0.35 + copy * 2) * 0.03 + Math.sin(turn * 8 - seconds * 0.6) * 0.01;
				float shimmer = 0.7f + 0.3f * (float) Math.sin(turn * 13 + seconds * 0.9 + copy * 1.7);
				int first = Math.min(source, BAND_W - u);
				strip(strips, x, top + (float) wave * height, u, first, scale, tall, strength * shimmer);
				if (first < source) strip(strips, x + first * scale, top + (float) wave * height, 0, source - first, scale, tall, strength * shimmer);
			}
		}
		strips.submit(g);
	}

	private static void strip(Quads strips, float x, float y, int u, int columns, float scale, float tall, float alpha) {
		strips.add(x, y, x + (columns + 1) * scale, y + tall, u / (float) BAND_W, 0, (u + columns) / (float) BAND_W, 1, ARGB.white(alpha));
	}

	/** The mark rises into place, then the letters of the wordmark follow one by one, all from the one picture. */
	public static void logo(GuiGraphics g, int cx, int cy, int width, float alpha, long since) {
		float scale = (float) width / LOGO_W;
		float left = cx - width / 2f, top = cy - LOGO_H * scale / 2f;
		float mark = at(since, 80, 520);
		piece(g, left, top, scale, 0, MARK_END, alpha * mark, (1 - mark) * 5);
		for (int i = 0; i < LETTERS.length; i++) {
			float letter = at(since, 300 + i * 55, 420);
			piece(g, left, top, scale, LETTERS[i][0], LETTERS[i][1], alpha * letter, (1 - letter) * 4);
		}
	}

	private static void piece(GuiGraphics g, float left, float top, float scale, int from, int to, float alpha, float lift) {
		if (alpha <= 0) return;
		g.pose().pushMatrix();
		g.pose().translate(left + from * scale, top + lift);
		g.blit(RenderPipelines.GUI_TEXTURED, LOGO, 0, 0, from, 0, Math.round((to - from) * scale), Math.round(LOGO_H * scale), to - from, LOGO_H, LOGO_W, LOGO_H, ARGB.white(alpha));
		g.pose().popMatrix();
	}

	/** 0 to 1 over ms, starting delay ms after the screen showed, on the design system's ease-out. */
	private static float at(long since, int delay, int ms) {
		float t = Math.max(0, Math.min(1, (since - delay) / (float) ms));
		float u = 1 - t;
		return 1 - u * u * u * u;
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
		Draw.begin(g);
		for (int x = (int) Math.floor(start); x < end; x++) {
			float cover = Math.min(x + 1, end) - Math.max(x, start);
			float along = (x + 0.5f - left * scale) / (width * scale);
			Draw.solid(g, x, top, x + 1, bottom, ARGB.color(Math.round(alpha * cover * 255), mix(ACCENT, ACCENT_2, along)));
		}
		Draw.end(g);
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

	/** Pictures read from the jar: the resource manager is what is being loaded when these are first drawn. */
	public static final class JarTexture extends ReloadableTexture {
		private final String path;

		public JarTexture(Identifier id, String path) {
			super(id);
			this.path = path;
		}

		public static void registerAll(net.minecraft.client.renderer.texture.TextureManager textures) {
			textures.registerAndLoad(LOGO, new JarTexture(LOGO, "/assets/aether/textures/gui/loading_logo.png"));
			for (int i = 0; i < LAYERS.length; i++) textures.registerAndLoad(LAYERS[i], new JarTexture(LAYERS[i], "/assets/aether/textures/menu/" + LAYER_NAMES[i] + ".png"));
			textures.registerAndLoad(AURORA, new JarTexture(AURORA, "/assets/aether/textures/menu/aurora_band.png"));
			if (!Winter.SEASON) return;
			for (Identifier cover : Winter.COVERS) textures.registerAndLoad(cover, new JarTexture(cover, "/assets/aether/textures/menu/" + cover.getPath().substring("loading/".length()) + ".png"));
		}

		@Override
		public TextureContents loadContents(ResourceManager resources) throws IOException {
			try (InputStream in = LoadingArt.class.getResourceAsStream(path)) {
				if (in == null) throw new IOException(path + " is missing from the jar");
				return new TextureContents(NativeImage.read(in), new TextureMetadataSection(true, true, MipmapStrategy.MEAN, 0.0F));
			}
		}
	}
}
