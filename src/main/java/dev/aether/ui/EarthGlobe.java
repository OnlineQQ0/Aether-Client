package dev.aether.ui;

import com.mojang.blaze3d.platform.NativeImage;
import dev.aether.AetherClient;
import dev.aether.config.ConfigManager;
import dev.aether.config.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.InputStream;

/**
 * A dotted Earth you can spin: an orthographic sphere worked out per pixel on the CPU and uploaded as a texture.
 * Each pixel's place on the map is kept in a table, so spinning is just an offset; only tilting rebuilds the table.
 */
final class EarthGlobe {
	private static final int MAX_SIZE = 420, FRAME_MS = 33, LEVELS = 16;

	private byte[] map;
	private int mapW, mapH;
	private boolean mapFailed;

	private Tex.Canvas canvas;
	private int size;
	/** For every pixel on the disk: where in the image, where on the map, and how it's lit. */
	private int[] pixelX, pixelY, row, col;
	private byte[] shade, edge;
	private int count;
	private float builtTilt = Float.NaN;
	private int[] palette;
	private int paletteKey;
	private long lastFrame;
	private int paintedShift, paintedSize, paintedPalette;
	private float paintedTilt = Float.NaN;

	/** Longitude and latitude facing you. */
	float lon = 20, lat = 25;
	/** Where the view is gliding to, while {@code gliding}. */
	private float targetLon, targetLat;
	private boolean gliding;
	/** Turns slowly until there's something to look at or you take over. */
	boolean spin = true;

	private void loadMap() {
		if (map != null || mapFailed) return;
		Identifier id = Identifier.fromNamespaceAndPath(AetherClient.MOD_ID, "textures/earth_land.png");
		try (InputStream in = Minecraft.getInstance().getResourceManager().getResourceOrThrow(id).open(); NativeImage image = NativeImage.read(in)) {
			mapW = image.getWidth();
			mapH = image.getHeight();
			byte[] data = new byte[mapW * mapH];
			for (int y = 0; y < mapH; y++) {
				for (int x = 0; x < mapW; x++) data[y * mapW + x] = (byte) (image.getPixel(x, y) >> 16);
			}
			map = data;
		} catch (IOException | RuntimeException e) {
			mapFailed = true;
			AetherClient.LOG.error("Could not load the Earth map", e);
		}
	}

	void glideTo(float lon, float lat) {
		targetLon = lon;
		targetLat = lat;
		gliding = true;
		spin = false;
	}

	void drag(double dx, double dy, float radius) {
		gliding = false;
		spin = false;
		float perUnit = 90f / radius;
		lon = wrap(lon - (float) dx * perUnit);
		lat = Math.max(-80, Math.min(80, lat + (float) dy * perUnit));
	}

	private static float wrap(float degrees) {
		return ((degrees + 180) % 360 + 360) % 360 - 180;
	}

	private void animate(float seconds) {
		if (spin) lon = wrap(lon + seconds * 6);
		if (!gliding) return;
		float k = 1 - (float) Math.exp(-seconds * 4);
		float dLon = wrap(targetLon - lon);
		lon = wrap(lon + dLon * k);
		lat += (targetLat - lat) * k;
		if (Math.abs(dLon) < 0.05f && Math.abs(targetLat - lat) < 0.05f) gliding = false;
	}

	private void build(int newSize, float tilt) {
		if (newSize != size || canvas == null) {
			size = newSize;
			canvas = Tex.canvas("earth", size, size);
			int disk = size * size;
			pixelX = new int[disk];
			pixelY = new int[disk];
			row = new int[disk];
			col = new int[disk];
			shade = new byte[disk];
			edge = new byte[disk];
			builtTilt = Float.NaN;
		}
		builtTilt = tilt;
		double sinT = Math.sin(Math.toRadians(tilt)), cosT = Math.cos(Math.toRadians(tilt));
		double px = 2.0 / size;
		NativeImage image = canvas.image();
		int n = 0;
		for (int py = 0; py < size; py++) {
			double y = 1 - (py + 0.5) * px;
			for (int pxx = 0; pxx < size; pxx++) {
				double x = (pxx + 0.5) * px - 1;
				double rho = Math.sqrt(x * x + y * y);
				if (rho > 1 + px) {
					image.setPixel(pxx, py, 0);
					continue;
				}
				double r = Math.min(rho, 1), z = Math.sqrt(1 - r * r);
				double la, lo;
				if (r < 1e-9) {
					la = Math.toRadians(tilt);
					lo = 0;
				} else {
					la = Math.asin(z * sinT + y / r * r * cosT);
					lo = Math.atan2(x, z * cosT - y * sinT);
				}
				pixelX[n] = pxx;
				pixelY[n] = py;
				row[n] = Math.min(mapH - 1, (int) ((Math.PI / 2 - la) / Math.PI * mapH));
				col[n] = (int) Math.floor(lo / (2 * Math.PI) * mapW);
				// light from the upper left, a little in front
				double light = Math.max(0, x / rho0(r) * r * -0.42 + y * 0.55 + z * 0.72);
				shade[n] = (byte) Math.min(LEVELS - 1, (int) ((0.30 + 0.78 * light) * LEVELS));
				edge[n] = (byte) (int) (255 * Math.min(1, (1 + px - rho) / px));
				n++;
			}
		}
		count = n;
	}

