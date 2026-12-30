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
import dev.aether.util.Journal;
import dev.aether.util.ReplayRecorder;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Keeps the last minutes of the game and saves them on a key, like a video card's instant replay. The recording is
 * the game's own picture, read back from the video card, so other windows never get into it and true fullscreen is no
 * obstacle. ffmpeg does the encoding; the launcher puts it in its tools folder.
 */
public class InstantReplay extends Module {
	private static final Path FFMPEG = Path.of(System.getProperty("user.home"), "AetherLauncher", "tools", "ffmpeg", "ffmpeg.exe");
	private static final Path FOLDER = Path.of(System.getProperty("user.home"), "Videos", "Aether");
	private static final Path RING = ReplayRecorder.ring();
	private static final DateTimeFormatter NAME = DateTimeFormatter.ofPattern("'Replay' yyyy-MM-dd HHmmss"), DEATH_NAME = DateTimeFormatter.ofPattern("'Death' yyyy-MM-dd HHmmss");
	private static final long AFTER_DEATH = 2_000;
	/** Seconds the ring keeps beyond a clip's length, for when its saving has to wait for another one. */
	private static final int SPARE = 10;
	/** A character left alone can die at its spawn all night, and every clip takes tens of megabytes. */
	private static final int DEATHS_AN_HOUR = 20;
	private static final long HOUR = 3_600_000, LOST = 10_000;

	private final NumberSetting length = number("length", "Keep the last", 60, 15, 300, 15, "s");
	private final ModeSetting fps = mode("fps", "Frame rate", "60", "60", "120");
	private final ModeSetting quality = mode("quality", "Quality", "Balanced", "Small", "Balanced", "Best");
	private final dev.aether.setting.BoolSetting sound = bool("sound", "Game sound", true);
	private final BindSetting saveKey = add(new BindSetting("save_key", "Save key", GLFW.GLFW_KEY_F8));
	private final dev.aether.setting.BoolSetting deathClip = bool("death_clip", "Clip of a death", true);
	private final NumberSetting deathLength = number("death_length", "Clip length", 30, 15, 60, 5, "s").visibleWhen(deathClip::get);

	/** What the ring is being recorded with. */
	private record Take(int width, int height, String fps, int seconds, String quality, boolean sound) {
	}

	/** A death whose clip waits for the moment after it; told: it is in the journal too. */
	private record Death(long at, ReplayRecorder recorder, boolean told, Clip clip) {
	}

	/** The clip of the last death, for the death screen. */
	public static final class Clip {
		private long death;
		private volatile Path file;

		/** Null until it is saved. */
		public Path file() {
			return file;
		}
	}

	private volatile ReplayRecorder.Encoder encoder;
	private volatile boolean detecting, saving;
	/** One at a time: a clip of a death waits for a replay being saved, and the other way round. */
	private final ExecutorService saves = Executors.newSingleThreadExecutor(task -> {
		Thread thread = new Thread(task, "Aether replay save");
		thread.setDaemon(true);
		return thread;
	});
	private boolean quitting;
	private ReplayRecorder recorder;
	private Take recording;
	private Death death;
	private Clip clip;
	private final ArrayDeque<Long> clips = new ArrayDeque<>();
	private int takes;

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
		stopRecording();
		saves.execute(() -> ReplayRecorder.clear(RING));
		saves.shutdown();
		try {
			saves.awaitTermination(10, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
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
		saves.execute(() -> {
			if (!isEnabled()) ReplayRecorder.clear(RING);
		});
	}

	/** Every frame on the render thread, once the picture is complete and before it is shown. */
	public void frame(RenderTarget target) {
		if (quitting || !isEnabled() || encoder == null || EcoMode.active() || mc.getWindow().isMinimized()) {
			if (recorder != null && (!isEnabled() || EcoMode.active())) stopRecording();
			return;
		}
		Take wanted = new Take(target.width, target.height, fps.get(), kept(), quality.get(), sound.get());
		if (recorder == null || !recorder.alive() || !wanted.equals(recording)) {
			// a new size, frame rate or quality starts a new ring: pieces of different streams don't glue together
			stopRecording();
			try {
				recorder = ReplayRecorder.start(FFMPEG, encoder, RING.resolve(String.valueOf(++takes)), target.width, target.height, Integer.parseInt(fps.get()), wanted.seconds, quality.modes.indexOf(quality.get()), sound.get());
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

	/** What is still to be saved from it is saved first; then its pieces go. */
	private void stopRecording() {
		if (recorder == null) return;
		ReplayRecorder stopped = recorder;
		stopped.stop();
		saveDeath();
		recorder = null;
		recording = null;
		saves.execute(stopped::clear);
	}

	private int kept() {
		return deathClip.get() ? Math.max(length.intValue(), deathLength.intValue() + SPARE) : length.intValue();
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
		save(current, LocalDateTime.now().format(NAME), length.intValue(), System.currentTimeMillis(), null);
	}

	/** On the game thread. The clip goes on for a moment after the death; another death within that moment is in the same clip. */
	public void onDeath(long at, boolean told) {
		// a minimized game draws no frames: the recording is a still picture then
		if (!isEnabled() || !deathClip.get() || recorder == null || mc.getWindow().isMinimized()) return;
		// the moment after a death can be lost with everything else the game had to do when a connection ends
		if (death != null && at - death.at < LOST) {
			clip.death = at;
			return;
		}
		while (!clips.isEmpty() && at - clips.peek() > HOUR) clips.poll();
		if (clips.size() >= DEATHS_AN_HOUR) return;
		clips.add(at);
		clip = new Clip();
		clip.death = at;
		death = new Death(at, recorder, told, clip);
		CompletableFuture.delayedExecutor(AFTER_DEATH, TimeUnit.MILLISECONDS, mc).execute(this::saveDeath);
	}

	/** The clip that this death is on or will be on; null if there won't be one. */
	public Clip clip(long death) {
		return clip != null && clip.death == death ? clip : null;
	}

	private void saveDeath() {
		if (death == null) return;
		String name = LocalDateTime.ofInstant(Instant.ofEpochMilli(death.at), ZoneId.systemDefault()).format(DEATH_NAME);
		save(death.recorder, name, deathLength.intValue(), System.currentTimeMillis(), death);
		death = null;
	}

	private void save(ReplayRecorder from, String name, int seconds, long end, Death of) {
		saves.execute(() -> {
			try {
				Path out = from.save(FOLDER, name, seconds, end);
				AetherClient.LOG.info("Replay: saved {}", out);
				if (of != null) of.clip.file = out;
				if (of != null && of.told) Journal.add("replay", "file", out, "death", of.at);
				mc.execute(() -> dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.CAPTURE, L.tr("aether.instant_replay.saved", "Replay saved: %s", out.getFileName())));
			} catch (IOException e) {
				AetherClient.LOG.warn("Replay: not saved: {}", e.getMessage());
				mc.execute(() -> dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.CAPTURE, L.tr("aether.instant_replay.not_saved", "Replay not saved: %s", e.getMessage())));
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			} finally {
				if (of == null) saving = false;
			}
		});
	}
}
