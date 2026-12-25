package dev.aether.util;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import dev.aether.AetherClient;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The last minutes of the game kept on disk, ready to be saved: frames are read back from the video card without
 * waiting for it (the copy finishes a frame or two later), and a writer thread hands ffmpeg exactly fps frames a
 * second, repeating the last one when the game draws fewer. ffmpeg encodes on the video card where it can and writes
 * two-second pieces into a ring of files, overwriting the oldest; saving glues the newest ones into an mp4.
 *
 * The game's sound goes to ffmpeg over a local socket. The writer cuts exactly a frame's worth of sound (800 samples at
 * 60 fps) with every frame, so picture and sound can't drift apart however the game runs, and a thread of its own sends
 * those slices: ffmpeg reads the start of the picture before it connects for the sound, so one thread for both would
 * wait on itself.
 */
public final class ReplayRecorder {
	private static final int SEGMENT_SECONDS = 2;
	private static final String FOLDER = "aether-replay-";
	private static final Pattern LEFT = Pattern.compile(FOLDER + "(\\d{1,10})(?:-save\\d+)?");
	/** Frames on their way: read back, waiting for the writer, being written, one spare. */
	private static final int FRAMES = 4;

	private final Path ffmpeg;
	private final Path ring;
	private final int width, height, fps;
	private final Process process;
	private final OutputStream input;
	private final Thread writer;
	private final GameAudio audio;
	private final ServerSocket soundSocket;
	private final java.util.concurrent.LinkedBlockingQueue<byte[]> slices = new java.util.concurrent.LinkedBlockingQueue<>(600);
	private Thread soundSender;
	private final ArrayBlockingQueue<byte[]> free = new ArrayBlockingQueue<>(FRAMES);
	private final AtomicReference<byte[]> latest = new AtomicReference<>();
	private final GpuBuffer[] buffers = new GpuBuffer[2];
	private final boolean[] busy = new boolean[2];
	private long lastCapture;
	private volatile boolean running = true;

	private ReplayRecorder(Path ffmpeg, Path ring, int width, int height, int fps, Process process, GameAudio audio, ServerSocket soundSocket) {
		this.audio = audio;
		this.soundSocket = soundSocket;
		this.ffmpeg = ffmpeg;
		this.ring = ring;
		this.width = width;
		this.height = height;
		this.fps = fps;
		this.process = process;
		this.input = new BufferedOutputStream(process.getOutputStream(), 1 << 20);
		for (int i = 0; i < FRAMES; i++) free.add(new byte[width * height * 4]);
		if (soundSocket != null) {
			soundSender = new Thread(this::sendSound, "Aether replay sound sender");
			soundSender.setDaemon(true);
			soundSender.start();
		}
		writer = new Thread(this::write, "Aether replay writer");
		writer.setDaemon(true);
		writer.start();
	}