	private static double rho0(double r) {
		return r < 1e-9 ? 1 : r;
	}

	private void buildPalette() {
		Theme t = ConfigManager.THEME;
		int key = t.accent2 * 31 + t.accent;
		if (palette != null && key == paletteKey) return;
		paletteKey = key;
		palette = new int[LEVELS * 16];
		int ocean = Draw.mix(0xFF070B16, t.accent2(), 0.10f);
		int land = Draw.mix(t.accent2(), 0xFFFFFFFF, 0.28f);
		for (int s = 0; s < LEVELS; s++) {
			float brightness = (s + 1f) / LEVELS;
			int darkOcean = Draw.mix(0xFF000000, ocean, Math.min(1, brightness + 0.2f)), darkLand = Draw.mix(0xFF000000, land, brightness);
			for (int v = 0; v < 16; v++) palette[s * 16 + v] = Draw.mix(darkOcean, darkLand, v / 15f);
		}
	}

	private void frame(int wanted) {
		long now = System.currentTimeMillis();
		if (now - lastFrame < FRAME_MS && canvas != null) return;
		float seconds = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1000f);
		lastFrame = now;
		animate(seconds);
		float tilt = Math.round(lat * 2) / 2f;
		if (wanted != size || canvas == null || tilt != builtTilt) build(wanted, tilt);
		buildPalette();
		int shift = Math.floorMod(Math.round((lon + 180) / 360f * mapW), mapW);
		// a globe that stands still is already painted
		if (shift == paintedShift && builtTilt == paintedTilt && size == paintedSize && paletteKey == paintedPalette) return;
		paintedShift = shift;
		paintedTilt = builtTilt;
		paintedSize = size;
		paintedPalette = paletteKey;
		NativeImage image = canvas.image();
		for (int i = 0; i < count; i++) {
			int c = col[i] + shift;
			if (c >= mapW) c -= mapW;
			else if (c < 0) c += mapW;
			int v = map[row[i] * mapW + c] & 255;
			int color = palette[shade[i] * 16 + (v >> 4)];
			int a = edge[i] & 255;
			image.setPixel(pixelX[i], pixelY[i], a == 255 ? color : a << 24 | color & 0xFFFFFF);
		}
		canvas.upload();
	}

	/** Draws the Earth centred on cx, cy. Returns false if the map couldn't be loaded. */
	boolean draw(GuiGraphics g, int cx, int cy, int radius) {
		loadMap();
		if (map == null) return false;
		int wanted = Math.min(MAX_SIZE, Math.max(64, Math.round(radius * 2 * Draw.pixelScale)));
		frame(wanted);
		Theme t = ConfigManager.THEME;
		Draw.glow(g, cx, cy, radius * 3 / 2, radius * 3 / 2, Draw.withAlpha(t.accent2(), 0x14));
		g.blit(RenderPipelines.GUI_TEXTURED, canvas.id(), cx - radius, cy - radius, 0, 0, radius * 2, radius * 2, size, size, size, size, Draw.fa(0xFFFFFFFF));
		return true;
	}

	/** {screen x, screen y, depth}: depth above 0 is the side facing you. Lift raises the point above the ground. */
	float[] project(double latitude, double longitude, float cx, float cy, float radius, double lift) {
		double la = Math.toRadians(latitude), dl = Math.toRadians(longitude - lon), la0 = Math.toRadians(lat);
		double r = radius * (1 + lift);
		double x = Math.cos(la) * Math.sin(dl);
		double y = Math.cos(la0) * Math.sin(la) - Math.sin(la0) * Math.cos(la) * Math.cos(dl);
		double z = Math.sin(la0) * Math.sin(la) + Math.cos(la0) * Math.cos(la) * Math.cos(dl);
		return new float[]{cx + (float) (x * r), cy - (float) (y * r), (float) z};
	}
}
