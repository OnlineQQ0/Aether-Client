package dev.aether.ui;

import dev.aether.config.ConfigManager;
import dev.aether.config.Theme;
import dev.aether.input.Bind;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

import java.util.HashMap;
import java.util.Map;
import java.util.function.DoubleConsumer;
import java.util.function.IntConsumer;

/**
 * Immediate mode widgets shared by the menu screens. Each frame the screen draws widgets and the widgets
 * register their clickable areas with the {@link HitList}; input is matched against last frame's areas.
 */
public final class Widgets {
	private final HitList hits;
	private final Map<String, Float> anims = new HashMap<>();

	/** Jumps an animated value straight to v (the next follow/anim glides on from there). */
	public void set(String id, float v) {
		anims.put(id, v);
	}
	private final Map<String, float[]> hsvCache = new HashMap<>();
	private long lastFrame = System.nanoTime();
	private float dt;

	public String capturingBind;
	public IntConsumer captureTarget;
	/** The key that finished a capture also produces a typed character right after; drop it. */
	public boolean swallowChar;

	public Widgets(HitList hits) {
		this.hits = hits;
	}

	public static Theme t() {
		return ConfigManager.THEME;
	}

	public void beginFrame() {
		long now = System.nanoTime();
		dt = Math.min(0.1f, (now - lastFrame) / 1_000_000_000f);
		lastFrame = now;
	}

	/** Eases a 0..1 value toward on/off. */
	public float anim(String id, boolean on) {
		float target = on ? 1 : 0;
		if (!t().animations) {
			anims.put(id, target);
			return target;
		}
		float v = anims.getOrDefault(id, target);
		v += (target - v) * (1 - (float) Math.exp(-dt * 12));
		if (Math.abs(target - v) < 0.002f) v = target;
		anims.put(id, v);
		return v;
	}

	/** Glides a value toward target (positions of sliding highlights). The first call jumps straight there. */
	public float follow(String id, float target, float speed) {
		Float current = anims.get(id);
		if (current == null || !t().animations) {
			anims.put(id, target);
			return target;
		}
		float v = current + (target - current) * (1 - (float) Math.exp(-dt * speed));
		if (Math.abs(target - v) < 0.01f) v = target;
		anims.put(id, v);
		return v;
	}

	public void toggle(GuiGraphics g, int x, int y, String id, boolean on, Runnable onClick) {
		float a = anim("tg:" + id, on);
		int w = 22, h = 12;
		// dark glass when off, the selected plate when on; the knob slides over and lights up
		float old = Draw.fade;
		Draw.fade = old * (1 - a);
		Draw.glassPlate(g, x, y, x + w, y + h, 0, Draw.withAlpha(t().inset(), 0xD0));
		Draw.fade = old;
		Draw.selectedPlate(g, x, y, x + w, y + h, a);
		int knobX = Math.round(x + 2 + a * (w - 12));
		int knob = Draw.mix(t().textMuted(), Draw.LILAC, a);
		Draw.hgradient(g, knobX, y + 2, knobX + 8, y + 10, 3, knob, knob);
		hits.add(x - 2, y - 2, x + w + 2, y + h + 2, (mx, my, b) -> onClick.run());
	}

	/** Slider; {@code set} receives a 0..1 fraction. */
	public void slider(GuiGraphics g, int x, int y, int w, double fraction, DoubleConsumer set) {
		fraction = Mth.clamp(fraction, 0, 1);
		// a dark groove, the filled part in the violets of the controls, and a small rounded knob
		Draw.round(g, x, y, x + w, y + 3, 1, 0xA0050509);
		int fill = (int) (w * fraction);
		if (fill > 1) Draw.hgradient(g, x, y, x + fill, y + 3, 1, t().accent(), Draw.mix(t().accent(), Draw.LILAC, (float) fraction));
		int kx = x + fill;
		Draw.glow(g, kx, y + 1, 7, 6, t().accent(0x40));
		Draw.round(g, kx - 3, y - 3, kx + 3, y + 5, 2, 0xFFEDE7FF);
		DragHandler drag = (mx, my) -> set.accept(Mth.clamp((mx - x) / (double) w, 0, 1));
		hits.add(x - 4, y - 5, x + w + 5, y + 8, (mx, my, b) -> {
			drag.drag(mx, my);
			hits.dragging = drag;
		});
	}

	/** Segmented control. */
	public void segmented(GuiGraphics g, int x, int y, int w, int h, java.util.List<String> options, String selected, java.util.function.Consumer<String> set) {
		Draw.round(g, x, y, x + w, y + h, Math.max(2, Math.min(6, h / 3)), Draw.withAlpha(t().inset(), 0xC0));
		int n = options.size();
		for (int i = 0; i < n; i++) {
			int sx = x + 2 + (w - 4) * i / n;
			int ex = x + 2 + (w - 4) * (i + 1) / n;
			String opt = options.get(i);
			boolean sel = opt.equals(selected);
			if (sel) Draw.selectedPlate(g, sx, y + 2, ex, y + h - 2, 1);
			String label = Draw.ellipsize(L.mode(opt), ex - sx - 4, 0.88f);
			Draw.textCenterScaled(g, label, (sx + ex) / 2f, y + (h - 7) / 2f, 0.88f, sel ? t().text() : t().textDim());
			hits.add(sx, y, ex, y + h, (mx, my, b) -> set.accept(opt));
		}
	}

