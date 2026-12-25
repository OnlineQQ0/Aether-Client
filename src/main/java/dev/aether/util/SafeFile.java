package dev.aether.util;

import dev.aether.AetherClient;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Supplier;

/**
 * Saves a file by writing it aside and swapping it in, so a game that dies halfway leaves the old one whole.
 * {@link #later} does it on a thread of its own: a disk that is busy or an antivirus that looks at the file must not
 * hold up a frame.
 */
public final class SafeFile {
	/** What is on its way to the disk; the newest text of a file replaces one that hasn't been written yet. */
	private static final Map<Path, Supplier<String>> WAITING = new ConcurrentHashMap<>();
	private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(task -> {
		Thread thread = new Thread(task, "Aether files");
		thread.setDaemon(true);
		return thread;
	});

	private SafeFile() {
	}

	/** Saves soon, on the writer thread. The text is made there too, so it must not read anything the game changes. */
	public static void later(Path file, Supplier<String> text) {
		if (WAITING.put(file, text) == null) WRITER.execute(() -> writeWaiting(file));
	}

	/** Adds a line to the end of a file, on the writer thread; lines land in the order they were given. */
	public static void append(Path file, String line) {
		WRITER.execute(() -> {
			try {
				Files.createDirectories(file.getParent());
				// as bytes: half of an emoji in a server's text is replaced here, writeString would refuse the whole line
				byte[] bytes = (line + "\n").getBytes(StandardCharsets.UTF_8);
				patiently(() -> Files.write(file, bytes, StandardOpenOption.CREATE, StandardOpenOption.APPEND));
			} catch (IOException e) {
				AetherClient.LOG.error("Could not add to {}", file, e);
			}
		});
	}

	private static void writeWaiting(Path file) {
		Supplier<String> text;
		// a newer text can arrive while this one is being written: it goes out right after
		while ((text = WAITING.get(file)) != null) {
			try {
				write(file, text.get());
			} catch (IOException | RuntimeException e) {
				AetherClient.LOG.error("Could not write {}", file, e);
			}
			if (WAITING.remove(file, text)) return;
		}
	}

	public static boolean exists(Path file) {
		return WAITING.containsKey(file) || Files.exists(file);
	}

	/** The file's text as it will be once everything waiting is written, or null when there is no such file. */
	public static String read(Path file) throws IOException {
		Supplier<String> waiting = WAITING.get(file);
		if (waiting != null) return waiting.get();
		return Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : null;
	}

	/** Keeps a copy of a file that couldn't be read, next to it: the next save would be the end of what is in it. */
	public static void setAside(Path file) {
		WRITER.execute(() -> {
			try {
				patiently(() -> Files.copy(file, file.resolveSibling(file.getFileName() + ".unreadable"), StandardCopyOption.REPLACE_EXISTING));
			} catch (IOException e) {
				AetherClient.LOG.error("Could not keep a copy of {}", file, e);
			}
		});
	}

	/** Deletes a file, along with a text for it that is still waiting. */
	public static void delete(Path file) {
		WAITING.remove(file);
		WRITER.execute(() -> {
			// written again since: then it is wanted after all
			if (WAITING.containsKey(file)) return;
			try {
				Files.deleteIfExists(file);
			} catch (IOException e) {
				AetherClient.LOG.warn("Could not delete {}: {}", file, e.toString());
			}
		});
	}

	/** Waits until everything is on the disk; called when the game closes. */
	public static void flush() {
		try {
			WRITER.submit(() -> {
			}).get(10, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (ExecutionException | TimeoutException e) {
			AetherClient.LOG.error("Files are still not written", e);
		}
	}

	public static void write(Path file, String text) throws IOException {
		Files.createDirectories(file.getParent());
		Path aside = file.resolveSibling(file.getFileName() + ".tmp");
		// as bytes, like in append: one broken letter must not keep the whole file from being saved
		Files.write(aside, text.getBytes(StandardCharsets.UTF_8));
		swapIn(aside, file);
	}

	/** Puts a finished file in the place of another one. */
	public static void swapIn(Path aside, Path file) throws IOException {
		try {
			// in one step: a plain replace deletes the old file first, and a failure in between would lose both
			patiently(() -> Files.move(aside, file, StandardCopyOption.ATOMIC_MOVE));
		} catch (IOException e) {
			Files.deleteIfExists(aside);
			throw e;
		}
	}

	private interface Step {
		void run() throws IOException;
	}

	/** Tries again for a moment: an antivirus or the indexer looking at a file soon lets go of it. */
	private static void patiently(Step step) throws IOException {
		for (int attempt = 1; ; attempt++) {
			try {
				step.run();
				return;
			} catch (FileSystemException e) {
				if (attempt == 5) throw e;
				LockSupport.parkNanos(20_000_000L);
			}
		}
	}
}
