package dev.aether.modules;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.aether.AetherClient;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BindSetting;
import dev.aether.setting.ModeSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.ui.L;
import dev.aether.util.EcoMode;
import dev.aether.util.ReplayRecorder;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Keeps the last minutes of the game and saves them on a key, like a video card's instant replay. The recording is
 * the game's own picture, read back from the video card, so other windows never get into it and true fullscreen is no
 * obstacle. ffmpeg does the encoding; the launcher puts it in its tools folder.
 */
public class InstantReplay extends Module {
	private static final Path FFMPEG = Path.of(System.getProperty("user.home"), "AetherLauncher", "tools", "ffmpeg", "ffmpeg.exe");
	private static final Path FOLDER = Path.of(System.getProperty("user.home"), "Videos", "Aether");
	private static final Path RING = ReplayRecorder.ring();
	private static final DateTimeFormatter NAME = DateTimeFormatter.ofPattern("'Replay' yyyy-MM-dd HHmmss");

	private final NumberSetting length = number("length", "Keep the last", 60, 15, 300, 15, "s");
	private final ModeSetting fps = mode("fps", "Frame rate", "60", "60", "120");
	private final ModeSetting quality = mode("quality", "Quality", "Balanced", "Small", "Balanced", "Best");
	private final dev.aether.setting.BoolSetting sound = bool("sound", "Game sound", true);
	private final BindSetting saveKey = add(new BindSetting("save_key", "Save key", GLFW.GLFW_KEY_F8));

	private volatile ReplayRecorder.Encoder encoder;
	private volatile boolean detecting, saving;
	private volatile Thread save;
	private boolean quitting;
	private ReplayRecorder recorder;
	private String recording = "";

	public InstantReplay() {
		super("instant_replay", "Instant Replay", "Saves the last minutes of the game on a key", Category.MISC, "camera");
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> quit());
		Thread sweep = new Thread(ReplayRecorder::sweep, "Aether replay sweep");
		sweep.setDaemon(true);
		sweep.start();
	}

	/** The game is closing: a replay being saved gets to finish, and the recording goes with the game. */
	private void quit() {
		// a few more frames are drawn while the world is saved, and they would start a new recording
		quitting = true;
		Thread last = save;
		try {
			if (last != null) last.join(10_000);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		stopRecording();
		ReplayRecorder.clear(RING);
	}

	@Override
	public void onEnable() {
		if (!Files.exists(FFMPEG)) {
			// the launcher fetches it on the next start when this file asks for it
			try {
				Files.writeString(mc.gameDirectory.toPath().resolve("aether-wants-ffmpeg"), "");
			} catch (IOException e) {
				AetherClient.LOG.warn("Replay: couldn't ask the launcher for ffmpeg: {}", e.toString());
			}
			dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.CAPTURE, L.tr("aether.instant_replay.no_ffmpeg", "Instant Replay needs ffmpeg: the launcher downloads it on the next game start"));
			return;
		}
		if (encoder != null || detecting) return;
		detecting = true;
		Thread detect = new Thread(() -> {
			encoder = ReplayRecorder.Encoder.detect(FFMPEG);
			detecting = false;
			AetherClient.LOG.info("Replay: encoder {}", encoder == null ? "none" : encoder.name);
		}, "Aether replay encoder check");
		detect.setDaemon(true);
		detect.start();
	}

	@Override
	public void onDisable() {
		stopRecording();
		if (!saving) ReplayRecorder.clear(RING);
	}

	/** Every frame on the render thread, once the picture is complete and before it is shown. */
	public void frame(RenderTarget target) {
		if (quitting || !isEnabled() || encoder == null || EcoMode.active() || mc.getWindow().isMinimized()) {
			if (recorder != null && (!isEnabled() || EcoMode.active())) stopRecording();
			return;
		}
		String wanted = target.width + "x" + target.height + "@" + fps.get() + "/" + length.intValue() + "/" + quality.get() + "/" + sound.get();
		if (recorder == null || !recorder.alive() || !wanted.equals(recording)) {
			// a new size, frame rate or quality starts a new ring: pieces of different streams don't glue together
			stopRecording();
			try {
				recorder = ReplayRecorder.start(FFMPEG, encoder, RING, target.width, target.height, Integer.parseInt(fps.get()), length.intValue(), quality.modes.indexOf(quality.get()), sound.get());
				recording = wanted;
			} catch (IOException e) {
				AetherClient.LOG.warn("Replay: ffmpeg didn't start: {}", e.toString());
				dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.CAPTURE, L.tr("aether.instant_replay.failed", "Instant Replay couldn't start ffmpeg"));
				setEnabled(false);
				return;
			}
		}
		recorder.offer(target);
	}

	private void stopRecording() {
		if (recorder == null) return;
		recorder.stop();
		recorder = null;
		recording = "";
	}

	@Override
	public boolean onBindPressed(int bind) {
		if (bind != saveKey.get()) return false;
		saveReplay();
		return true;
	}

	public void saveReplay() {
		ReplayRecorder current = recorder;
		if (current == null || saving) return;
		saving = true;
		int seconds = length.intValue();
		Thread thread = new Thread(() -> {
			try {
				Path out = current.save(FOLDER, LocalDateTime.now().format(NAME), seconds);
				AetherClient.LOG.info("Replay: saved {}", out);
				mc.execute(() -> dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.CAPTURE, L.tr("aether.instant_replay.saved", "Replay saved: %s", out.getFileName())));
			} catch (IOException e) {
				AetherClient.LOG.warn("Replay: not saved: {}", e.getMessage());
				mc.execute(() -> dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.CAPTURE, L.tr("aether.instant_replay.not_saved", "Replay not saved: %s", e.getMessage())));
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			} finally {
				saving = false;
			}
		}, "Aether replay save");
		thread.setDaemon(true);
		save = thread;
		thread.start();
	}
}
