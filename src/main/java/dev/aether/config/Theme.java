package dev.aether.config;

import com.google.gson.JsonObject;

/** UI colors. Base palette comes from a preset, the accent is free. */
public class Theme {
	public enum Base {
		MIDNIGHT("Midnight", 0x11141D, 0x0E1016, 0x13161E, 0x272A34, 0xFFFFFF, 0xA4A8B4, 0x686B76),
		GRAPHITE("Graphite", 0x141414, 0x1B1B1D, 0x222225, 0x323236, 0xF5F5F5, 0x9A9AA0, 0x66666C),
		OCEAN("Deep Ocean", 0x0C1520, 0x101C2A, 0x152434, 0x223449, 0xEEF6FF, 0x84A0BC, 0x55708C),
		LIGHT("Daylight", 0xEEF0F6, 0xF7F8FB, 0xFFFFFF, 0xD8DBE6, 0x161827, 0x4B5068, 0x767B92),
		/** The player's own colors; the only one whose values change. */
		CUSTOM("Custom", 0x11141D, 0x0E1016, 0x13161E, 0x272A34, 0xFFFFFF, 0xA4A8B4, 0x686B76);

		public final String label;
		public int background, sidebar, card, border, text, textDim, textMuted;

		Base(String label, int background, int sidebar, int card, int border, int text, int textDim, int textMuted) {
			this.label = label;
			this.background = background;
			this.sidebar = sidebar;
			this.card = card;
			this.border = border;
			this.text = text;
			this.textDim = textDim;
			this.textMuted = textMuted;
		}
	}

	public static final int[] ACCENT_PRESETS = {0x8A5CFF, 0x3B82F6, 0x22C55E, 0xEF4444, 0xF59E0B, 0xEC4899, 0x14B8A6, 0xE5E7EB};

	public Base base = Base.MIDNIGHT;
	public int accent = 0x8A5CFF;
	public int success = 0x5FE0B8;
	/** Second colour of the selection gradients (accent on the left fading into this). */
	public int accent2 = 0x4CC9F0;
	/** 0-255, alpha of the panel background. */
	public int opacity = 220;
	public int radius = 5;
	public boolean dimBackground = true;
	public boolean blur = true;
	/** Multiplier on top of the automatic menu size. */
	public float menuScale = 1f;
	public boolean animations = true;
	/** A picture of the player's behind the main menu and other menus outside a world. */
	public boolean menuImage;
	/** 0-200, how much the picture is darkened. */
	public int menuImageDim = 80;
	/** The drifting lights and specks over the picture. */
	public boolean menuImageEffects = true;

	/** Dark text on a pale ground: the glass turns white and the panels nearly opaque. */
	public boolean light() {
		int c = base.background;
		return (c >> 16 & 255) * 299 + (c >> 8 & 255) * 587 + (c & 255) * 114 > 128_000;
	}

	/** A pale panel let through the night picture behind it turns grey and violet: on light themes it stays nearly opaque. */
	private int panelAlpha() {
		return light() ? Math.max(opacity, 0xF2) : opacity;
	}

	public int bg() {
		return (panelAlpha() << 24) | base.background;
	}

	/** The base background, darkened (lightened a little on light themes). */
	private int shade(float f) {
		int c = base.background;
		int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
		if (r + g + b > 450) f *= 0.12f;
		return (int) (r * (1 - f)) << 16 | (int) (g * (1 - f)) << 8 | (int) (b * (1 - f));
	}

	/** Right-hand settings panel. */
	public int panel() {
		return (panelAlpha() << 24) | shade(0.33f);
	}

	/** Status bar along the bottom. */
	public int statusBar() {
		return (panelAlpha() << 24) | shade(0.45f);
	}

	/** Sunken fields: segmented controls, key boxes, dropdowns. */
	public int inset() {
		return 0xFF000000 | shade(0.48f);
	}

