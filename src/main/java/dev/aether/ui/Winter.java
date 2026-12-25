package dev.aether.ui;

import dev.aether.AetherClient;
import dev.aether.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.Util;

import java.time.LocalDate;
import java.util.Random;

/**
 * Winter over the loading screen and the menus, from December to the middle of January: snow lies on the mountains and
 * falls over the picture. The launcher has the same.
 */
public final class Winter {
	public static final boolean SEASON = season(LocalDate.now());
	/** The snow lying on the ranges, far to near: the lowest part of the pictures of {@link LoadingArt#LAYERS}. */
	static final Identifier[] COVERS = {cover("far"), cover("mid"), cover("near")};
	static final int COVER_TOP = 640, COVER_H = 440;

	/** How near a flake is, where it starts across and down, the pace of its sway and where in the sway it starts. */
	private record Flake(float near, float x, float y, float pace, float phase) {
	}

	private static final Flake[] FLAKES = new Flake[170];
	private static double clock;
	private static long lastFrame;

	static {
		Random random = new Random(0x5709L);
		for (int i = 0; i < FLAKES.length; i++) {
			float near = random.nextFloat();
			FLAKES[i] = new Flake(near * near, random.nextFloat(), random.nextFloat(), 0.4f + 0.6f * random.nextFloat(), random.nextFloat() * 6.28f);
		}
	}

	private Winter() {
	}

	private static boolean season(LocalDate day) {
		return day.getMonthValue() == 12 || day.getMonthValue() == 1 && day.getDayOfMonth() <= 15;
	}

	private static Identifier cover(String range) {
		return Identifier.fromNamespaceAndPath(AetherClient.MOD_ID, "loading/snow_" + range);
	}

	public static boolean on() {
		return SEASON && ModuleManager.TITLE_MENU.winter();
	}

	/**
	 * Falling snow, nearer flakes larger, brighter and faster. The loading screen fading out and the menu under it draw
	 * the same flakes: they share the clock, which waits while the game holds up the frames instead of jumping ahead.
	 */
	static void snow(GuiGraphics g, int width, int height, float alpha, float lookX) {
		long now = Util.getMillis();
		clock += Math.min(now - lastFrame, 100) / 1000.0;
		lastFrame = now;
		float unit = 1f / Minecraft.getInstance().getWindow().getGuiScale(), grow = height / unit / 1080;
		Draw.begin(g, FLAKES.length);
		for (Flake flake : FLAKES) {
			// circles of whole screen pixels: a bigger one drawn smaller would glitter on its way down
			int pixels = Math.max(2, Math.round((1.8f + 4 * flake.near) * grow));
			float size = pixels * unit;
			double down = (flake.y + clock * (0.03 + 0.055 * flake.near)) % 1;
			double sway = Math.sin(clock * flake.pace + flake.phase) * (0.004 + 0.008 * flake.near);
			double across = flake.x + clock * 0.006 + sway - lookX * 0.03 * flake.near;
			float x = (float) (across - Math.floor(across)) * (width + size) - size, y = (float) down * (height + size) - size;
			Atlas.Spot dot = Tex.circleSpot(pixels);
			Draw.begin(g).add(x, y, x + size, y + size, dot.u1(), dot.v1(), dot.u2(), dot.v2(), ARGB.color(Math.round(alpha * (70 + 130 * flake.near)), 0xE8EDFF));
			Draw.end(g);
		}
		Draw.end(g);
	}
}
