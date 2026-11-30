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
		scaled(g, Component.literal(s).withStyle(TITLE), x, y, scale, color, false);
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
		return font().width(c(s));
	}

	public static int boldWidth(String s) {
		return font().width(b(s));
	}

	// ------------------------------------------------------------------ shapes

	private static int px(int r) {
		return Math.max(1, Math.round(r * pixelScale));
	}

	public static void round(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int color) {
		color = fa(color);
		if (x2 <= x1 || y2 <= y1 || (color >>> 24) == 0) return;
		r = Math.min(r, Math.min((x2 - x1) / 2, (y2 - y1) / 2));
		if (r <= 0) {
			g.fill(x1, y1, x2, y2, color);
			return;
		}
		int half = px(r);
		Identifier tex = Tex.circle(half * 2);
		corners(g, tex, x1, y1, x2, y2, r, half, color);
		g.fill(x1 + r, y1, x2 - r, y1 + r, color);
		g.fill(x1, y1 + r, x2, y2 - r, color);
		g.fill(x1 + r, y2 - r, x2 - r, y2, color);
	}

	/** Fill in real screen pixels; coordinates in units. Used for 1px hairlines like the design's borders. */
	private static void pxFill(GuiGraphics g, float x1, float y1, float x2, float y2, int color) {
		float s = pixelScale;
		// The GUI puts an element in the layer above whatever its bounds overlap, but bounds are rounded down to
		// whole GUI units, so at fractional scales a hairline can "miss" the fill under it and get drawn below it.
		// An invisible rect a unit larger than the line comes first and lifts the line above that fill.
		g.fill((int) Math.floor(x1) - 1, (int) Math.floor(y1) - 1, (int) Math.ceil(x2) + 1, (int) Math.ceil(y2) + 1, 0);
		g.pose().pushMatrix();
		g.pose().scale(1 / s, 1 / s);
		int a = Math.round(x1 * s), b = Math.round(y1 * s), c = Math.round(x2 * s), d = Math.round(y2 * s);
		g.fill(a, b, Math.max(c, a + 1), Math.max(d, b + 1), color);
		g.pose().popMatrix();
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
		g.fill(x1 - 1, y - 1, x2 + 1, y + 1, 0);
		g.pose().pushMatrix();
		g.pose().scale(1 / s, 1 / s);
		int a = Math.round(x1 * s), b = Math.round(y * s), c = Math.round(x2 * s);
		hquad(g, a, b, c, b + 1, left, right);
		g.pose().popMatrix();
	}

	/** A 1px vertical line from y1 to y2 along the left edge of unit column x. */
	public static void vline(GuiGraphics g, int x, int y1, int y2, int color) {
		pxFill(g, x, y1, x + 1 / pixelScale, y2, fa(color));
	}

	/** One real pixel wide rounded outline that doesn't overlap the inside (safe with translucent fills). */
	public static void outline(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int color) {
		color = fa(color);
		if (x2 - x1 < 2 || y2 - y1 < 2 || (color >>> 24) == 0) return;
		r = Math.min(r, Math.min((x2 - x1) / 2, (y2 - y1) / 2));
		float t = 1 / pixelScale;
		if (r > 0) {
			int half = px(r);
			Identifier tex = Tex.ring(half * 2, 1f);
			corners(g, tex, x1, y1, x2, y2, r, half, color);
		}
		pxFill(g, x1 + r, y1, x2 - r, y1 + t, color);
		pxFill(g, x1 + r, y2 - t, x2 - r, y2, color);
		pxFill(g, x1, y1 + r, x1 + t, y2 - r, color);
		pxFill(g, x2 - t, y1 + r, x2, y2 - r, color);
	}

	private static void corners(GuiGraphics g, Identifier tex, int x1, int y1, int x2, int y2, int r, int half, int color) {
		int d = half * 2;
		g.blit(RenderPipelines.GUI_TEXTURED, tex, x1, y1, 0, 0, r, r, half, half, d, d, color);
		g.blit(RenderPipelines.GUI_TEXTURED, tex, x2 - r, y1, half, 0, r, r, half, half, d, d, color);
		g.blit(RenderPipelines.GUI_TEXTURED, tex, x1, y2 - r, 0, half, r, r, half, half, d, d, color);
		g.blit(RenderPipelines.GUI_TEXTURED, tex, x2 - r, y2 - r, half, half, r, r, half, half, d, d, color);
	}

	/** Rounded only on the chosen corners; the pieces don't overlap, so translucent colors stay even. */
	public static void roundCorners(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int color, boolean tl, boolean tr, boolean bl, boolean br) {
		color = fa(color);
		if (x2 <= x1 || y2 <= y1 || (color >>> 24) == 0) return;
		r = Math.min(r, Math.min((x2 - x1) / 2, (y2 - y1) / 2));
		if (r <= 0) {
			g.fill(x1, y1, x2, y2, color);
			return;
		}
		int half = px(r), d = half * 2;
		Identifier tex = Tex.circle(d);
		corner(g, tex, tl, x1, y1, 0, 0, r, half, d, color);
		corner(g, tex, tr, x2 - r, y1, half, 0, r, half, d, color);
		corner(g, tex, bl, x1, y2 - r, 0, half, r, half, d, color);
		corner(g, tex, br, x2 - r, y2 - r, half, half, r, half, d, color);
		g.fill(x1 + r, y1, x2 - r, y1 + r, color);
		g.fill(x1, y1 + r, x2, y2 - r, color);
		g.fill(x1 + r, y2 - r, x2 - r, y2, color);
	}

	private static void corner(GuiGraphics g, Identifier tex, boolean round, int x, int y, int u, int v, int r, int half, int d, int color) {
		if (round) g.blit(RenderPipelines.GUI_TEXTURED, tex, x, y, u, v, r, r, half, half, d, d, color);
		else g.fill(x, y, x + r, y + r, color);
	}

	/** Rounded rectangle with a left-to-right gradient. */
	public static void hgradient(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int left, int right) {
		if (x2 <= x1 || y2 <= y1) return;
		left = fa(left);
		right = fa(right);
		r = Math.min(r, Math.min((x2 - x1) / 2, (y2 - y1) / 2));
		if (r > 0) {
			int half = px(r), d = half * 2;
			Identifier tex = Tex.circle(d);
			corner(g, tex, true, x1, y1, 0, 0, r, half, d, left);
			corner(g, tex, true, x1, y2 - r, 0, half, r, half, d, left);
			corner(g, tex, true, x2 - r, y1, half, 0, r, half, d, right);
			corner(g, tex, true, x2 - r, y2 - r, half, half, r, half, d, right);
			g.fill(x1, y1 + r, x1 + r, y2 - r, left);
			g.fill(x2 - r, y1 + r, x2, y2 - r, right);
		}
		hquad(g, x1 + r, y1, x2 - r, y2, left, right);
	}

	/**
	 * One quad with a horizontal gradient: a vertical fillGradient turned on its side. Drawing the gradient as
	 * one quad (not one strip per column) keeps the GUI's layer sorting from slipping strips over borders.
	 */
	private static void hquad(GuiGraphics g, int x1, int y1, int x2, int y2, int left, int right) {
		if (x2 <= x1 || y2 <= y1) return;
		g.pose().pushMatrix();
		g.pose().translate(x1, y2);
		g.pose().rotate((float) (-Math.PI / 2));
		g.fillGradient(0, 0, y2 - y1, x2 - x1, left, right);
		g.pose().popMatrix();
	}

	/** Top-to-bottom gradient whose chosen top corners are rounded like the panel underneath. */
	public static void vgradient(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int top, int bottom, boolean tl, boolean tr) {
		if (x2 <= x1 || y2 <= y1) return;
		top = fa(top);
		bottom = fa(bottom);
		r = Math.min(r, Math.min((x2 - x1) / 2, y2 - y1));
		if (r <= 0) {
			g.fillGradient(x1, y1, x2, y2, top, bottom);
			return;
		}
		int atR = mix(top, bottom, r / (float) (y2 - y1));
		int half = px(r), d = half * 2;
		Identifier tex = Tex.circle(d);
		if (tl) g.blit(RenderPipelines.GUI_TEXTURED, tex, x1, y1, 0, 0, r, r, half, half, d, d, top);
		else g.fillGradient(x1, y1, x1 + r, y1 + r, top, atR);
		if (tr) g.blit(RenderPipelines.GUI_TEXTURED, tex, x2 - r, y1, half, 0, r, r, half, half, d, d, top);
		else g.fillGradient(x2 - r, y1, x2, y1 + r, top, atR);
		g.fillGradient(x1 + r, y1, x2 - r, y1 + r, top, atR);
		g.fillGradient(x1, y1 + r, x2, y2, atR, bottom);
	}

	/**
	 * Fine film grain over an area, one texel per real pixel. Dark, wide gradients only have a handful of
	 * 8-bit steps and show as bands; a 0-3 level noise on top dithers those steps away.
	 */
	public static void grain(GuiGraphics g, int x1, int y1, int x2, int y2) {
		float s = pixelScale;
		int a = Math.round(x1 * s), b = Math.round(y1 * s), c = Math.round(x2 * s), d = Math.round(y2 * s);
		int size = Tex.NOISE;
		Identifier tex = Tex.noise();
		g.pose().pushMatrix();
		g.pose().scale(1 / s, 1 / s);
		for (int y = b; y < d; y += size) {
			for (int x = a; x < c; x += size) {
				int w = Math.min(size, c - x), h = Math.min(size, d - y);
				g.blit(RenderPipelines.GUI_TEXTURED, tex, x, y, 0, 0, w, h, w, h, size, size, 0xFFFFFFFF);
			}
		}
		g.pose().popMatrix();
	}

	/** The highlighted look of selected items and primary buttons: a flat, quiet accent tint. */
	/** The chosen one of several: the selected plate, whatever the old arguments asked for. */
	public static void selection(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int under, float strength) {
		selectedPlate(g, x1, y1, x2, y2, 1);
	}

	/**
	 * Anything that floats over the page (an open list, a menu, a tooltip, a toast): dark glass dense enough to read
	 * over anything, a sheen across the top and a hairline.
	 */
	public static void menuPanel(GuiGraphics g, int x1, int y1, int x2, int y2) {
		int r = Math.max(2, Math.min(6, (y2 - y1) / 3));
		if (dev.aether.config.ConfigManager.THEME.light()) {
			round(g, x1, y1, x2, y2, r, 0xF8FFFFFF);
			outline(g, x1, y1, x2, y2, r, 0x1F000000);
			return;
		}
		round(g, x1, y1, x2, y2, r, 0xF20A0A12);
		sheen(g, x1, y1, x2, y2, r, 0x0D);
		outline(g, x1, y1, x2, y2, r, 0x16FFFFFF);
	}

	/** The violets beside the accent in edges and knobs: a light lilac and a deep violet, so nothing turns blue. */
	public static final int LILAC = 0xFFB79BFF, DEEP_VIOLET = 0xFF5B34C9;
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

	private static int auroraAt(double turn) {
		dev.aether.config.Theme t = dev.aether.config.ConfigManager.THEME;
		int[] colors = {t.accent(), LILAC, DEEP_VIOLET};
		double k = (turn - Math.floor(turn)) * 3;
		int i = Math.min(2, (int) k);
		return mix(colors[i], colors[(i + 1) % 3], (float) (k - i));
	}

	/**
	 * The main action: a dark button with the aurora's colours flowing around its edge, once in six seconds; the colour
	 * of a point is its angle from the middle. The edge is drawn in real pixels as short gradient pieces, and each
	 * corner takes the colour of its middle.
	 */
	public static void auroraButton(GuiGraphics g, int x1, int y1, int x2, int y2, int r, float hover) {
		dev.aether.config.Theme theme = dev.aether.config.ConfigManager.THEME;
		if (hover > 0) glow(g, (x1 + x2) / 2, (y1 + y2) / 2, (x2 - x1) / 2 + 12, (y2 - y1) / 2 + 12, withAlpha(theme.accent(), Math.round(0x48 * hover)));
		// on a light theme the ground is white and the flowing edge alone marks the main action, so the label stays dark
		if (theme.light()) round(g, x1, y1, x2, y2, r, over(0xFFFFFFFF, withAlpha(theme.accent(), Math.round(0x0A + 0x12 * hover))));
		else round(g, x1, y1, x2, y2, r, mix(0xFF0F111B, 0xFF1A1433, hover));
		sheen(g, x1, y1, x2, y2, r, 0x0A);
		float s = pixelScale;
		double cx = (x1 + x2) * s / 2.0, cy = (y1 + y2) * s / 2.0;
		double turn = net.minecraft.util.Util.getMillis() / 6000.0;
		gradientEdge(g, x1, y1, x2, y2, r, (x, y) -> auroraAt(Math.atan2(y - cy, x - cx) / (2 * Math.PI) - turn));
	}

	/** The colour of an edge at a point, in real screen pixels. */
	private interface EdgeColor {
		int at(double x, double y);
	}

	/**
	 * A 1 to 2 real pixel edge whose colour changes along it: short straight pieces with a gradient each, and each
	 * corner in the colour of its middle.
	 */
	private static void gradientEdge(GuiGraphics g, int x1, int y1, int x2, int y2, int r, EdgeColor edge) {
		float s = pixelScale;
		int left = Math.round(x1 * s), top = Math.round(y1 * s), right = Math.round(x2 * s), bottom = Math.round(y2 * s);
		int radius = Math.min(Math.round(r * s), Math.min((right - left) / 2, (bottom - top) / 2));
		int line = Math.max(1, Math.round(s * 0.75f));
		// the game sorts a layer's pieces by how they're drawn, so a hairline in the same layer as the button's ground
		// could end up under it (at some menu scales the bottom edge vanished); its own layer keeps it on top
		g.nextStratum();
		g.pose().pushMatrix();
		g.pose().scale(1 / s, 1 / s);
		int pieces = Math.max(2, (right - left - 2 * radius) / Math.max(1, Math.round(8 * s)));
		for (int i = 0; i < pieces; i++) {
			int a = left + radius + (right - left - 2 * radius) * i / pieces, b = left + radius + (right - left - 2 * radius) * (i + 1) / pieces;
			hquad(g, a, top, b, top + line, fa(edge.at(a, top)), fa(edge.at(b, top)));
			hquad(g, a, bottom - line, b, bottom, fa(edge.at(a, bottom)), fa(edge.at(b, bottom)));
		}
		int rows = Math.max(1, (bottom - top - 2 * radius) / Math.max(1, Math.round(8 * s)));
		for (int i = 0; i < rows; i++) {
			int a = top + radius + (bottom - top - 2 * radius) * i / rows, b = top + radius + (bottom - top - 2 * radius) * (i + 1) / rows;
			g.fillGradient(left, a, left + line, b, fa(edge.at(left, a)), fa(edge.at(left, b)));
			g.fillGradient(right - line, a, right, b, fa(edge.at(right, a)), fa(edge.at(right, b)));
		}
		if (radius > 0) {
			Identifier ring = Tex.ring(radius * 2, line);
			int d = radius * 2;
			g.blit(RenderPipelines.GUI_TEXTURED, ring, left, top, 0, 0, radius, radius, radius, radius, d, d, fa(edge.at(left, top)));
			g.blit(RenderPipelines.GUI_TEXTURED, ring, right - radius, top, radius, 0, radius, radius, radius, radius, d, d, fa(edge.at(right, top)));
			g.blit(RenderPipelines.GUI_TEXTURED, ring, left, bottom - radius, 0, radius, radius, radius, radius, radius, d, d, fa(edge.at(left, bottom)));
			g.blit(RenderPipelines.GUI_TEXTURED, ring, right - radius, bottom - radius, radius, radius, radius, radius, radius, radius, d, d, fa(edge.at(right, bottom)));
		}
		g.pose().popMatrix();
	}

	/**
	 * Something chosen or on (a tab, a filter, a switch): a deep violet plate whose thin edge is violet at the top left
	 * and fades out toward the bottom right, with a soft violet glow around it. Quieter than a frame, so a row of them
	 * stays calm.
	 */
	public static void selectedPlate(GuiGraphics g, int x1, int y1, int x2, int y2, float shown) {
		if (shown <= 0) return;
		dev.aether.config.Theme theme = dev.aether.config.ConfigManager.THEME;
		float old = fade;
		fade = old * shown;
		int r = Math.max(2, Math.min(6, (y2 - y1) / 3));
		glow(g, (x1 + x2) / 2, (y1 + y2) / 2, (x2 - x1) / 2 + 8, (y2 - y1) / 2 + 8, withAlpha(theme.accent(), theme.light() ? 0x12 : 0x1A));
		round(g, x1, y1, x2, y2, r, theme.light() ? over(0xFFFFFFFF, withAlpha(theme.accent(), 0x24)) : 0xFF110F1F);
		sheen(g, x1, y1, x2, y2, r, 0x09);
		fadingEdge(g, x1, y1, x2, y2, r, 1);
		fade = old;
	}

	/**
	 * A thin edge, violet at the top left, fading out toward the bottom right and coming back faintly at the bottom
	 * right corner: how plates show that something is chosen, on, under the pointer or being typed into.
	 */
	private static void fadingEdge(GuiGraphics g, int x1, int y1, int x2, int y2, int r, float strength) {
		if (strength <= 0) return;
		int accent = dev.aether.config.ConfigManager.THEME.accent();
		int strong = withAlpha(accent, Math.round(0x99 * strength)), faint = withAlpha(LILAC, Math.round(0x24 * strength)),
				none = withAlpha(LILAC, 0), back = withAlpha(accent, Math.round(0x40 * strength));
		float s = pixelScale;
		double ox = x1 * s, oy = y1 * s, span = (x2 - x1) * s + (y2 - y1) * s;
		gradientEdge(g, x1, y1, x2, y2, r, (x, y) -> {
			double t = ((x - ox) + (y - oy)) / span;
			if (t < 0.45) return mix(strong, faint, (float) (t / 0.45));
			if (t < 0.7) return mix(faint, none, (float) ((t - 0.45) / 0.25));
			return mix(none, back, (float) ((t - 0.7) / 0.3));
		});
	}

	/**
	 * Every other action, and fields and switches: dark glass (a dense dark underlay, a faint light wash, a sheen across
	 * the top half and a hairline), rounded. lit (hover, focus) brightens the wash, tints it violet and brings in the
	 * fading edge of the selected plate.
	 */
	public static void glassPlate(GuiGraphics g, int x1, int y1, int x2, int y2, float lit, int under) {
		dev.aether.config.Theme theme = dev.aether.config.ConfigManager.THEME;
		int r = Math.max(2, Math.min(6, (y2 - y1) / 3));
		// one fill: rounded corners are pieced together, and at a fractional scale stacked translucent layers show the seams
		if (theme.light()) {
			// white glass over the pale panel, held apart from it by a dark hairline instead of a light one
			int plate = over(over(under, 0xC8FFFFFF), withAlpha(theme.accent(), Math.round(0x10 * lit)));
			round(g, x1, y1, x2, y2, r, plate);
			outline(g, x1, y1, x2, y2, r, withAlpha(0x000000, Math.round(0x1C * (1 - lit))));
			fadingEdge(g, x1, y1, x2, y2, r, lit * 0.85f);
			return;
		}
		int wash = over(over(under, 0x66050509), withAlpha(0xFFFFFF, Math.round(0x06 + 0x09 * lit)));
		round(g, x1, y1, x2, y2, r, over(wash, withAlpha(theme.accent(), Math.round(0x12 * lit))));
		sheen(g, x1, y1, x2, y2, r, 0x0D);
		outline(g, x1, y1, x2, y2, r, withAlpha(0xFFFFFF, Math.round(0x12 * (1 - lit))));
		fadingEdge(g, x1, y1, x2, y2, r, lit * 0.85f);
	}

	/**
	 * Light across the top half, fading out, one row of real pixels at a time: each row is inset to follow the rounded
	 * corners, so the sheen fits the shape with no corner pieces to overlap.
	 */
	private static void sheen(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int alpha) {
		float s = pixelScale;
		int left = Math.round(x1 * s), right = Math.round(x2 * s), top = Math.round(y1 * s) + 1, rows = Math.round((y2 - y1) * s / 2);
		float radius = r * s;
		g.fill(x1 - 1, y1 - 1, x2 + 1, y1 + (y2 - y1) / 2 + 1, 0);
		g.pose().pushMatrix();
		g.pose().scale(1 / s, 1 / s);
		for (int row = 0; row < rows; row++) {
			float fromCorner = radius - (row + 1.5f);
			int inset = fromCorner > 0 ? Math.round(radius - (float) Math.sqrt(radius * radius - fromCorner * fromCorner)) : 0;
			int a = Math.round(alpha * (1 - row / (float) rows));
			if (a > 0) g.fill(left + inset, top + row, right - inset, top + row + 1, fa(a << 24 | 0xFFFFFF));
		}
		g.pose().popMatrix();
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
		round(g, x1, y1, x2, y2, r, fill);
		if ((border >>> 24) != 0) outline(g, x1, y1, x2, y2, r, border);
	}

	public static void circle(GuiGraphics g, int cx, int cy, int radius, int color) {
		round(g, cx - radius, cy - radius, cx + radius, cy + radius, radius, color);
	}

	/** Soft elliptical light centred on cx, cy. */
	public static void glow(GuiGraphics g, int cx, int cy, int rx, int ry, int color) {
		color = fa(color);
		if ((color >>> 24) == 0 || rx <= 0 || ry <= 0) return;
		g.blit(RenderPipelines.GUI_TEXTURED, Tex.glow(), cx - rx, cy - ry, 0, 0, rx * 2, ry * 2, 128, 128, 128, 128, color);
	}

	/** Card: a flat translucent fill and a hairline border. */
	public static void glass(GuiGraphics g, int x1, int y1, int x2, int y2, int r, int fill, int border) {
		round(g, x1, y1, x2, y2, r, withAlpha(fill, 0xB8));
		if ((border >>> 24) != 0) outline(g, x1, y1, x2, y2, r, border);
	}

	/** Icon with a left-to-right color gradient. */
	public static void iconGradient(GuiGraphics g, String name, int x, int y, int size, int left, int right) {
		int real = Math.max(4, Math.round(size * pixelScale));
		Identifier tex = Tex.iconGradient(name, real, left, right);
		g.blit(RenderPipelines.GUI_TEXTURED, tex, x, y, 0, 0, size, size, real, real, real, real, fa(0xFFFFFFFF));
	}

	/** Lucide icon, size x size units, tinted. */
	public static void icon(GuiGraphics g, String name, int x, int y, int size, int color) {
		int real = Math.max(4, Math.round(size * pixelScale));
		Identifier tex = Tex.icon(name, real);
		g.blit(RenderPipelines.GUI_TEXTURED, tex, x, y, 0, 0, size, size, real, real, real, real, fa(color));
	}

	// ------------------------------------------------------------------ text

	public static void text(GuiGraphics g, String s, int x, int y, int color) {
		g.drawString(font(), c(s), x, y, fa(color), false);
	}

	public static void bold(GuiGraphics g, String s, int x, int y, int color) {
		g.drawString(font(), b(s), x, y, fa(color), false);
	}

	public static void textShadow(GuiGraphics g, String s, int x, int y, int color) {
		g.drawString(font(), c(s), x, y, fa(color), true);
	}

	public static void textRight(GuiGraphics g, String s, int right, int y, int color) {
		g.drawString(font(), c(s), right - width(s), y, fa(color), false);
	}

	public static void boldRight(GuiGraphics g, String s, int right, int y, int color) {
		g.drawString(font(), b(s), right - boldWidth(s), y, fa(color), false);
	}

	public static void textCenter(GuiGraphics g, String s, int cx, int y, int color) {
		g.drawString(font(), c(s), cx - width(s) / 2, y, fa(color), false);
	}

	public static void scaled(GuiGraphics g, String s, float x, float y, float scale, int color, boolean shadow) {
		scaled(g, c(s), x, y, scale, color, shadow);
	}

	public static void scaledBold(GuiGraphics g, String s, float x, float y, float scale, int color) {
		scaled(g, b(s), x, y, scale, color, false);
	}

	private static void scaled(GuiGraphics g, Component text, float x, float y, float scale, int color, boolean shadow) {
		g.pose().pushMatrix();
		g.pose().translate(x, y);
		g.pose().scale(scale, scale);
		float before = pixelScale;
		pixelScale *= scale;
		g.drawString(font(), text, 0, 0, fa(color), shadow);
		pixelScale = before;
		g.pose().popMatrix();
	}

	/** Small uppercase caption text. */
	public static void label(GuiGraphics g, String s, int x, int y, int color) {
		scaled(g, b(s.toUpperCase()), x, y, 0.78f, color, false);
	}

	public static int labelWidth(String s) {
		return (int) Math.ceil(boldWidth(s.toUpperCase()) * 0.78f);
	}

	public static String ellipsize(String s, int maxWidth) {
		if (width(s) <= maxWidth) return s;
		String dots = "...";
		int target = Math.max(0, maxWidth - width(dots));
		int lo = 0, hi = s.length();
		while (lo < hi) {
			int mid = (lo + hi + 1) / 2;
			if (width(s.substring(0, mid)) <= target) lo = mid;
			else hi = mid - 1;
		}
		return s.substring(0, lo).stripTrailing() + dots;
	}

	/** Word-wraps to at most maxLines lines; the last one is ellipsized if text is still left over. */
	public static java.util.List<String> wrap(String s, int maxWidth, int maxLines) {
		java.util.List<String> lines = new java.util.ArrayList<>();
		String rest = s.strip();
		while (!rest.isEmpty()) {
			if (lines.size() == maxLines - 1 || width(rest) <= maxWidth) {
				lines.add(ellipsize(rest, maxWidth));
				break;
			}
			int cut = -1;
			for (int i = rest.indexOf(' '); i > 0; i = rest.indexOf(' ', i + 1)) {
				if (width(rest.substring(0, i)) > maxWidth) break;
				cut = i;
			}
			if (cut < 0) cut = Math.max(1, ellipsize(rest, maxWidth).length() - 3);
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
