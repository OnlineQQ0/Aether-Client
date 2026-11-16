package dev.aether.util;

import dev.aether.AetherClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import org.lwjgl.glfw.GLFW;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * A frame-rate measurement for comparing builds, started with {@code -Daether.bench=<seconds>}. It runs ZakoOpt's own
 * comparison scene (the same buildings, mobs and forest every time) from the main menu, reads ZakoOpt's frame counter
 * once a second while stepping through the scene's views, writes one line starting with "AETHER BENCH" to the log and
 * closes the game. Without ZakoOpt it measures in the world given with {@code -Daether.world} instead.
 * Without the property it does nothing.
 */
public final class Bench {
	private static final int SECONDS = Integer.getInteger("aether.bench", 0);
	private static final int SETTLE_TICKS = 15 * 20, VIEW_TICKS = 12 * 20;

	private static int menuTicks, ticks;
	private static boolean started;
	private static final List<Double> samples = new ArrayList<>();
	private static Method recentFps, move;

	private Bench() {
	}

	public static boolean active() {
		return SECONDS > 0;
	}

	private static boolean zako() {
		return net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("zakoopt");
	}

	public static void tick(Minecraft mc) throws ReflectiveOperationException {
		// a window in the background is slowed by the system: the measured one asks to be in front, and never counts as idle
		mc.getFramerateLimitTracker().onInputReceived();
		if (!zako()) {
			world(mc);
			return;
		}
		Screen screen = mc.screen;
		if (!started) {
			boolean menu = screen instanceof TitleScreen || screen instanceof dev.aether.ui.AetherTitleScreen;
			if (!menu || mc.getOverlay() != null || ++menuTicks < 40) return;
			started = true;
			GLFW.glfwFocusWindow(mc.getWindow().handle());
			Class<?> bench = Class.forName("zako.opt.bench.Bench");
			recentFps = bench.getMethod("recentFps");
			bench.getMethod("compare", Screen.class).invoke(null, screen);
			return;
		}
		if (screen == null || !screen.getClass().getName().equals("zako.opt.bench.CompareScreen") || mc.level == null) return;
		ticks++;
		if (ticks < SETTLE_TICKS) return;
		int since = ticks - SETTLE_TICKS;
		if (since > 0 && since % VIEW_TICKS == 0) {
			if (move == null) {
				move = screen.getClass().getDeclaredMethod("move", int.class);
				move.setAccessible(true);
			}
			move.invoke(screen, 1);
		}
		// a second after each view change goes to loading what came into sight
		if (since % 20 == 0 && since % VIEW_TICKS >= 40) samples.add((Double) recentFps.invoke(null));
		if (samples.size() >= SECONDS) finish(mc, "zakoopt compare");
	}

	/** Without ZakoOpt: the camera turns in the world the game was started in. */
	private static void world(Minecraft mc) {
		if (mc.player == null || mc.level == null || mc.screen != null) return;
		if (ticks++ == 0) GLFW.glfwFocusWindow(mc.getWindow().handle());
		if (ticks < SETTLE_TICKS) return;
		mc.player.setYRot(mc.player.getYRot() + 2f);
		mc.player.setXRot(10);
		if ((ticks - SETTLE_TICKS) % 20 == 0) samples.add((double) mc.getFps());
		if (samples.size() >= SECONDS) finish(mc, "world");
	}

	private static void finish(Minecraft mc, String where) {
		List<Double> sorted = new ArrayList<>(samples);
		sorted.sort(null);
		double avg = samples.stream().mapToDouble(Double::doubleValue).average().orElse(0);
		double low = sorted.get(Math.max(0, sorted.size() / 20));
		AetherClient.LOG.info("AETHER BENCH where={} avg={} low5={} min={} max={} samples={} focused={}", where, Math.round(avg), Math.round(low),
				Math.round(sorted.get(0)), Math.round(sorted.get(sorted.size() - 1)), samples.size(), mc.isWindowActive());
		mc.stop();
	}
}
