package dev.aether.ui;

import dev.aether.config.ConfigManager;
import dev.aether.config.Theme;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;

/** How far a list is scrolled: it glides to where it was sent, and has a slim slider at its right edge. */
final class Scroller {
	static final int WIDTH = 3;

	private int x, top, bottom, furthest;
	/** In units from the top of the list: where it stands and where it glides to. */
	private double at, target;
	private long glidedAt;
	/** Where the slider was taken hold of, from its top; -1 while it isn't held. */
	private double grip = -1;

	/** @param furthest how much of the list doesn't fit */
	void place(int x, int top, int bottom, int furthest) {
		this.x = x;
		this.top = top;
		this.bottom = bottom;
		this.furthest = Math.max(0, furthest);
		target = Mth.clamp(target, 0, this.furthest);
	}

	void toTop() {
		at = target = 0;
	}

	void by(double units) {
		target = Mth.clamp(target + units, 0, furthest);
	}

	/** Moves on by the time that has passed; where the list stands now. */
	int glide() {
		long now = Util.getMillis();
		float passed = (now - glidedAt) / 1000f;
		glidedAt = now;
		at += (target - at) * (ConfigManager.THEME.animations && grip < 0 ? 1 - Math.exp(-passed * 20) : 1);
		if (Math.abs(target - at) < 0.3) at = target;
		return (int) Math.round(at);
	}

	boolean held() {
		return grip >= 0;
	}

	private int thumbHeight() {
		int track = bottom - top;
		return Math.max(16, track * track / (track + furthest));
	}

	private double thumbY() {
		return top + (bottom - top - thumbHeight()) * at / furthest;
	}

	void draw(GuiGraphics g, double mouseX, double mouseY) {
		if (furthest == 0) return;
		Theme theme = ConfigManager.THEME;
		int y = (int) Math.round(thumbY());
		float lit = Draw.eased(this, held() || over(mouseX, mouseY));
		Draw.begin(g);
		Draw.round(g, x, top, x + WIDTH, bottom, 1, theme.light() ? 0x14000000 : 0x60050509);
		Draw.round(g, x, y, x + WIDTH, y + thumbHeight(), 1, Draw.mix(Draw.alpha(theme.textMuted(), 0.7f), theme.accent(), lit));
		Draw.end(g);
	}

	private boolean over(double mouseX, double mouseY) {
		return furthest > 0 && Draw.inside(mouseX, mouseY, x - 3, top, x + WIDTH + 6, bottom);
	}

	/** Takes hold of the slider if the mouse is on it. */
	boolean press(double mouseX, double mouseY) {
		if (!over(mouseX, mouseY)) return false;
		double into = mouseY - thumbY();
		grip = into >= 0 && into < thumbHeight() ? into : thumbHeight() / 2.0;
		drag(mouseY);
		return true;
	}

	void drag(double mouseY) {
		int room = bottom - top - thumbHeight();
		target = at = Mth.clamp((mouseY - grip - top) / room, 0, 1) * furthest;
	}

	void release() {
		grip = -1;
	}
}
