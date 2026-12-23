package dev.aether.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.locks.LockSupport;

/** Saves a file by writing it aside and swapping it in, so a game that dies halfway leaves the old one whole. */
public final class SafeFile {
	private SafeFile() {}

	public static void write(Path file, String text) throws IOException {
		Files.createDirectories(file.getParent());
		Path aside = file.resolveSibling(file.getFileName() + ".tmp");
		Files.writeString(aside, text, StandardCharsets.UTF_8);
		for (int attempt = 1; ; attempt++) {
			try {
				// in one step: a plain replace deletes the old file first, and a failure in between would lose both
				Files.move(aside, file, StandardCopyOption.ATOMIC_MOVE);
				return;
			} catch (FileSystemException e) {
				// an antivirus or the indexer looking at the file lets go of it in a moment
				if (attempt == 5) {
					Files.deleteIfExists(aside);
					throw e;
				}
				LockSupport.parkNanos(20_000_000L);
			}
		}
	}
}
