package dev.aether.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

/**
 * Drawing helpers on top of GuiGraphics: smooth TTF text, anti-aliased rounded rectangles and icons.
 * {@link #pixelScale} must be set to the number of real pixels per drawing unit before drawing.
 */
public final class Draw {
	public static final Style UI = Style.EMPTY.withFont(new FontDescription.Resource(Identifier.fromNamespaceAndPath("aether", "ui")));
	public static final Style TITLE = Style.EMPTY.withFont(new FontDescription.Resource(Identifier.fromNamespaceAndPath("aether", "ui_title")));
	public static final Style BOLD = Style.EMPTY.withFont(new FontDescription.Resource(Identifier.fromNamespaceAndPath("aether", "ui_bold")));

	/**
	 * Opacity everything drawn through these helpers is multiplied by (1 = as given). Used to fade content in;
	 * set it around a block of drawing and put it back after.
	 */
	public static float fade = 1;

	/** The color with its alpha multiplied by {@link #fade}. */
	public static int fa(int color) {
		if (fade >= 1) return color;
		int a = Math.round((color >>> 24) * Math.max(0, fade));
		return (a << 24) | (color & 0xFFFFFF);
	}

	/** Real screen pixels per GUI unit at the current transform. */
	public static float pixelScale = 2;

	private Draw() {
	}

	public static Font font() {
		return Minecraft.getInstance().font;
	}

	public static Component c(String s) {
		return Component.literal(s).withStyle(UI);
	}

	public static Component b(String s) {
		return Component.literal(s).withStyle(BOLD);
	}

	/** Heavy display face for page and panel titles, drawn scaled. */
	public static void title(GuiGraphics g, String s, float x, float y, float scale, int color) {
		scaled(g, Label.of(s, TITLE, 2, false), x, y, scale, color);
	}

	/**
	 * Sharp display text: rasterized from the font file at the real pixel size instead of scaling the GUI font
	 * up. {@code size} is the em size in GUI units; returns the width drawn, in units.
	 */
	public static float crisp(GuiGraphics g, String s, String fontFile, float x, float y, float size, int color) {
		int pixels = Math.max(6, Math.round(size * pixelScale));
		Tex.Text t = Tex.text(s, fontFile, pixels);
		float w = t.width() / pixelScale, h = t.height() / pixelScale;
		g.pose().pushMatrix();
		g.pose().translate(x, y);
		g.pose().scale(w / t.width(), h / t.height());
		g.blit(RenderPipelines.GUI_TEXTURED, t.id(), 0, 0, 0, 0, t.width(), t.height(), t.width(), t.height(), t.width(), t.height(), fa(color));
		g.pose().popMatrix();
		return w;
	}

	public static float crispWidth(String s, String fontFile, float size) {
		int pixels = Math.max(6, Math.round(size * pixelScale));
		return Tex.text(s, fontFile, pixels).width() / pixelScale;
	}

	public static int width(String s) {
		return plain(s).width;
	}

	/** The width of a text that is drawn with a shadow; the same number, from the line that will be drawn anyway. */
	public static int shadowedWidth(String s) {
		return Label.of(s, UI, 0, true).width;
	}

	public static int boldWidth(String s) {
		return heavy(s).width;
	}

	private static Label plain(String s) {
		return Label.of(s, UI, 0, false);
	}

	private static Label heavy(String s) {
		return Label.of(s, BOLD, 1, false);
	}

	// ------------------------------------------------------------------ shapes

	/** The pieces of the plate being put together; everything drawn until it is finished goes out as one element. */
	private static Quads plate;
	private static int open;

	/**
	 * Shapes, icons and sprites drawn by these helpers until {@link #end} go out together, in their order, as one
	 * element. Text and items are elements of their own and would end up under it, so they come after.
	 */
	public static Quads begin(GuiGraphics g) {
		return begin(g, 8);
	}

	/** The same with room for so many shapes from the start, for things made of hundreds of them. */
	public static Quads begin(GuiGraphics g, int expected) {
		Atlas atlas = Atlas.current();
		if (open++ == 0) plate = new Quads(g, atlas.setup, expected);
		else if (plate.textureSetup() != atlas.setup) {
			// the texture filled up in the middle of a plate: what there is goes out, the rest follows with the new one
			plate.submit(g);
			plate = new Quads(g, atlas.setup, 8);
		}
		return plate;
	}

