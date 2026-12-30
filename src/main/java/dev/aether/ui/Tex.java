package dev.aether.ui;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import dev.aether.AetherClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Runtime generated, smoothly filtered pictures: anti-aliased circles/rings for rounded corners and icons rasterized
 * from SVG, all in one texture (see {@link Atlas}). Everything is generated at the real on-screen pixel size, so nothing
 * gets scaled by the GPU and edges stay clean at any GUI scale.
 */
public final class Tex {
	private static final Map<String, Identifier> CACHE = new HashMap<>();
	private static final Map<String, SvgIcon> ICONS = new java.util.concurrent.ConcurrentHashMap<>();
	private static int counter;

	private Tex() {
	}

	private static final class SmoothTexture extends DynamicTexture {
		SmoothTexture(String name, NativeImage image, FilterMode filter) {
			super(() -> name, image);
			this.sampler = RenderSystem.getSamplerCache().getClampToEdge(filter);
		}
	}

	private static Identifier upload(String key, int w, int h, int[] argb) {
		return upload(key, w, h, argb, FilterMode.LINEAR);
	}

	private static Identifier upload(String key, int w, int h, int[] argb, FilterMode filter) {
		NativeImage image = new NativeImage(w, h, true);
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) image.setPixel(x, y, argb[y * w + x]);
		}
		Identifier id = Identifier.fromNamespaceAndPath(AetherClient.MOD_ID, "generated/" + (counter++));
		SmoothTexture texture = new SmoothTexture(id.toString(), image, filter);
		Minecraft.getInstance().getTextureManager().register(id, texture);
		CACHE.put(key, id);
		return id;
	}

	/** Pictures of the shared texture by what they show and their size in real pixels. */
	private static final Atlas.Spot[] CIRCLES = new Atlas.Spot[512];
	private static final Atlas.Spot[][] RINGS = new Atlas.Spot[8][512];
	private static final Map<String, Atlas.Spot[]> ICON_SPOTS = new HashMap<>();
	private static final Map<String, Atlas.Spot> SHAPES = new HashMap<>();
	private static Atlas.Spot glow;

	/** A filled anti-aliased circle of the given diameter in real pixels, white. */
	static Atlas.Spot circleSpot(int diameter) {
		diameter = Math.min(diameter, CIRCLES.length - 1);
		Atlas.Spot spot = CIRCLES[diameter];
		if (Atlas.fresh(spot)) return spot;
		return CIRCLES[diameter] = Atlas.add(diameter, diameter, ringPixels(diameter, diameter / 2.0));
	}

	/** An anti-aliased ring: outer diameter and line thickness in pixels. */
	static Atlas.Spot ringSpot(int diameter, int thickness) {
		diameter = Math.min(diameter, CIRCLES.length - 1);
		thickness = Math.min(thickness, RINGS.length - 1);
		Atlas.Spot spot = RINGS[thickness][diameter];
		if (Atlas.fresh(spot)) return spot;
		return RINGS[thickness][diameter] = Atlas.add(diameter, diameter, ringPixels(diameter, thickness));
	}

	private static int[] ringPixels(int d, double thickness) {
		int[] px = new int[d * d];
		double r = d / 2.0, inner = r - thickness;
		int sub = 4;
		for (int y = 0; y < d; y++) {
			for (int x = 0; x < d; x++) {
				// 4x4 supersampling for the coverage
				int hits = 0;
				for (int sy = 0; sy < sub; sy++) {
					for (int sx = 0; sx < sub; sx++) {
						double fx = x + (sx + 0.5) / sub - r, fy = y + (sy + 0.5) / sub - r;
						double dist = Math.sqrt(fx * fx + fy * fy);
						if (dist <= r && dist >= inner) hits++;
					}
				}
				int a = hits * 255 / (sub * sub);
				px[y * d + x] = (a << 24) | 0xFFFFFF;
			}
		}
		return px;
	}

	/** Soft round light: white, alpha falling off smoothly from the centre to nothing at the edge. */
	static Atlas.Spot glowSpot() {
		if (Atlas.fresh(glow)) return glow;
		int d = 128;
		int[] px = new int[d * d];
		for (int y = 0; y < d; y++) {
			for (int x = 0; x < d; x++) {
				double fx = (x + 0.5) / d * 2 - 1, fy = (y + 0.5) / d * 2 - 1;
				double t = Math.max(0, 1 - Math.sqrt(fx * fx + fy * fy));
				int a = (int) Math.round(255 * t * t * (3 - 2 * t));
				px[y * d + x] = (a << 24) | 0xFFFFFF;
			}
		}
		return glow = Atlas.add(d, d, px);
	}

	/**
	 * Soft white particle shapes, 64x64 with smooth edges: "star" (four points), "diamond", "heart", "ring",
	 * "spark" (a glow squashed to a streak when drawn stretched).
	 */
	static Atlas.Spot shapeSpot(String name) {
		Atlas.Spot known = SHAPES.get(name);
		if (Atlas.fresh(known)) return known;
		int d = 64, sub = 3;
		int[] px = new int[d * d];
		for (int y = 0; y < d; y++) {
			for (int x = 0; x < d; x++) {
				double cover = 0;
				for (int sy = 0; sy < sub; sy++) {
					for (int sx = 0; sx < sub; sx++) {
						double fx = (x + (sx + 0.5) / sub) / d * 2 - 1, fy = (y + (sy + 0.5) / sub) / d * 2 - 1;
						cover += shapeAlpha(name, fx, fy);
					}
				}
				int a = (int) Math.round(255 * Math.min(1, cover / (sub * sub)));
				px[y * d + x] = (a << 24) | 0xFFFFFF;
			}
		}
		Atlas.Spot spot = Atlas.add(d, d, px);
		SHAPES.put(name, spot);
		return spot;
	}

	private static double shapeAlpha(String name, double x, double y) {
		double ax = Math.abs(x), ay = Math.abs(y), r = Math.sqrt(x * x + y * y);
		return switch (name) {
			case "star" -> {
				// astroid with a soft rim, plus a bright round core
				double v = Math.pow(ax, 0.55) + Math.pow(ay, 0.55);
				double edge = Math.max(0, Math.min(1, (1 - v) / 0.25));
				double core = Math.max(0, 1 - r / 0.35);
				yield Math.min(1, edge + core * core);
			}
			case "diamond" -> Math.max(0, Math.min(1, (1 - (ax + ay)) / 0.08));
			case "heart" -> {
				double hx = x * 1.15, hy = -y * 1.15 + 0.15;
				double f = Math.pow(hx * hx + hy * hy - 1, 3) - hx * hx * hy * hy * hy;
				yield f <= 0 ? 1 : 0;
			}
			case "ring" -> r <= 1 && r >= 0.86 ? 1 : 0;
			default -> {
				double t = Math.max(0, 1 - r);
				yield t * t * (3 - 2 * t);
			}
		};
	}

	/** A picture redrawn on the CPU: write to {@code image}, then {@code upload}. */
	public record Canvas(Identifier id, DynamicTexture texture, NativeImage image) {
		public void upload() {
			texture.upload();
		}
	}

	/** A blank canvas; the previous one under this key is released. */
	public static Canvas canvas(String key, int w, int h) {
		Identifier old = CACHE.remove(key);
		if (old != null) Minecraft.getInstance().getTextureManager().release(old);
		NativeImage image = new NativeImage(w, h, true);
		Identifier id = Identifier.fromNamespaceAndPath(AetherClient.MOD_ID, "generated/" + (counter++));
		SmoothTexture texture = new SmoothTexture(id.toString(), image, FilterMode.LINEAR);
		Minecraft.getInstance().getTextureManager().register(id, texture);
		CACHE.put(key, id);
		return new Canvas(id, texture, image);
	}

	/** Uploads a whole picture (ARGB pixels); the previous one under this key is released. */
	public static Identifier picture(String key, int w, int h, int[] argb) {
		Identifier old = CACHE.remove(key);
		if (old != null) Minecraft.getInstance().getTextureManager().release(old);
		return upload(key, w, h, argb);
	}

	/** Text rasterized from one of the client's fonts at its real pixel size, so it stays sharp at any scale. */
	public record Text(Identifier id, int width, int height) {
	}

	private static final Map<String, java.awt.Font> FONTS = new java.util.concurrent.ConcurrentHashMap<>();
	private static final Map<String, Text> TEXTS = new HashMap<>();

	public static Text text(String s, String fontFile, int pixels) {
		String key = "t" + fontFile + "_" + pixels + "_" + s;
		Text cached = TEXTS.get(key);
		if (cached != null) return cached;
		java.awt.Font font = FONTS.computeIfAbsent(fontFile, Tex::loadFont).deriveFont((float) pixels);
		java.awt.image.BufferedImage probe = new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D pg = probe.createGraphics();
		pg.setRenderingHint(java.awt.RenderingHints.KEY_FRACTIONALMETRICS, java.awt.RenderingHints.VALUE_FRACTIONALMETRICS_ON);
		java.awt.FontMetrics fm = pg.getFontMetrics(font);
		int w = Math.max(1, (int) Math.ceil(fm.getStringBounds(s, pg).getWidth()) + 2), h = Math.max(1, fm.getAscent() + fm.getDescent());
		pg.dispose();
		java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = img.createGraphics();
		g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(java.awt.RenderingHints.KEY_FRACTIONALMETRICS, java.awt.RenderingHints.VALUE_FRACTIONALMETRICS_ON);
		g.setFont(font);
		g.setColor(java.awt.Color.WHITE);
		g.drawString(s, 1, fm.getAscent());
		g.dispose();
		int[] px = img.getRGB(0, 0, w, h, null, 0, w);
		Text t = new Text(upload(key, w, h, px), w, h);
		TEXTS.put(key, t);
		return t;
	}

	public static final int NOISE = 128;

	/** White noise, alpha 0-3: drawn 1:1 over the menu as dithering (see Draw.grain). */
	public static Identifier noise() {
		Identifier id = CACHE.get("noise");
		if (id != null) return id;
		java.util.Random random = new java.util.Random(0xAE7E4L);
		int[] px = new int[NOISE * NOISE];
		for (int i = 0; i < px.length; i++) px[i] = (random.nextInt(4) << 24) | 0xFFFFFF;
		return upload("noise", NOISE, NOISE, px, FilterMode.NEAREST);
	}

	/** Icon by Lucide name, rasterized at size x size real pixels. */
	static Atlas.Spot iconSpot(String name, int size) {
		Atlas.Spot[] sizes = ICON_SPOTS.get(name);
		if (sizes == null || size >= sizes.length) {
			sizes = sizes == null ? new Atlas.Spot[Math.max(64, size + 1)] : java.util.Arrays.copyOf(sizes, size + 1);
			ICON_SPOTS.put(name, sizes);
		}
		if (Atlas.fresh(sizes[size])) return sizes[size];
		SvgIcon svg = ICONS.computeIfAbsent(name, Tex::loadSvg);
		// keep strokes at least ~1.4 real pixels so small icons stay visible
		float stroke = (float) Math.max(2.0, 1.4 * 24.0 / size);
		return sizes[size] = Atlas.add(size, size, svg.render(size, Math.min(stroke, 3.2f)));
	}

	private record Mask(Identifier sprite, int pixel) {
	}

	private static final Map<Mask, Atlas.Spot> MASKS = new HashMap<>();

	/** After the resource packs changed: the sprites may look different. */
	public static void forgetMasks() {
		MASKS.clear();
	}

	/** What isn't transparent of one of the game's GUI sprites, in white, every pixel as many real ones wide; null when there is none. */
	static Atlas.Spot maskSpot(Identifier sprite, int pixel) {
		Mask mask = new Mask(sprite, pixel);
		Atlas.Spot known = MASKS.get(mask);
		if (Atlas.fresh(known)) return known;
		var picture = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.GUI).getSprite(sprite).contents();
		int width = picture.width() * pixel, height = picture.height() * pixel;
		if (width > 512 || height > 512) return null;
		int[] argb = new int[width * height];
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) argb[y * width + x] = picture.isTransparent(0, x / pixel, y / pixel) ? 0xFFFFFF : 0xFFFFFFFF;
		}
		Atlas.Spot spot = Atlas.add(width, height, argb);
		MASKS.put(mask, spot);
		return spot;
	}

	/** Icon colored with a left-to-right gradient baked into the texture. */
	static Atlas.Spot iconGradientSpot(String name, int size, int left, int right) {
		String key = "g" + name + "_" + size + "_" + left + "_" + right;
		Atlas.Spot known = SHAPES.get(key);
		if (Atlas.fresh(known)) return known;
		SvgIcon svg = ICONS.computeIfAbsent(name, Tex::loadSvg);
		int[] px = svg.render(size, (float) Math.max(2.0, 1.4 * 24.0 / size));
		for (int y = 0; y < size; y++) {
			for (int x = 0; x < size; x++) {
				int i = y * size + x;
				int rgb = Draw.mix(left, right, (x + 0.5f) / size) & 0xFFFFFF;
				px[i] = (px[i] & 0xFF000000) | rgb;
			}
		}
		Atlas.Spot spot = Atlas.add(size, size, px);
		SHAPES.put(key, spot);
		return spot;
	}

	/** A whole texture for {@link Quads}. */
	public static TextureSetup setup(Identifier id) {
		AbstractTexture texture = Minecraft.getInstance().getTextureManager().getTexture(id);
		return TextureSetup.singleTexture(texture.getTextureView(), texture.getSampler());
	}

	/**
	 * Loads fonts and icons and runs Java2D once, on the calling thread. The first text and icons drawn otherwise pay
	 * for starting the font scaler and the antialiasing pipeline, which held the first frame of the menu for a tenth of
	 * a second; called on a background thread while the game loads, that cost is gone by the time the menu shows.
	 */
	public static void warmUp(List<String> fonts, List<String> icons) {
		java.awt.image.BufferedImage scratch = new java.awt.image.BufferedImage(64, 64, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = scratch.createGraphics();
		g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setRenderingHint(java.awt.RenderingHints.KEY_FRACTIONALMETRICS, java.awt.RenderingHints.VALUE_FRACTIONALMETRICS_ON);
		for (String file : fonts) {
			g.setFont(FONTS.computeIfAbsent(file, Tex::loadFont).deriveFont(20f));
			g.drawString("Aether 0", 1, 30);
		}
		g.dispose();
		for (String name : icons) ICONS.computeIfAbsent(name, Tex::loadSvg).render(24, 2);
	}

	private static java.awt.Font loadFont(String file) {
		try (InputStream in = Tex.class.getResourceAsStream("/assets/aether/font/" + file)) {
			return java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, in);
		} catch (Exception e) {
			AetherClient.LOG.error("Could not load font {}", file, e);
			return new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, 12);
		}
	}

	private static SvgIcon loadSvg(String name) {
		try (InputStream in = Tex.class.getResourceAsStream("/assets/aether/icons/" + name + ".svg")) {
			if (in == null) throw new IOException("missing icon " + name);
			return new SvgIcon(new String(in.readAllBytes(), StandardCharsets.UTF_8));
		} catch (IOException | RuntimeException e) {
			AetherClient.LOG.error("Could not load icon {}", name, e);
			return new SvgIcon("");
		}
	}
}