	/** A quiet neutral wash for hovered rows, whatever the border colour is. */
	public int hover(float amount) {
		return ((int) (amount * 0x12) << 24) | base.text;
	}

	public int accent2() {
		return 0xFF000000 | accent2;
	}

	public int sidebar() {
		return (panelAlpha() << 24) | base.sidebar;
	}

	public int card() {
		return 0xFF000000 | base.card;
	}

	public int border() {
		return 0xFF000000 | base.border;
	}

	public int text() {
		return 0xFF000000 | base.text;
	}

	public int textDim() {
		return 0xFF000000 | base.textDim;
	}

	public int textMuted() {
		return 0xFF000000 | base.textMuted;
	}

	public int accent() {
		return 0xFF000000 | accent;
	}

	public int accent(int alpha) {
		return (alpha << 24) | accent;
	}

	public int successColor() {
		return 0xFF000000 | success;
	}

	public JsonObject save() {
		JsonObject o = new JsonObject();
		o.addProperty("base", base.name());
		o.addProperty("accent", accent);
		o.addProperty("opacity", opacity);
		o.addProperty("radius", radius);
		o.addProperty("dimBackground", dimBackground);
		o.addProperty("blur", blur);
		o.addProperty("menuScale", menuScale);
		o.addProperty("animations", animations);
		o.addProperty("accent2", accent2);
		o.addProperty("menuImage", menuImage);
		o.addProperty("menuImageDim", menuImageDim);
		o.addProperty("menuImageEffects", menuImageEffects);
		Base c = Base.CUSTOM;
		com.google.gson.JsonArray custom = new com.google.gson.JsonArray();
		for (int v : new int[]{c.background, c.sidebar, c.card, c.border, c.text, c.textDim, c.textMuted}) custom.add(v);
		o.add("custom", custom);
		return o;
	}

	public void load(JsonObject o) {
		try {
			if (o.has("base")) base = Base.valueOf(o.get("base").getAsString());
		} catch (IllegalArgumentException ignored) {
		}
		if (o.has("accent")) accent = o.get("accent").getAsInt() & 0xFFFFFF;
		if (o.has("opacity")) opacity = Math.max(120, Math.min(255, o.get("opacity").getAsInt()));
		// 238 was the old default; move people still on it to the new, glassier one
		if (opacity == 238) opacity = 220;
		if (o.has("radius")) radius = Math.max(0, Math.min(8, o.get("radius").getAsInt()));
		if (o.has("dimBackground")) dimBackground = o.get("dimBackground").getAsBoolean();
		if (o.has("blur")) blur = o.get("blur").getAsBoolean();
		if (o.has("menuScale")) menuScale = Math.max(0.6f, Math.min(1.4f, o.get("menuScale").getAsFloat()));
		if (o.has("animations")) animations = o.get("animations").getAsBoolean();
		if (o.has("accent2")) accent2 = o.get("accent2").getAsInt() & 0xFFFFFF;
		if (o.has("menuImage")) menuImage = o.get("menuImage").getAsBoolean();
		if (o.has("menuImageDim")) menuImageDim = Math.max(0, Math.min(200, o.get("menuImageDim").getAsInt()));
		if (o.has("menuImageEffects")) menuImageEffects = o.get("menuImageEffects").getAsBoolean();
		if (o.has("custom") && o.getAsJsonArray("custom").size() == 7) {
			var a = o.getAsJsonArray("custom");
			Base c = Base.CUSTOM;
			c.background = a.get(0).getAsInt() & 0xFFFFFF;
			c.sidebar = a.get(1).getAsInt() & 0xFFFFFF;
			c.card = a.get(2).getAsInt() & 0xFFFFFF;
			c.border = a.get(3).getAsInt() & 0xFFFFFF;
			c.text = a.get(4).getAsInt() & 0xFFFFFF;
			c.textDim = a.get(5).getAsInt() & 0xFFFFFF;
			c.textMuted = a.get(6).getAsInt() & 0xFFFFFF;
		}
	}
}