	public static void end(GuiGraphics g) {
		if (--open > 0) return;
		plate.submit(g);
		plate = null;
	}

	/**
	 * Whether a plate from {@link #begin} can go out again as it is, with {@link Quads#submit}: things that stand still
	 * for many frames don't have to be put together on each. The shared texture may have grown since.
	 */
	public static boolean usable(Quads plate) {
		return plate != null && plate.textureSetup() == Atlas.current().setup;
	}

	/** A plain rectangle as part of a plate. */
	static void solid(GuiGraphics g, float x1, float y1, float x2, float y2, int color) {
		solid(g, x1, y1, x2, y2, color, color, color, color);
	}

	/** The same with a colour in each corner. */
	public static void solid(GuiGraphics g, float x1, float y1, float x2, float y2, int topLeft, int bottomLeft, int bottomRight, int topRight) {
		Atlas.Spot white = Atlas.current().white;
		begin(g).add(x1, y1, x2, y2, white.u1(), white.v1(), white.u2(), white.v2(), topLeft, bottomLeft, bottomRight, topRight);
		end(g);
	}

	/** A picture from the shared texture, or the part of it given in shares of its sides. */
	private static void spot(GuiGraphics g, Atlas.Spot spot, float x1, float y1, float x2, float y2, float fromU, float fromV, float toU, float toV, int color) {
		float du = spot.u2() - spot.u1(), dv = spot.v2() - spot.v1();
		begin(g).add(x1, y1, x2, y2, spot.u1() + du * fromU, spot.v1() + dv * fromV, spot.u1() + du * toU, spot.v1() + dv * toV, color);
		end(g);
	}

	/** A plain rectangle in units; between {@link #begin} and {@link #end} it costs no element of its own. */
	public static void fill(GuiGraphics g, int x1, int y1, int x2, int y2, int color) {
		color = fa(color);
		if (x2 > x1 && y2 > y1 && (color >>> 24) != 0) solid(g, x1, y1, x2, y2, color);
	}

	private static int px(int r) {
		return Math.max(1, Math.round(r * pixelScale));
	}

	public static void round(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int color) {
		roundCorners(g, x1, y1, x2, y2, r, color, true, true, true, true);
	}

	/** Fill in real screen pixels; coordinates in units. Used for 1px hairlines like the design's borders. */
	private static void pxFill(GuiGraphics g, float x1, float y1, float x2, float y2, int color) {
		float s = pixelScale;
		int a = Math.round(x1 * s), b = Math.round(y1 * s), c = Math.round(x2 * s), d = Math.round(y2 * s);
		solid(g, a / s, b / s, Math.max(c, a + 1) / s, Math.max(d, b + 1) / s, color);
	}

	/** A 1px horizontal line from x1 to x2 along the top edge of unit row y. */
	public static void hline(GuiGraphics g, int x1, int y, int x2, int color) {
		pxFill(g, x1, y, x2, y + 1 / pixelScale, fa(color));
	}

	/** A 1px horizontal line with a left-to-right gradient. */
	public static void hlineGradient(GuiGraphics g, int x1, int y, int x2, int left, int right) {
		left = fa(left);
		right = fa(right);
		float s = pixelScale;
		int a = Math.round(x1 * s), b = Math.round(y * s), c = Math.round(x2 * s);
		if (c > a) solid(g, a / s, b / s, c / s, (b + 1) / s, left, left, right, right);
	}

	/** A 1px vertical line from y1 to y2 along the left edge of unit column x. */
	public static void vline(GuiGraphics g, int x, int y1, int y2, int color) {
		pxFill(g, x, y1, x + 1 / pixelScale, y2, fa(color));
	}

	/** One real pixel wide rounded outline that doesn't overlap the inside (safe with translucent fills). */
	public static void outline(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int color) {
		outline(g, x1, y1, x2, y2, r, 1, color);
	}

