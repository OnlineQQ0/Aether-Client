package dev.aether.config;

import com.google.gson.JsonObject;

/** UI colors: one of three fixed themes, all with the quiet Aether violet; panel settings (opacity, corners, size) stay free. */
public class Theme {
	public enum Base {
		/** The client's own: the blue-black of the night sky. */
		AETHER("Aether", 0x181B24, 0x14161E, 0x1D202A, 0x2E313C, 0xE2E4EC, 0xA4A8B4, 0x757986),
		DARK("Dark", 0x1B1B1D, 0x202022, 0x28282B, 0x38383C, 0xE6E6E9, 0xA0A0A6, 0x74747B),
		LIGHT("Light", 0xEEF0F6, 0xF7F8FB, 0xFFFFFF, 0xD8DBE6, 0x2A2D3E, 0x565B70, 0x7D8296);

		public final String label;
		public final int background, sidebar, card, border, text, textDim, textMuted;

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

	public Base base = Base.AETHER;
	public final int accent = 0x8E80C6;
	public final int success = 0x7CC9AE;
	/** Second colour of the selection gradients (accent on the left fading into this). */
	public final int accent2 = 0xB9B1DA;
	/** Any clearer, and a bright world behind the menu shows through its text. */
	public static final int CLEAREST = 208;
	/** {@link #CLEAREST} to 255, alpha of the panel background. */
	public int opacity = 236;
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
		return (panelAlpha() << 24) | shade(0.15f);
	}

	/** Status bar along the bottom. */
	public int statusBar() {
		return (panelAlpha() << 24) | shade(0.22f);
	}

	/** Something chosen or on: simply lighter than what it lies on (on light themes a pale violet). */
	public int selected() {
		return light() ? 0xFFD0CCE3 : 0xFF000000 | mix(base.background, base.text, 0.2f);
	}

	/** The main action of a view, the only filled colour there is. */
	public int primary(float hover) {
		return 0xFF000000 | mix(0x6F62A8, 0x7F72BA, hover);
	}

	private static int mix(int a, int b, float t) {
		int r = Math.round((a >> 16 & 255) * (1 - t) + (b >> 16 & 255) * t), g = Math.round((a >> 8 & 255) * (1 - t) + (b >> 8 & 255) * t);
		return r << 16 | g << 8 | Math.round((a & 255) * (1 - t) + (b & 255) * t);
	}

	/** Sunken fields: segmented controls, key boxes, dropdowns. */
	public int inset() {
		return 0xFF000000 | shade(0.26f);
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
		o.addProperty("opacity", opacity);
		o.addProperty("radius", radius);
		o.addProperty("dimBackground", dimBackground);
		o.addProperty("blur", blur);
		o.addProperty("menuScale", menuScale);
		o.addProperty("animations", animations);
		o.addProperty("menuImage", menuImage);
		o.addProperty("menuImageDim", menuImageDim);
		o.addProperty("menuImageEffects", menuImageEffects);
		return o;
	}

	public void load(JsonObject o) {
		// the five old themes fold into the three: the light one stays light, graphite becomes the dark one
		if (o.has("base")) base = switch (o.get("base").getAsString()) {
			case "LIGHT" -> Base.LIGHT;
			case "DARK", "GRAPHITE" -> Base.DARK;
			default -> Base.AETHER;
		};
		// it could be set down to 120 once, and 220 was the default: both read badly over snow and sky
		if (o.has("opacity") && o.get("opacity").getAsInt() >= CLEAREST && o.get("opacity").getAsInt() != 220) opacity = Math.min(255, o.get("opacity").getAsInt());
		if (o.has("radius")) radius = Math.max(0, Math.min(8, o.get("radius").getAsInt()));
		if (o.has("dimBackground")) dimBackground = o.get("dimBackground").getAsBoolean();
		if (o.has("blur")) blur = o.get("blur").getAsBoolean();
		if (o.has("menuScale")) menuScale = Math.max(0.6f, Math.min(1.4f, o.get("menuScale").getAsFloat()));
		if (o.has("animations")) animations = o.get("animations").getAsBoolean();
		if (o.has("menuImage")) menuImage = o.get("menuImage").getAsBoolean();
		if (o.has("menuImageDim")) menuImageDim = Math.max(0, Math.min(200, o.get("menuImageDim").getAsInt()));
		if (o.has("menuImageEffects")) menuImageEffects = o.get("menuImageEffects").getAsBoolean();
	}
}
