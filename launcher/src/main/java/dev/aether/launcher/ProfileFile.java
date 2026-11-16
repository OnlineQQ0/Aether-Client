package dev.aether.launcher;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * A profile as one file, to hand to a friend or take to another computer: the list of mods (the ones Modrinth knows go
 * in as links, the rest as files), the settings, resource and shader packs, and the server list. Worlds stay out: they
 * are large, and they are the player's own. The client itself is never packed: the launcher puts its own copy in.
 */
final class ProfileFile {
	static final String SUFFIX = ".aether-profile.zip";
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final String[] DIRS = {"config", "resourcepacks", "shaderpacks"};
	private static final String[] FILES = {"options.txt", "servers.dat", "optionsshaders.txt"};

	/** What came out of a file: the new profile's name and the settings it carried. */
	record Imported(String name, Map<String, String> settings) {
	}

	private ProfileFile() {
	}

	static void export(Installer in, String name, Map<String, String> settings, Path target, Consumer<String> progress) throws Exception {
		List<Path> jars = new ArrayList<>();
		for (Installer.Mod m : in.list()) if (!m.isAether()) jars.add(m.file());
		progress.accept("Ищу моды на Modrinth");
		Map<Path, String[]> links = Modrinth.links(jars);
		JsonObject manifest = new JsonObject();
		manifest.addProperty("name", name);
		manifest.addProperty("minecraft", "1.21.11");
		JsonArray mods = new JsonArray();
		JsonObject set = new JsonObject();
		settings.forEach(set::addProperty);
		manifest.add("settings", set);
		try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(target))) {
			for (Path jar : jars) {
				String file = jar.getFileName().toString();
				JsonObject mod = new JsonObject();
				mod.addProperty("file", file);
				String[] link = links.get(jar);
				if (link != null) {
					mod.addProperty("url", link[0]);
					mod.addProperty("sha1", link[1]);
				} else {
					progress.accept("Кладу в файл " + file);
					put(zip, "files/mods/" + file, jar);
				}
				mods.add(mod);
			}
			manifest.add("mods", mods);
			for (String dir : DIRS) {
				Path from = in.game().resolve(dir);
				if (!Files.isDirectory(from)) continue;
				progress.accept("Кладу в файл " + dir);
				try (Stream<Path> s = Files.walk(from)) {
					for (Path p : (Iterable<Path>) s::iterator) {
						if (Files.isRegularFile(p)) put(zip, "files/" + dir + "/" + from.relativize(p).toString().replace('\\', '/'), p);
					}
				}
			}
			for (String f : FILES) {
				Path p = in.game().resolve(f);
				if (Files.isRegularFile(p)) put(zip, "files/" + f, p);
			}
			zip.putNextEntry(new ZipEntry("manifest.json"));
			zip.write(GSON.toJson(manifest).getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();
		}
	}

	private static void put(ZipOutputStream zip, String name, Path file) throws IOException {
		zip.putNextEntry(new ZipEntry(name));
		Files.copy(file, zip);
		zip.closeEntry();
	}

	/** Unpacks a profile file into a new profile next to the others; mods given as links are downloaded and checked. */
	static Imported importFrom(Path source, List<String> taken, Consumer<String> progress) throws Exception {
		Path stage = Installer.home().resolve("instances-import");
		Installer.deleteTree(stage);
		Files.createDirectories(stage);
		JsonObject manifest = null;
		try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(source))) {
			for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
				if (e.isDirectory()) continue;
				if (e.getName().equals("manifest.json")) {
					manifest = JsonParser.parseString(new String(zip.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
					continue;
				}
				if (!e.getName().startsWith("files/")) continue;
				Path out = stage.resolve(e.getName().substring("files/".length())).normalize();
				// a name like ../../x would write outside the profile
				if (!out.startsWith(stage)) throw new IOException("В файле профиля неправильный путь: " + e.getName());
				Files.createDirectories(out.getParent());
				try (OutputStream o = Files.newOutputStream(out)) {
					zip.transferTo(o);
				}
			}
		}
		if (manifest == null) throw new IOException("Это не файл профиля Aether: в нём нет manifest.json");
		Files.createDirectories(stage.resolve("mods"));
		var mods = manifest.getAsJsonArray("mods");
		int i = 0;
		for (var el : mods) {
			JsonObject m = el.getAsJsonObject();
			i++;
			if (!m.has("url")) continue;
			String file = Path.of(m.get("file").getAsString()).getFileName().toString();
			progress.accept("Скачиваю моды: " + i + " из " + mods.size());
			byte[] data = Modrinth.bytes(m.get("url").getAsString());
			if (!Modrinth.sha1(data).equalsIgnoreCase(m.get("sha1").getAsString())) throw new IOException("Скачанный " + file + " не совпал с ожидаемым");
			Files.write(stage.resolve("mods").resolve(file), data);
		}
		String base = manifest.has("name") ? manifest.get("name").getAsString().replaceAll("[\\\\/:*?\"<>|]", "").trim() : "";
		if (base.isEmpty()) base = "Импорт";
		String name = base;
		for (int n = 2; taken.contains(name) || name.equals("Основной"); n++) name = base + " " + n;
		Path target = Installer.home().resolve("instances").resolve(name);
		Files.createDirectories(target.getParent());
		Files.move(stage, target);
		Map<String, String> settings = new java.util.LinkedHashMap<>();
		if (manifest.has("settings")) manifest.getAsJsonObject("settings").entrySet().forEach(e -> settings.put(e.getKey(), e.getValue().getAsString()));
		return new Imported(name, settings);
	}

	static boolean looksLikeOne(InputStream in) {
		return in != null;
	}
}