	/** Starts ffmpeg with an empty ring; seconds is how much the ring keeps; with sound, the game's sound goes in too. */
	public static ReplayRecorder start(Path ffmpeg, Encoder encoder, Path ring, int width, int height, int fps, int seconds, int quality, boolean sound) throws IOException {
		clear(ring);
		Files.createDirectories(ring);
		int pieces = seconds / SEGMENT_SECONDS + 2;
		GameAudio audio = sound ? GameAudio.start() : null;
		ServerSocket soundSocket = audio == null ? null : new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
		List<String> command = new ArrayList<>(List.of(ffmpeg.toString(), "-hide_banner", "-loglevel", "error",
				"-f", "rawvideo", "-pix_fmt", "rgba", "-video_size", width + "x" + height, "-framerate", String.valueOf(fps), "-i", "-"));
		if (soundSocket != null) {
			command.addAll(List.of("-f", "s16le", "-ar", String.valueOf(GameAudio.RATE), "-ac", "2",
					"-i", "tcp://127.0.0.1:" + soundSocket.getLocalPort(), "-map", "0:v", "-map", "1:a", "-c:a", "aac", "-b:a", "160k"));
		}
		command.addAll(encoder.args(quality, fps * SEGMENT_SECONDS));
		command.addAll(List.of("-force_key_frames", "expr:gte(t,n_forced*" + SEGMENT_SECONDS + ")",
				"-f", "segment", "-segment_time", String.valueOf(SEGMENT_SECONDS), "-segment_wrap", String.valueOf(pieces),
				"-reset_timestamps", "1", "-segment_format", "mpegts", ring.resolve("piece%03d.ts").toString()));
		Process process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ring.resolve("ffmpeg.log").toFile()).start();
		AetherClient.LOG.info("Replay: recording {}x{} at {} fps with {}, {} s kept, {}", width, height, fps, encoder.name, seconds, audio != null ? "with sound" : "no sound");
		return new ReplayRecorder(ffmpeg, ring, width, height, fps, process, audio, soundSocket);
	}

	public boolean fits(RenderTarget target) {
		return target.width == width && target.height == height;
	}

	public boolean alive() {
		return running && process.isAlive();
	}

	/** Called once a frame on the render thread, after the frame is drawn: starts copying it if one is due. */
	public void offer(RenderTarget target) {
		long now = System.nanoTime();
		if (now - lastCapture < 1_000_000_000L / fps - 2_000_000L) return;
		GpuTexture color = target.getColorTexture();
		if (color == null || color.getFormat().pixelSize() != 4) return;
		int slot = busy[0] ? busy[1] ? -1 : 1 : 0;
		if (slot < 0) return;
		lastCapture = now;
		if (buffers[slot] == null) buffers[slot] = RenderSystem.getDevice().createBuffer(() -> "Aether replay frame", GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_MAP_READ, (long) width * height * 4);
		busy[slot] = true;
		GpuBuffer buffer = buffers[slot];
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		encoder.copyTextureToBuffer(color, buffer, 0, () -> {
			busy[slot] = false;
			if (!running) return;
			byte[] frame = free.poll();
			if (frame == null) return;
			try (GpuBuffer.MappedView view = encoder.mapBuffer(buffer, true, false)) {
				flip(view.data(), frame);
			}
			byte[] old = latest.getAndSet(frame);
			if (old != null) free.offer(old);
		}, 0);
	}

	/** The picture comes bottom row first. */
	private void flip(ByteBuffer data, byte[] frame) {
		int row = width * 4;
		for (int y = 0; y < height; y++) data.get((height - 1 - y) * row, frame, y * row, row);
	}

	private void write() {
		long step = 1_000_000_000L / fps, next = System.nanoTime();
		byte[] current = null;
		int sliceBytes = GameAudio.RATE / fps * GameAudio.BYTES_PER_FRAME;
		try {
			while (running) {
				byte[] fresh = latest.getAndSet(null);
				if (fresh != null) {
					if (current != null) free.offer(current);
					current = fresh;
				}
				// the same picture again when the game drew no new one: the video keeps real time
				if (current != null) {
					input.write(current);
					if (audio != null) {
						byte[] slice = new byte[sliceBytes];
						audio.read(slice);
						slices.offer(slice);
					}
				}
				next += step;
				long wait = next - System.nanoTime();
				if (wait > 0) TimeUnit.NANOSECONDS.sleep(wait);
				else if (wait < -step * 10) next = System.nanoTime();
			}
		} catch (IOException e) {
			AetherClient.LOG.warn("Replay: ffmpeg stopped taking frames: {}", e.toString());
			running = false;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private void sendSound() {
		try {
			soundSocket.setSoTimeout(10_000);
			try (Socket connection = soundSocket.accept(); OutputStream out = new BufferedOutputStream(connection.getOutputStream(), 1 << 16)) {
				while (running) {
					byte[] slice = slices.poll(100, TimeUnit.MILLISECONDS);
					if (slice == null) continue;
					out.write(slice);
					if (slices.isEmpty()) out.flush();
				}
			}
		} catch (IOException e) {
			if (running) AetherClient.LOG.warn("Replay: ffmpeg stopped taking sound: {}", e.toString());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	/**
	 * Glues the pieces covering about seconds before the moment end into an mp4. The moment can have passed a while ago
	 * (another replay was being saved), as long as the ring still holds it. Runs ffmpeg, so call it off the render thread.
	 */
	public Path save(Path folder, String name, int seconds, long end) throws IOException, InterruptedException {
		if (alive()) input.flush();
		// the newest piece is still being written; waiting for the next one to start leaves it whole, so the save takes in
		// up to two seconds after the key as well, and nothing ends on a broken frame
		List<Path> pieces = pieces();
		if (pieces.isEmpty()) throw new IOException("nothing recorded yet");
		Path writing = pieces.stream().filter(p -> p.toFile().lastModified() >= end).findFirst().orElse(pieces.get(pieces.size() - 1));
		long until = System.currentTimeMillis() + (SEGMENT_SECONDS + 2) * 1000L;
		while (System.currentTimeMillis() < until && pieces.get(pieces.size() - 1).equals(writing) && alive()) {
			Thread.sleep(100);
			pieces = pieces();
		}
		// stopped in the meantime: the last piece is whole once ffmpeg has gone
		if (!running) process.waitFor(3, TimeUnit.SECONDS);
		pieces = pieces.subList(0, pieces.indexOf(writing) + 1);
		int keep = Math.min(pieces.size(), seconds / SEGMENT_SECONDS + 1);
		pieces = pieces.subList(pieces.size() - keep, pieces.size());
		// the pieces are copied first: ffmpeg goes on overwriting the oldest one while this one reads
		Path stage = Files.createTempDirectory(ring.getParent(), ring.getFileName() + "-save");
		StringBuilder list = new StringBuilder();
		for (int i = 0; i < pieces.size(); i++) {
			Path copy = stage.resolve(i + ".ts");
			Files.copy(pieces.get(i), copy);
			list.append("file '").append(copy.toString().replace("\\", "/")).append("'\n");
		}
		Path listFile = stage.resolve("list.txt");
		Files.writeString(listFile, list, StandardCharsets.UTF_8);
		Files.createDirectories(folder);
		Path out = reserve(folder, name);
		Process glue = new ProcessBuilder(ffmpeg.toString(), "-hide_banner", "-loglevel", "error", "-y", "-f", "concat", "-safe", "0",
				"-i", listFile.toString(), "-c", "copy", "-bsf:a", "aac_adtstoasc", "-movflags", "+faststart", out.toString())
				.redirectErrorStream(true).redirectOutput(stage.resolve("glue.log").toFile()).start();
		boolean done = glue.waitFor(60, TimeUnit.SECONDS);
		String log = Files.exists(stage.resolve("glue.log")) ? Files.readString(stage.resolve("glue.log")).trim() : "";
		clear(stage);
		if (done && glue.exitValue() == 0 && Files.size(out) > 0) return out;
		if (!done) glue.destroyForcibly().waitFor();
		Files.deleteIfExists(out);
		throw new IOException(done ? "ffmpeg failed to save: " + log : "ffmpeg took too long to save");
	}

	/** An empty file under a name nobody has: two games side by side can save in the same second. */
	private static Path reserve(Path folder, String name) throws IOException {
		for (int copy = 1; ; copy++) {
			try {
				return Files.createFile(folder.resolve(name + (copy == 1 ? "" : " " + copy) + ".mp4"));
			} catch (FileAlreadyExistsException taken) {
				// the next number
			}
		}
	}

	/** Removes what was recorded, once nothing is to be saved from it any more. */
	public void clear() {
		clear(ring);
	}

	private List<Path> pieces() throws IOException {
		try (Stream<Path> files = Files.list(ring)) {
			return files.filter(p -> p.getFileName().toString().endsWith(".ts")).sorted(Comparator.comparingLong(p -> p.toFile().lastModified())).toList();
		}
	}

	public void stop() {
		running = false;
		writer.interrupt();
		if (audio != null) audio.stop();
		if (soundSender != null) soundSender.interrupt();
		if (soundSocket != null) {
			try {
				soundSocket.close();
			} catch (IOException ignored) {
				// the socket only ever served this recording
			}
		}
		try {
			input.close();
		} catch (IOException ignored) {
			// ffmpeg is going away either way
		}
		try {
			if (!process.waitFor(3, TimeUnit.SECONDS)) process.destroyForcibly();
		} catch (InterruptedException e) {
			process.destroyForcibly();
			Thread.currentThread().interrupt();
		}
		RenderSystem.queueFencedTask(() -> {
			for (GpuBuffer buffer : buffers) if (buffer != null) buffer.close();
		});
	}

	/** Where this game records: a temp folder named after its process, so what a killed game leaves can be told apart. */
	public static Path ring() {
		return Path.of(System.getProperty("java.io.tmpdir"), FOLDER + ProcessHandle.current().pid());
	}

	/** Removes the recordings of games that were killed or crashed and couldn't do it themselves: gigabytes otherwise. */
	public static void sweep() {
		try (Stream<Path> files = Files.list(ring().getParent())) {
			for (Path left : files.toList()) {
				Matcher name = LEFT.matcher(left.getFileName().toString());
				if (name.matches() && !recording(Long.parseLong(name.group(1)))) clear(left);
			}
		} catch (IOException e) {
			AetherClient.LOG.warn("Replay: couldn't look for old recordings: {}", e.toString());
		}
	}

	/** Whether the process is still a game; Windows hands the numbers of ended processes to new ones. */
	private static boolean recording(long pid) {
		return ProcessHandle.of(pid).filter(ProcessHandle::isAlive).map(p -> p.info().command().map(c -> c.toLowerCase(Locale.ROOT).contains("java")).orElse(true)).orElse(false);
	}

	public static void clear(Path folder) {
		if (!Files.exists(folder)) return;
		try (Stream<Path> files = Files.walk(folder)) {
			files.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
		} catch (IOException e) {
			AetherClient.LOG.warn("Replay: couldn't clear {}: {}", folder, e.toString());
		}
	}

	/** ffmpeg's video encoders, the video card's first. */
	public enum Encoder {
		NVIDIA("h264_nvenc"), AMD("h264_amf"), INTEL("h264_qsv"), PROCESSOR("libx264");

		public final String name;

		Encoder(String name) {
			this.name = name;
		}

		/** quality 0 (small files) to 2 (best). */
		List<String> args(int quality, int keyframes) {
			int q = new int[]{28, 23, 19}[quality];
			return switch (this) {
				case NVIDIA -> List.of("-c:v", name, "-preset", "p4", "-tune", "hq", "-rc", "vbr", "-cq", String.valueOf(q), "-b:v", "0", "-g", String.valueOf(keyframes), "-forced-idr", "1");
				case AMD -> List.of("-c:v", name, "-quality", "balanced", "-rc", "cqp", "-qp_i", String.valueOf(q), "-qp_p", String.valueOf(q + 2), "-g", String.valueOf(keyframes));
				case INTEL -> List.of("-c:v", name, "-preset", "medium", "-global_quality", String.valueOf(q), "-g", String.valueOf(keyframes));
				case PROCESSOR -> List.of("-c:v", name, "-preset", "veryfast", "-crf", String.valueOf(q), "-pix_fmt", "yuv420p", "-g", String.valueOf(keyframes));
			};
		}

		/** The first encoder that works on this computer; a second of black video tells. */
		public static Encoder detect(Path ffmpeg) {
			for (Encoder encoder : values()) {
				try {
					Process test = new ProcessBuilder(ffmpeg.toString(), "-hide_banner", "-loglevel", "error", "-f", "lavfi", "-i", "color=s=640x360:d=0.5", "-c:v", encoder.name, "-f", "null", "-")
							.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
					if (test.waitFor(15, TimeUnit.SECONDS) && test.exitValue() == 0) return encoder;
					test.destroyForcibly();
				} catch (IOException e) {
					return null;
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					return null;
				}
			}
			return null;
		}
	}
}