	public void button(GuiGraphics g, int x, int y, int w, int h, String label, boolean primary, Runnable onClick) {
		float hover = Draw.eased("widgets:" + label, hits.hovered(x, y, x + w, y + h));
		if (primary) Draw.auroraButton(g, x, y, x + w, y + h, t().radius, hover);
		else Draw.glassPlate(g, x, y, x + w, y + h, hover, Draw.mix(t().inset(), t().card(), 0.7f));
		Draw.textCenterScaled(g, label, x + w / 2f, y + (h - 7) / 2f, 0.9f, t().text());
		hits.add(x, y, x + w, y + h, (mx, my, b) -> onClick.run());
	}

	/** A box showing a bind; click to start listening for the next key or mouse button. */
	public void bindBox(GuiGraphics g, int x, int y, int w, int h, String id, int bind, IntConsumer set) {
		boolean listening = id.equals(capturingBind);
		boolean hover = hits.hovered(x, y, x + w, y + h);
		Draw.glassPlate(g, x, y, x + w, y + h, Draw.eased("bind:" + id, listening || hover), t().inset());
		String text = listening ? L.ui("bind.listening", "Press a key...") : bind == Bind.NONE ? L.ui("bind.none", "Click to bind") : Bind.name(bind);
		int color = listening ? t().text() : bind == Bind.NONE ? t().textMuted() : t().text();
		Draw.icon(g, "keyboard", x + 5, y + (h - 10) / 2, 10, listening ? t().accent() : t().textMuted());
		Draw.textCenterScaled(g, Draw.ellipsize(text, (int) ((w - 24) / 0.82f)), x + w / 2f + 6, y + (h - 6) / 2f, 0.82f, color);
		hits.add(x, y, x + w, y + h, (mx, my, b) -> {
			if (b == 1) {
				set.accept(Bind.NONE);
				capturingBind = null;
				return;
			}
			capturingBind = id;
			captureTarget = set;
		});
	}

	/** Called by the screen with the captured bind (or NONE to clear). */
	public boolean finishCapture(int bind) {
		if (capturingBind == null) return false;
		captureTarget.accept(bind);
		capturingBind = null;
		captureTarget = null;
		ConfigManager.markDirty();
		return true;
	}

	public void cancelCapture() {
		capturingBind = null;
		captureTarget = null;
	}

	public static final int PICKER_HEIGHT = 96;