	private static void outline(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int line, int color) {
		color = fa(color);
		if (x2 - x1 < 2 || y2 - y1 < 2 || (color >>> 24) == 0) return;
		r = Math.min(r, Math.min((x2 - x1) / 2, (y2 - y1) / 2));
		float t = line / pixelScale;
		begin(g);
		if (r > 0) corners(g, Tex.ringSpot(px(r) * 2, line), x1, y1, x2, y2, r, color);
		pxFill(g, x1 + r, y1, x2 - r, y1 + t, color);
		pxFill(g, x1 + r, y2 - t, x2 - r, y2, color);
		pxFill(g, x1, y1 + r, x1 + t, y2 - r, color);
		pxFill(g, x2 - t, y1 + r, x2, y2 - r, color);
		end(g);
	}

	/** A mark on a slot of one of the game's windows: an edge, and a wash of its colour over what is to be taken. */
	public static void slotMark(GuiGraphics g, int x, int y, int color, boolean lit) {
		if (lit) fill(g, x, y, x + 16, y + 16, withAlpha(color, 0x38));
		// two pixels: one is lost among the pale edges of the game's own slots
		outline(g, x - 1, y - 1, x + 17, y + 17, 2, 2, color);
	}

	private static void corners(GuiGraphics g, Atlas.Spot spot, float x1, float y1, float x2, float y2, float r, int color) {
		spot(g, spot, x1, y1, x1 + r, y1 + r, 0, 0, 0.5f, 0.5f, color);
		spot(g, spot, x2 - r, y1, x2, y1 + r, 0.5f, 0, 1, 0.5f, color);
		spot(g, spot, x1, y2 - r, x1 + r, y2, 0, 0.5f, 0.5f, 1, color);
		spot(g, spot, x2 - r, y2 - r, x2, y2, 0.5f, 0.5f, 1, 1, color);
	}

	/** A rounded plate at any place between the units, for one that grows or moves. */
	public static void round(GuiGraphics g, float x1, float y1, float x2, float y2, int r, int color) {
		color = fa(color);
		float corner = Math.min(r, Math.min(x2 - x1, y2 - y1) / 2);
		if (corner <= 0 || (color >>> 24) == 0) return;
		begin(g);
		corners(g, Tex.circleSpot(px(r) * 2), x1, y1, x2, y2, corner, color);
		solid(g, x1 + corner, y1, x2 - corner, y1 + corner, color);
		solid(g, x1, y1 + corner, x2, y2 - corner, color);
		solid(g, x1 + corner, y2 - corner, x2 - corner, y2, color);
		end(g);
	}

	/** Rounded only on the chosen corners; the pieces don't overlap, so translucent colors stay even. */
	public static void roundCorners(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int color, boolean tl, boolean tr, boolean bl, boolean br) {
		color = fa(color);
		if (x2 <= x1 || y2 <= y1 || (color >>> 24) == 0) return;
		r = Math.min(r, Math.min((x2 - x1) / 2, (y2 - y1) / 2));
		if (r <= 0) {
			solid(g, x1, y1, x2, y2, color);
			return;
		}
		begin(g);
		Atlas.Spot circle = Tex.circleSpot(px(r) * 2);
		corner(g, circle, tl, x1, y1, 0, 0, r, color);
		corner(g, circle, tr, x2 - r, y1, 0.5f, 0, r, color);
		corner(g, circle, bl, x1, y2 - r, 0, 0.5f, r, color);
		corner(g, circle, br, x2 - r, y2 - r, 0.5f, 0.5f, r, color);
		if (x2 - r > x1 + r) solid(g, x1 + r, y1, x2 - r, y1 + r, color);
		if (y2 - r > y1 + r) solid(g, x1, y1 + r, x2, y2 - r, color);
		if (x2 - r > x1 + r) solid(g, x1 + r, y2 - r, x2 - r, y2, color);
		end(g);
	}

