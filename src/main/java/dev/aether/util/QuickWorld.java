package dev.aether.util;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;

/**
 * Opens a single-player world when the launcher asks for one ({@code -Daether.world=<folder>}). The game's own way,
 * {@code --quickPlaySingleplayer}, starts loading the world before every mod has finished starting, and Xaero's
 * minimap crashes the world's server then. Here the world opens from the main menu, a moment after it is up.
 */
public final class QuickWorld {
	private static final String WORLD = System.getProperty("aether.world");
	private static int menuTicks;
	private static boolean done;

	private QuickWorld() {
	}

	public static boolean wanted() {
		return WORLD != null && !done;
	}

	public static void tick(Minecraft mc) {
		boolean menu = mc.screen instanceof TitleScreen || mc.screen instanceof dev.aether.ui.AetherTitleScreen;
		if (!menu || mc.getOverlay() != null) {
			menuTicks = 0;
			return;
		}
		if (++menuTicks < 20) return;
		done = true;
		mc.createWorldOpenFlows().openWorld(WORLD, () -> mc.setScreen(new TitleScreen()));
	}
}