	/** Full color picker: saturation/brightness field, hue bar, optional alpha bar, swatch and hex. */
	public void colorPicker(GuiGraphics g, int x, int y, int w, String id, int argb, boolean withAlpha, IntConsumer set, TextField hexField) {
		float[] hsv = hsvCache.computeIfAbsent(id, k -> toHsv(argb));
		// keep the cached hue when the color is grey, otherwise follow the actual value
		if ((toRgb(hsv) & 0xFFFFFF) != (argb & 0xFFFFFF)) {
			float[] fresh = toHsv(argb);
			if (fresh[1] > 0.001f && fresh[2] > 0.001f) hsv[0] = fresh[0];
			hsv[1] = fresh[1];
			hsv[2] = fresh[2];
		}
		int alpha = argb >>> 24;

		int fieldH = 48;
		// saturation (x) / brightness (y) field for the current hue
		Draw.begin(g);
		for (int i = 0; i < w; i++) {
			float s = i / (float) (w - 1);
			Draw.vquad(g, x + i, y, x + i + 1, y + fieldH, Draw.hsv(hsv[0], s, 1), 0xFF000000);
		}
		Draw.end(g);
		Draw.outline(g, x, y, x + w, y + fieldH, 0, t().border());
		int kx = x + (int) (hsv[1] * (w - 1));
		int ky = y + (int) ((1 - hsv[2]) * (fieldH - 1));
		Draw.outline(g, kx - 3, ky - 3, kx + 4, ky + 4, 3, 0xFFFFFFFF);
		DragHandler svDrag = (mx, my) -> {
			hsv[1] = (float) Mth.clamp((mx - x) / (w - 1), 0, 1);
			hsv[2] = (float) (1 - Mth.clamp((my - y) / (fieldH - 1), 0, 1));
			set.accept(alpha << 24 | toRgb(hsv) & 0xFFFFFF);
		};
		hits.add(x, y, x + w, y + fieldH, (mx, my, b) -> {
			svDrag.drag(mx, my);
			hits.dragging = svDrag;
		});

		int hy = y + fieldH + 5;
		Draw.begin(g);
		for (int i = 0; i < w; i++) Draw.solid(g, x + i, hy, x + i + 1, hy + 6, Draw.hsv(i / (float) w, 1, 1));
		Draw.end(g);
		int hx = x + (int) (hsv[0] * (w - 1));
		g.fill(hx - 1, hy - 1, hx + 2, hy + 7, 0xFFFFFFFF);
		DragHandler hueDrag = (mx, my) -> {
			hsv[0] = (float) Mth.clamp((mx - x) / w, 0, 0.999);
			set.accept(alpha << 24 | toRgb(hsv) & 0xFFFFFF);
		};
		hits.add(x, hy - 2, x + w, hy + 8, (mx, my, b) -> {
			hueDrag.drag(mx, my);
			hits.dragging = hueDrag;
		});

		int ay = hy + 10;
		if (withAlpha) {
			Draw.begin(g);
			for (int i = 0; i < w; i += 4) {
				for (int j = 0; j < 6; j += 3) Draw.solid(g, x + i, ay + j, Math.min(x + w, x + i + 4), ay + j + 3, ((i / 4 + j / 3) % 2 == 0) ? 0xFF888888 : 0xFF555555);
			}
			for (int i = 0; i < w; i++) Draw.solid(g, x + i, ay, x + i + 1, ay + 6, Draw.withAlpha(argb, (int) (255 * i / (float) w)));
			Draw.end(g);
			int ax = x + (int) (alpha / 255f * (w - 1));
			g.fill(ax - 1, ay - 1, ax + 2, ay + 7, 0xFFFFFFFF);
			DragHandler alphaDrag = (mx, my) -> {
				int na = (int) Math.round(Mth.clamp((mx - x) / w, 0, 1) * 255);
				set.accept(na << 24 | (toRgb(hsv) & 0xFFFFFF));
			};
			hits.add(x, ay - 2, x + w, ay + 8, (mx, my, b) -> {
				alphaDrag.drag(mx, my);
				hits.dragging = alphaDrag;
			});
			ay += 10;
		}

		// swatch + RGB readout + editable hex
		Draw.round(g, x, ay, x + 14, ay + 14, t().radius, 0xFF000000 | argb);
		int r = argb >> 16 & 255, gr = argb >> 8 & 255, b = argb & 255;
		int boxW = (w - 18 - 50) / 3;
		String[] parts = {"R " + r, "G " + gr, "B " + b};
		for (int i = 0; i < 3; i++) {
			int bx = x + 18 + i * (boxW + 2);
			Draw.glassPlate(g, bx, ay, bx + boxW, ay + 14, 0, t().card());
			Draw.scaled(g, parts[i], bx + 4, ay + 4, 0.75f, t().textDim(), false);
		}
		int hxBox = x + w - 48;
		boolean editing = hexField.focused && id.equals(hexOwner);
		Draw.glassPlate(g, hxBox, ay, x + w, ay + 14, Draw.eased("hex:" + id, editing), t().card());
		if (editing) {
			hexField.render(g, hxBox + 4, ay + 3, 44, "", t().text(), t().textMuted(), t().accent());
		} else {
			String hex = withAlpha ? String.format("#%08X", argb) : String.format("#%06X", argb & 0xFFFFFF);
			Draw.scaled(g, hex, hxBox + 3, ay + 4, withAlpha ? 0.62f : 0.75f, t().text(), false);
		}
		hits.add(hxBox, ay, x + w, ay + 14, (mx, my, btn) -> {
			hexOwner = id;
			hexTarget = set;
			hexAlpha = withAlpha;
			hexField.set(withAlpha ? String.format("%08X", argb) : String.format("%06X", argb & 0xFFFFFF));
			hexField.focused = true;
		});
	}

	public String hexOwner;
	public IntConsumer hexTarget;
	public boolean hexAlpha;

	/** Applies the hex field to whichever picker opened it. */
	public void submitHex(String text) {
		if (hexTarget == null) return;
		try {
			long v = Long.parseLong(text.replace("#", ""), 16);
			int argb = text.replace("#", "").length() > 6 ? (int) v : (int) (0xFF000000L | v);
			if (!hexAlpha) argb |= 0xFF000000;
			hexTarget.accept(argb);
			hsvCache.remove(hexOwner);
			ConfigManager.markDirty();
		} catch (NumberFormatException ignored) {
		}
	}

	public int pickerHeight(boolean withAlpha) {
		return withAlpha ? PICKER_HEIGHT : PICKER_HEIGHT - 10;
	}

	private static float[] toHsv(int argb) {
		float r = (argb >> 16 & 255) / 255f, g = (argb >> 8 & 255) / 255f, b = (argb & 255) / 255f;
		float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b)), d = max - min;
		float h = 0;
		if (d > 0) {
			if (max == r) h = ((g - b) / d) % 6;
			else if (max == g) h = (b - r) / d + 2;
			else h = (r - g) / d + 4;
			h /= 6;
			if (h < 0) h += 1;
		}
		return new float[]{h, max == 0 ? 0 : d / max, max};
	}

	private static int toRgb(float[] hsv) {
		return Mth.hsvToRgb(hsv[0], hsv[1], hsv[2]);
	}

	public interface DragHandler {
		void drag(double mx, double my);
	}
}
