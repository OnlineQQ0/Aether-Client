package dev.aether.launcher;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** Prism Launcher does the sign-in and the actual game start; we only manage our instance inside it. */
public final class Prism {
	private Prism() {
	}

	static Path dataDir() {
		return Path.of(System.getenv("APPDATA"), "PrismLauncher");
	}

	static Path instancesDir() {
		return dataDir().resolve("instances");
	}

	static Path exe() {
		Path p = Path.of(System.getenv("LOCALAPPDATA"), "Programs", "PrismLauncher", "prismlauncher.exe");
		return Files.isRegularFile(p) ? p : null;
	}

	static boolean available() {
		return exe() != null && Files.isDirectory(dataDir());
	}

	/** Folder names of the user's other instances (ours excluded). */
	static List<String> instances() {
		List<String> out = new ArrayList<>();
		try (Stream<Path> s = Files.list(instancesDir())) {
			s.filter(p -> Files.isRegularFile(p.resolve("instance.cfg")) && !p.getFileName().toString().startsWith("Aether-"))
					.forEach(p -> out.add(p.getFileName().toString()));
		} catch (IOException ignored) {
		}
		out.sort(String.CASE_INSENSITIVE_ORDER);
		return out;
	}

	/** The game folder inside an instance. */
	static Path gameDir(String instance) {
		Path root = instancesDir().resolve(instance);
		Path dot = root.resolve(".minecraft");
		return Files.isDirectory(dot) ? dot : root.resolve("minecraft");
	}

	static void launch(String instance, String account) throws IOException {
		List<String> cmd = new ArrayList<>(List.of(exe().toString(), "--launch", instance));
		if (account != null) cmd.addAll(List.of("--profile", account));
		new ProcessBuilder(cmd).start();
	}

	/** Nicknames of the accounts added in Prism, the active one first. Only the names are read. */
	static List<String> accounts() {
		List<String> out = new ArrayList<>();
		try {
			var root = com.google.gson.JsonParser.parseString(Files.readString(dataDir().resolve("accounts.json"))).getAsJsonObject();
			for (var e : root.getAsJsonArray("accounts")) {
				var a = e.getAsJsonObject();
				if (!a.has("profile") || !a.getAsJsonObject("profile").has("name")) continue;
				String name = a.getAsJsonObject("profile").get("name").getAsString();
				if (a.has("active") && a.get("active").getAsBoolean()) out.add(0, name);
				else out.add(name);
			}
		} catch (Exception ignored) {
		}
		return out;
	}

	/** Makes a running Prism re-read its instances (it watches the folder for changes). */
	static void nudge() {
		try {
			Path p = Files.createTempDirectory(instancesDir(), ".aether-refresh");
			Files.delete(p);
		} catch (IOException ignored) {
		}
	}
}
