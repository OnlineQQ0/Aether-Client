package dev.aether.launcher;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Pictures from the web (icons, screenshots): loaded in the background, scaled once, kept in memory. */
public final class Images {
	/** image is null when the picture couldn't be loaded; width/height are the original's. */
	public record Entry(BufferedImage image, int width, int height) {
	}

	/** Least recently used first. Screenshots are megabytes each, so the cache is kept under a budget. */
	private static final Map<String, Entry> CACHE = java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<>(64, 0.75f, true));
	private static final long BUDGET = 160L << 20;
	private static long used;

	private static long bytes(Entry e) {
		return e.image() == null ? 0 : 4L * e.image().getWidth() * e.image().getHeight();
	}

	private static void remember(String key, Entry e) {
		synchronized (CACHE) {
			Entry old = CACHE.put(key, e);
			used += bytes(e) - (old == null ? 0 : bytes(old));
			var it = CACHE.entrySet().iterator();
			while (used > BUDGET && it.hasNext()) {
				var eldest = it.next();
				if (eldest.getKey().equals(key)) continue;
				used -= bytes(eldest.getValue());
				it.remove();
			}
		}
	}
	private static final Set<String> LOADING = ConcurrentHashMap.newKeySet();
	private static final ExecutorService POOL = Executors.newFixedThreadPool(4, r -> {
		Thread t = new Thread(r, "aether-images");
		t.setDaemon(true);
		return t;
	});

	private Images() {
	}

	/** The picture scaled to cover a w x h box, or null while it is still loading (ready runs when it arrives). */
	static Entry get(String url, int w, int h, Runnable ready) {
		if (url == null || url.isEmpty()) return null;
		String key = url + "@" + w + "x" + h;
		Entry e = CACHE.get(key);
		if (e != null) return e;
		if (LOADING.add(key)) {
			POOL.submit(() -> {
				Entry result = new Entry(null, 0, 0);
				try {
					BufferedImage img = ImageIO.read(new ByteArrayInputStream(Modrinth.bytes(url)));
					if (img != null) {
						// twice the box, so it stays sharp on scaled displays
						double s = Math.min(1, Math.max(w * 2.0 / img.getWidth(), h * 2.0 / img.getHeight()));
						int sw = Math.max(1, (int) Math.round(img.getWidth() * s)), sh = Math.max(1, (int) Math.round(img.getHeight() * s));
						BufferedImage out = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_ARGB);
						Graphics2D g = out.createGraphics();
						g.drawImage(img.getScaledInstance(sw, sh, java.awt.Image.SCALE_SMOOTH), 0, 0, null);
						g.dispose();
						result = new Entry(out, img.getWidth(), img.getHeight());
					}
				} catch (Exception | OutOfMemoryError ignored) {
				}
				remember(key, result);
				LOADING.remove(key);
				SwingUtilities.invokeLater(ready);
			});
		}
		return null;
	}

	/** Draws the picture centred and cropped into a rounded box. */
	static void cover(Graphics2D g, BufferedImage img, int x, int y, int w, int h, int radius) {
		java.awt.Shape old = g.getClip();
		g.clip(new RoundRectangle2D.Float(x, y, w, h, radius, radius));
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		double s = Math.max((double) w / img.getWidth(), (double) h / img.getHeight());
		int dw = (int) Math.ceil(img.getWidth() * s), dh = (int) Math.ceil(img.getHeight() * s);
		g.drawImage(img, x + (w - dw) / 2, y + (h - dh) / 2, dw, dh, null);
		g.setClip(old);
	}
}