	/** The part of a rounded plate between two places along it: what is full of a bar. */
	public static void roundPart(GuiGraphics g, int x1, int y1, int x2, int y2, int r, float from, float to, int color) {
		color = fa(color);
		from = Math.max(from, x1);
		to = Math.min(to, x2);
		if (to <= from || (color >>> 24) == 0) return;
		begin(g);
		cap(g, x1, y1, y2, r, 0, from, to, color);
		float a = Math.max(from, x1 + r), b = Math.min(to, x2 - r);
		if (b > a) solid(g, a, y1, b, y2, color);
		cap(g, x2 - r, y1, y2, r, 0.5f, from, to, color);
		end(g);
	}

	/** One rounded end of it, cut where the part begins or ends. */
	private static void cap(GuiGraphics g, int x, int y1, int y2, int r, float u, float from, float to, int color) {
		float a = Math.max(from, x), b = Math.min(to, x + r);
		if (b <= a) return;
		Atlas.Spot circle = Tex.circleSpot(px(r) * 2);
		float u1 = u + (a - x) / r / 2, u2 = u + (b - x) / r / 2;
		spot(g, circle, a, y1, b, y1 + r, u1, 0, u2, 0.5f, color);
		if (y2 - r > y1 + r) solid(g, a, y1 + r, b, y2 - r, color);
		spot(g, circle, a, y2 - r, b, y2, u1, 0.5f, u2, 1, color);
	}

	private static void corner(GuiGraphics g, Atlas.Spot circle, boolean round, int x, int y, float u, float v, int r, int color) {
		if (round) spot(g, circle, x, y, x + r, y + r, u, v, u + 0.5f, v + 0.5f, color);
		else solid(g, x, y, x + r, y + r, color);
	}

	/** Rounded rectangle with a left-to-right gradient. */
	public static void hgradient(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int left, int right) {
		if (x2 <= x1 || y2 <= y1) return;
		left = fa(left);
		right = fa(right);
		r = Math.min(r, Math.min((x2 - x1) / 2, (y2 - y1) / 2));
		begin(g);
		if (r > 0) {
			Atlas.Spot circle = Tex.circleSpot(px(r) * 2);
			corner(g, circle, true, x1, y1, 0, 0, r, left);
			corner(g, circle, true, x1, y2 - r, 0, 0.5f, r, left);
			corner(g, circle, true, x2 - r, y1, 0.5f, 0, r, right);
			corner(g, circle, true, x2 - r, y2 - r, 0.5f, 0.5f, r, right);
			if (y2 - r > y1 + r) {
				solid(g, x1, y1 + r, x1 + r, y2 - r, left);
				solid(g, x2 - r, y1 + r, x2, y2 - r, right);
			}
		}
		hquad(g, x1 + r, y1, x2 - r, y2, left, right);
		end(g);
	}

	/** One quad with a horizontal gradient. */
	private static void hquad(GuiGraphics g, float x1, float y1, float x2, float y2, int left, int right) {
		if (x2 > x1 && y2 > y1) solid(g, x1, y1, x2, y2, left, left, right, right);
	}

	/** One quad with a vertical gradient. */
	static void vquad(GuiGraphics g, float x1, float y1, float x2, float y2, int top, int bottom) {
		if (x2 > x1 && y2 > y1) solid(g, x1, y1, x2, y2, top, bottom, bottom, top);
	}

	/** Top-to-bottom gradient whose chosen top corners are rounded like the panel underneath. */
	public static void vgradient(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int top, int bottom, boolean tl, boolean tr) {
		if (x2 <= x1 || y2 <= y1) return;
		top = fa(top);
		bottom = fa(bottom);
		r = Math.min(r, Math.min((x2 - x1) / 2, y2 - y1));
		if (r <= 0) {
			vquad(g, x1, y1, x2, y2, top, bottom);
			return;
		}
		int atR = mix(top, bottom, r / (float) (y2 - y1));
		begin(g);
		Atlas.Spot circle = Tex.circleSpot(px(r) * 2);
		if (tl) corner(g, circle, true, x1, y1, 0, 0, r, top);
		else vquad(g, x1, y1, x1 + r, y1 + r, top, atR);
		if (tr) corner(g, circle, true, x2 - r, y1, 0.5f, 0, r, top);
		else vquad(g, x2 - r, y1, x2, y1 + r, top, atR);
		vquad(g, x1 + r, y1, x2 - r, y1 + r, top, atR);
		vquad(g, x1, y1 + r, x2, y2, atR, bottom);
		end(g);
	}

