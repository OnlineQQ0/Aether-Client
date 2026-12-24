package dev.aether.util;

import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.WinNT;
import dev.aether.AetherClient;
import dev.aether.mixin.OptionInstanceAccessor;
import net.minecraft.client.GraphicsPreset;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Util;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Eco mode for a game left running unattended: the launcher puts the file {@code aether-eco} into the game folder and
 * takes it away again, the client looks for it once a second. While it is there the game stays on the server and keeps
 * ticking (reconnects, shortcuts, Menu Navigator and Auto Input work as usual), but the world is not drawn, one frame a
 * second shows the HUD and screens, the sound is off, the view distance is the smallest, particles are minimal and the
 * process runs below normal priority in Windows' efficiency mode.
 * <p>
 * The settings it replaces are written to {@code config/aether/eco-restore.properties} before anything changes, so they
 * come back even when the game crashed or was closed while in eco mode: the next start without the flag puts them back.
 */
public final class EcoMode {
	private static final String FLAG = "aether-eco";
	private static final long CHECK_MS = 1000;
	private static final long FRAME_MS = 1000;
	/** The game loop's rate while nothing is drawn: ticks still run 20 a second, several per loop. */
	private static final int LOOP_FPS = 10;
	private static final int BELOW_NORMAL_PRIORITY_CLASS = 0x4000;

	private static boolean active;
	private static boolean checked;
	private static long lastCheck;
	private static long lastFrame;
	private static int priorityBefore;

	private EcoMode() {
	}

	public static boolean active() {
		return active;
	}

	public static void tick(Minecraft mc) {
		long now = Util.getMillis();
		if (checked && now - lastCheck < CHECK_MS) return;
		checked = true;
		lastCheck = now;
		Answers.tick(mc);
		boolean wanted = Files.exists(mc.gameDirectory.toPath().resolve(FLAG));
		if (wanted == active) {
			// a start after a crash in eco mode, or with the flag gone: the old settings are still waiting in the file
			if (!wanted && Files.exists(restoreFile(mc))) restore(mc);
			return;
		}
		if (wanted) enter(mc);
		else restore(mc);
	}

	/**
	 * Whether this pass of the game loop draws a frame. A minimized window never does, eco mode or not: nobody sees it.
	 * The resource reload screen always does, because the reload finishes from its render call, and so does a picture
	 * someone asked for.
	 */
	public static boolean drawsFrame(Minecraft mc) {
		if (mc.getOverlay() != null || Answers.drawing()) return true;
		if (mc.getWindow().isIconified() || mc.getWindow().isMinimized()) return false;
		if (!active) return true;
		long now = Util.getMillis();
		if (now - lastFrame < FRAME_MS) return false;
		lastFrame = now;
		return true;
	}

	public static boolean drawsWorld() {
		return !active || Answers.drawing();
	}

	/** How often the game loop runs, given the game's own limit. */
	public static int loopLimit(int limit) {
		// chunks are built and handed over frame by frame, so a picture is there sooner at a normal rate
		if (Answers.drawing()) return Math.max(limit, 30);
		return active ? Math.min(limit, LOOP_FPS) : limit;
	}

	private static Path restoreFile(Minecraft mc) {
		return mc.gameDirectory.toPath().resolve("config/aether/eco-restore.properties");
	}