	/**
	 * Fine film grain over an area, one texel per real pixel. Dark, wide gradients only have a handful of
	 * 8-bit steps and show as bands; a 0-3 level noise on top dithers those steps away.
	 */
	public static void grain(GuiGraphics g, int x1, int y1, int x2, int y2) {
		float s = pixelScale;
		int a = Math.round(x1 * s), b = Math.round(y1 * s), c = Math.round(x2 * s), d = Math.round(y2 * s);
		int size = Tex.NOISE;
		Quads tiles = new Quads(g, Tex.setup(Tex.noise()), ((c - a) / size + 1) * ((d - b) / size + 1));
		for (int y = b; y < d; y += size) {
			for (int x = a; x < c; x += size) {
				int w = Math.min(size, c - x), h = Math.min(size, d - y);
				tiles.add(x / s, y / s, (x + w) / s, (y + h) / s, 0, 0, w / (float) size, h / (float) size, 0xFFFFFFFF);
			}
		}
		tiles.submit(g);
	}

	/** The highlighted look of selected items and primary buttons: a flat, quiet accent tint. */
	/** The chosen one of several: the selected plate, whatever the old arguments asked for. */
	public static void selection(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int under, float strength) {
		selectedPlate(g, x1, y1, x2, y2, 1);
	}

	/**
	 * Anything that floats over the page (an open list, a menu, a tooltip, a toast): dense enough to read over
	 * anything, with a hairline.
	 */
	public static void menuPanel(GuiGraphics g, int x1, int y1, int x2, int y2) {
		int r = Math.max(2, Math.min(6, (y2 - y1) / 3));
		if (dev.aether.config.ConfigManager.THEME.light()) {
			panel(g, x1, y1, x2, y2, r, 0xF8FFFFFF, 0x1F000000);
			return;
		}
		begin(g);
		round(g, x1, y1, x2, y2, r, 0xF61C1F29);
		outline(g, x1, y1, x2, y2, r, 0x12FFFFFF);
		end(g);
	}

	/** A pale violet beside the accent: knobs, the end of a slider, short notes. */
	public static final int LILAC = 0xFFB9B1DA;
	private static final java.util.Map<Object, Ease> EASED = new java.util.WeakHashMap<>();
	private static final java.util.Map<Object, Ease> EASED_BY_NAME = new java.util.HashMap<>();

	private static final class Ease {
		float value;
		long at;
	}

	/**
	 * A value from 0 to 1 that follows on and off over 200 ms, kept per key: a widget, or the name of a button drawn
	 * by hand. Widgets are held weakly, so screens that come and go leave nothing behind.
	 */
	public static float eased(Object key, boolean on) {
		long now = net.minecraft.util.Util.getMillis();
		Ease ease = (key instanceof String ? EASED_BY_NAME : EASED).computeIfAbsent(key, k -> {
			Ease fresh = new Ease();
			fresh.value = on ? 1 : 0;
			fresh.at = now;
			return fresh;
		});
		float step = Math.min(1, (now - ease.at) / 200f);
		ease.at = now;
		ease.value = on ? Math.min(1, ease.value + step) : Math.max(0, ease.value - step);
		float t = ease.value;
		return 1 - (1 - t) * (1 - t);
	}

	/** The main action of a view: the one plate filled with a colour. Its label is {@link #ON_PRIMARY}. */
	public static void primaryButton(GuiGraphics g, int x1, int y1, int x2, int y2, int r, float hover) {
		round(g, x1, y1, x2, y2, r, dev.aether.config.ConfigManager.THEME.primary(hover));
	}

	/** The label of the main action, in every theme. */
	public static final int ON_PRIMARY = 0xFFF3F1FA;

	/** Something chosen or on (a tab, a filter, a switch): a plate a good deal lighter than the rest, without an edge. */
	public static void selectedPlate(GuiGraphics g, int x1, int y1, int x2, int y2, float shown) {
		if (shown <= 0) return;
		float old = fade;
		fade = old * shown;
		round(g, x1, y1, x2, y2, Math.max(2, Math.min(6, (y2 - y1) / 3)), dev.aether.config.ConfigManager.THEME.selected());
		fade = old;
	}

	/**
	 * Every other action, and fields and switches: a plate slightly lighter than its ground with a hairline. lit (hover,
	 * focus) brightens both.
	 */
	public static void glassPlate(GuiGraphics g, int x1, int y1, int x2, int y2, float lit, int under) {
		int r = Math.max(2, Math.min(6, (y2 - y1) / 3));
		boolean light = dev.aether.config.ConfigManager.THEME.light();
		// one fill: rounded corners are pieced together, and at a fractional scale stacked translucent layers show the seams
		int plate = light ? over(over(under, 0xC8FFFFFF), withAlpha(0x000000, Math.round(0x0C * lit))) : over(under, withAlpha(0xFFFFFF, Math.round(0x09 + 0x0E * lit)));
		begin(g);
		round(g, x1, y1, x2, y2, r, plate);
		outline(g, x1, y1, x2, y2, r, withAlpha(light ? 0x000000 : 0xFFFFFF, Math.round((light ? 0x1C : 0x10) + 0x1A * lit)));
		end(g);
	}

	/** src drawn over dst, both ARGB with straight alpha. */
	public static int over(int dst, int src) {
		float sa = (src >>> 24) / 255f, da = (dst >>> 24) / 255f, a = sa + da * (1 - sa);
		if (a <= 0) return 0;
		int r = Math.round(((src >> 16 & 255) * sa + (dst >> 16 & 255) * da * (1 - sa)) / a);
		int gr = Math.round(((src >> 8 & 255) * sa + (dst >> 8 & 255) * da * (1 - sa)) / a);
		int b = Math.round(((src & 255) * sa + (dst & 255) * da * (1 - sa)) / a);
		return Math.round(a * 255) << 24 | r << 16 | gr << 8 | b;
	}


	public static void panel(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int fill, int border) {
		begin(g);
		round(g, x1, y1, x2, y2, r, fill);
		if ((border >>> 24) != 0) outline(g, x1, y1, x2, y2, r, border);
		end(g);
	}

	public static void circle(GuiGraphics g, int cx, int cy, int radius, int color) {
		round(g, cx - radius, cy - radius, cx + radius, cy + radius, radius, color);
	}

	/** Soft elliptical light centred on cx, cy. */
	public static void glow(GuiGraphics g, int cx, int cy, int rx, int ry, int color) {
		color = fa(color);
		if ((color >>> 24) == 0 || rx <= 0 || ry <= 0) return;
		spot(g, Tex.glowSpot(), cx - rx, cy - ry, cx + rx, cy + ry, 0, 0, 1, 1, color);
	}

	/** A particle shape (see {@code Tex.shapeSpot}) around cx, cy, turned by an angle in radians. */
	public static void sprite(GuiGraphics g, String shape, float cx, float cy, float width, float height, float angle, int color) {
		Atlas.Spot spot = Tex.shapeSpot(shape);
		begin(g).addTurned(cx, cy, width, height, angle, spot.u1(), spot.v1(), spot.u2(), spot.v2(), color);
		end(g);
	}

	/** Card: a flat translucent fill and a hairline border. */
	public static void glass(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int fill, int border) {
		panel(g, x1, y1, x2, y2, r, withAlpha(fill, 0xB8), border);
	}

	/** Icon with a left-to-right color gradient. */
	public static void iconGradient(GuiGraphics g, String name, int x, int y, int size, int left, int right) {
		int real = Math.max(4, Math.round(size * pixelScale));
		spot(g, Tex.iconGradientSpot(name, real, left, right), x, y, x + size, y + size, 0, 0, 1, 1, fa(0xFFFFFFFF));
	}

	/** Lucide icon, size x size units, tinted. */
	public static void icon(GuiGraphics g, String name, int x, int y, int size, int color) {
		int real = Math.max(4, Math.round(size * pixelScale));
		spot(g, Tex.iconSpot(name, real), x, y, x + size, y + size, 0, 0, 1, 1, fa(color));
	}