	private static void enter(Minecraft mc) {
		Options options = mc.options;
		Path file = restoreFile(mc);
		// a game restarted in eco mode finds the file from before: those are the real settings, the current ones are eco
		if (!Files.exists(file)) {
			Properties saved = new Properties();
			saved.setProperty("renderDistance", String.valueOf(options.renderDistance().get()));
			saved.setProperty("particles", options.particles().get().name());
			saved.setProperty("masterVolume", String.valueOf(options.getSoundSourceOptionInstance(SoundSource.MASTER).get()));
			saved.setProperty("graphicsPreset", options.graphicsPreset().get().name());
			try {
				Files.createDirectories(file.getParent());
				try (Writer out = Files.newBufferedWriter(file)) {
					saved.store(out, "Settings to bring back when eco mode ends");
				}
			} catch (IOException e) {
				// without the file the settings could not be brought back after a crash, so nothing is changed
				AetherClient.LOG.error("Eco mode: could not save the current settings, staying as is", e);
				return;
			}
		}
		active = true;
		options.renderDistance().set(2);
		options.particles().set(ParticleStatus.MINIMAL);
		options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);
		options.broadcastOptions();
		priorityBefore = Power.priority();
		Power.set(BELOW_NORMAL_PRIORITY_CLASS, true);
		GameWindow.retitle(mc);
		AetherClient.LOG.info("Eco mode on");
	}

	private static void restore(Minecraft mc) {
		Path file = restoreFile(mc);
		Properties saved = new Properties();
		try (Reader in = Files.newBufferedReader(file)) {
			saved.load(in);
		} catch (IOException e) {
			AetherClient.LOG.error("Eco mode: could not read the saved settings", e);
		}
		Options options = mc.options;
		if (!saved.isEmpty()) try {
			options.renderDistance().set(Integer.parseInt(saved.getProperty("renderDistance", "12")));
			options.particles().set(ParticleStatus.valueOf(saved.getProperty("particles", ParticleStatus.ALL.name())));
			options.getSoundSourceOptionInstance(SoundSource.MASTER).set(Double.parseDouble(saved.getProperty("masterVolume", "1.0")));
			// changing the view distance turned the preset into "custom"; set back as a value, applying it would overwrite the rest
			@SuppressWarnings("unchecked")
			OptionInstanceAccessor<GraphicsPreset> preset = (OptionInstanceAccessor<GraphicsPreset>) (Object) options.graphicsPreset();
			preset.aether$setValue(GraphicsPreset.valueOf(saved.getProperty("graphicsPreset", GraphicsPreset.CUSTOM.name())));
		} catch (IllegalArgumentException e) {
			AetherClient.LOG.error("Eco mode: saved settings are damaged, keeping what is set now", e);
		}
		options.broadcastOptions();
		options.save();
		if (active) Power.set(priorityBefore, false);
		active = false;
		try {
			Files.deleteIfExists(file);
		} catch (IOException e) {
			AetherClient.LOG.error("Eco mode: could not remove {}", file, e);
		}
		GameWindow.retitle(mc);
		AetherClient.LOG.info("Eco mode off");
	}

	/** The process's priority and Windows' efficiency mode (EcoQoS: slower clocks, efficient cores). */
	private static final class Power {
		private static final int PROCESS_POWER_THROTTLING = 4;
		private static final int THROTTLE_EXECUTION_SPEED = 1;

		interface Kernel extends Library {
			Kernel INSTANCE = Util.getPlatform() == Util.OS.WINDOWS ? Native.load("kernel32", Kernel.class) : null;

			WinNT.HANDLE GetCurrentProcess();

			int GetPriorityClass(WinNT.HANDLE process);

			boolean SetPriorityClass(WinNT.HANDLE process, int priority);

			boolean SetProcessInformation(WinNT.HANDLE process, int infoClass, Pointer info, int size);
		}

		static int priority() {
			if (Kernel.INSTANCE == null) return 0;
			return Kernel.INSTANCE.GetPriorityClass(Kernel.INSTANCE.GetCurrentProcess());
		}

		static void set(int priority, boolean efficiency) {
			if (Kernel.INSTANCE == null) return;
			WinNT.HANDLE self = Kernel.INSTANCE.GetCurrentProcess();
			if (priority != 0 && !Kernel.INSTANCE.SetPriorityClass(self, priority)) {
				AetherClient.LOG.warn("Eco mode: priority not changed, error {}", Native.getLastError());
			}
			// PROCESS_POWER_THROTTLING_STATE {Version, ControlMask, StateMask}; an empty mask hands the choice back to Windows
			Memory state = new Memory(12);
			state.setInt(0, 1);
			state.setInt(4, efficiency ? THROTTLE_EXECUTION_SPEED : 0);
			state.setInt(8, efficiency ? THROTTLE_EXECUTION_SPEED : 0);
			if (!Kernel.INSTANCE.SetProcessInformation(self, PROCESS_POWER_THROTTLING, state, 12)) {
				AetherClient.LOG.warn("Eco mode: efficiency mode not changed, error {}", Native.getLastError());
			}
		}
	}
}