	/** The part of an icon between shares of its sides: how far something has come, over the whole of it drawn fainter. */
	public static void iconPart(GuiGraphics g, String name, int x, int y, int size, float u1, float v1, float u2, float v2, int color) {
		if (u2 <= u1 || v2 <= v1) return;
		int real = Math.max(4, Math.round(size * pixelScale));
		spot(g, Tex.iconSpot(name, real), x + size * u1, y + size * v1, x + size * u2, y + size * v2, u1, v1, u2, v2, fa(color));
	}

	/** The shape of one of the game's sprites in a colour of one's own, its pixels as large as given. */
	public static void mask(GuiGraphics g, Identifier sprite, int x, int y, int size, int pixel, int color) {
		Atlas.Spot spot = Tex.maskSpot(sprite, pixel);
		if (spot != null) spot(g, spot, x, y, x + size, y + size, 0, 0, 1, 1, fa(color));
	}

	// ------------------------------------------------------------------ text

	public static void text(GuiGraphics g, String s, int x, int y, int color) {
		plain(s).draw(g, x, y, fa(color));
	}

	public static void bold(GuiGraphics g, String s, int x, int y, int color) {
		heavy(s).draw(g, x, y, fa(color));
	}

	public static void textShadow(GuiGraphics g, String s, int x, int y, int color) {
		Label.of(s, UI, 0, true).draw(g, x, y, fa(color));
	}

	public static void textRight(GuiGraphics g, String s, int right, int y, int color) {
		Label label = plain(s);
		label.draw(g, right - label.width, y, fa(color));
	}

	public static void boldRight(GuiGraphics g, String s, int right, int y, int color) {
		Label label = heavy(s);
		label.draw(g, right - label.width, y, fa(color));
	}

	public static void textCenter(GuiGraphics g, String s, int cx, int y, int color) {
		Label label = plain(s);
		label.draw(g, cx - label.width / 2, y, fa(color));
	}

	public static void scaled(GuiGraphics g, String s, float x, float y, float scale, int color, boolean shadow) {
		scaled(g, Label.of(s, UI, 0, shadow), x, y, scale, color);
	}

	public static void scaledBold(GuiGraphics g, String s, float x, float y, float scale, int color) {
		scaled(g, heavy(s), x, y, scale, color);
	}

	private static void scaled(GuiGraphics g, Label text, float x, float y, float scale, int color) {
		g.pose().pushMatrix();
		g.pose().translate(x, y);
		g.pose().scale(scale, scale);
		text.draw(g, 0, 0, fa(color));
		g.pose().popMatrix();
	}

	/** Small uppercase caption text. */
	public static void label(GuiGraphics g, String s, int x, int y, int color) {
		scaled(g, heavy(s.toUpperCase()), x, y, 0.78f, color);
	}

	public static int labelWidth(String s) {
		return (int) Math.ceil(boldWidth(s.toUpperCase()) * 0.78f);
	}

	/** A text fitted into a width: finding the breaks measures it a dozen times over, so each fit is worked out once. */
	private record Fit(String text, int width, int lines) {
	}

	private static final java.util.Map<Fit, java.util.List<String>> FITS = new java.util.HashMap<>();

	static void forgetWraps() {
		FITS.clear();
	}

	/** Measures a piece of text that isn't going to be drawn. */
	private static int measure(String s) {
		return font().width(c(s));
	}

	public static String ellipsize(String s, int maxWidth) {
		if (width(s) <= maxWidth) return s;
		if (FITS.size() > 2000) FITS.clear();
		return FITS.computeIfAbsent(new Fit(s, maxWidth, 0), fit -> java.util.List.of(shorten(s, maxWidth))).getFirst();
	}

	private static String shorten(String s, int maxWidth) {
		String dots = "...";
		int target = Math.max(0, maxWidth - measure(dots));
		int lo = 0, hi = s.length();
		while (lo < hi) {
			int mid = (lo + hi + 1) / 2;
			if (measure(s.substring(0, mid)) <= target) lo = mid;
			else hi = mid - 1;
		}
		return s.substring(0, lo).stripTrailing() + dots;
	}

	/** Word-wraps to at most maxLines lines; the last one is ellipsized if text is still left over. */
	public static java.util.List<String> wrap(String s, int maxWidth, int maxLines) {
		if (FITS.size() > 2000) FITS.clear();
		Fit fit = new Fit(s, maxWidth, maxLines);
		java.util.List<String> known = FITS.get(fit);
		if (known != null) return known;
		java.util.List<String> lines = breakLines(s, maxWidth, maxLines);
		FITS.put(fit, lines);
		return lines;
	}

	private static java.util.List<String> breakLines(String s, int maxWidth, int maxLines) {
		java.util.List<String> lines = new java.util.ArrayList<>();
		String rest = s.strip();
		while (!rest.isEmpty()) {
			if (lines.size() == maxLines - 1 || measure(rest) <= maxWidth) {
				lines.add(measure(rest) <= maxWidth ? rest : shorten(rest, maxWidth));
				break;
			}
			int cut = -1;
			for (int i = rest.indexOf(' '); i > 0; i = rest.indexOf(' ', i + 1)) {
				if (measure(rest.substring(0, i)) > maxWidth) break;
				cut = i;
			}
			if (cut < 0) cut = Math.max(1, shorten(rest, maxWidth).length() - 3);
			lines.add(rest.substring(0, cut).stripTrailing());
			rest = rest.substring(cut).strip();
		}
		if (lines.isEmpty()) lines.add("");
		return lines;
	}

	/** Draws wrapped text (10px per line) and returns the number of lines used. */
	public static int wrapped(GuiGraphics g, String s, int x, int y, int maxWidth, int color) {
		java.util.List<String> lines = wrap(s, maxWidth, 3);
		for (int i = 0; i < lines.size(); i++) text(g, lines.get(i), x, y + i * 10, color);
		return lines.size();
	}

	/** Wrapped text at a scale; lines are 10 * scale apart. */
	public static int wrapped(GuiGraphics g, String s, int x, int y, int maxWidth, float scale, int color) {
		java.util.List<String> lines = wrap(s, (int) (maxWidth / scale), 3);
		for (int i = 0; i < lines.size(); i++) scaled(g, lines.get(i), x, y + i * 10 * scale, scale, color, false);
		return lines.size();
	}

	public static void textCenterScaled(GuiGraphics g, String s, float cx, float y, float scale, int color) {
		scaled(g, s, cx - width(s) * scale / 2, y, scale, color, false);
	}

	public static void textRightScaled(GuiGraphics g, String s, float right, float y, float scale, int color) {
		scaled(g, s, right - width(s) * scale, y, scale, color, false);
	}

	public static void boldRightScaled(GuiGraphics g, String s, float right, float y, float scale, int color) {
		scaledBold(g, s, right - boldWidth(s) * scale, y, scale, color);
	}

	/** Like ellipsize, for text drawn at a scale. */
	public static String ellipsize(String s, int maxWidth, float scale) {
		return ellipsize(s, (int) (maxWidth / scale));
	}

	// ------------------------------------------------------------------ colors

	public static int alpha(int color, float alpha) {
		int a = Mth.clamp((int) ((color >>> 24) * alpha), 0, 255);
		return (a << 24) | (color & 0xFFFFFF);
	}

	public static int withAlpha(int color, int alpha) {
		return (alpha << 24) | (color & 0xFFFFFF);
	}

	public static int mix(int a, int b, float t) {
		t = Mth.clamp(t, 0, 1);
		int aa = a >>> 24, ar = a >> 16 & 255, ag = a >> 8 & 255, ab = a & 255;
		int ba = b >>> 24, br = b >> 16 & 255, bg = b >> 8 & 255, bb = b & 255;
		return (int) (aa + (ba - aa) * t) << 24 | (int) (ar + (br - ar) * t) << 16 | (int) (ag + (bg - ag) * t) << 8 | (int) (ab + (bb - ab) * t);
	}

	public static boolean inside(double mx, double my, int x1, int y1, int x2, int y2) {
		return mx >= x1 && mx < x2 && my >= y1 && my < y2;
	}

	public static int hsv(float h, float s, float v) {
		return 0xFF000000 | Mth.hsvToRgb(h, s, v);
	}
}
