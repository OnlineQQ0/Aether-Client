package dev.aether.util;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.Crypt32Util;
import com.sun.jna.platform.win32.Win32Exception;
import com.sun.jna.platform.win32.WinCrypt;
import com.sun.jna.platform.win32.WinReg;
import dev.aether.AetherClient;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.util.Util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

/**
 * Server passwords (the /login of servers that check accounts themselves), kept encrypted by Windows (DPAPI) for the
 * current Windows user. The key is mixed with this computer's id and with the server and nick each password is for, so
 * the file is useless on another computer, under another account, or with its entries swapped around; a file written
 * on another computer is not even tried. What stays possible: a program running as this same Windows user can ask
 * Windows to decrypt it too, as it can for the browser's saved passwords.
 */
public final class LoginVault {
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("aether").resolve("logins.json");

	public record Login(String server, String nick, String command, byte[] sealed) {
	}

	private static final List<Login> LOGINS = new ArrayList<>();
	private static String machine;
	private static boolean loaded;

	private LoginVault() {
	}

	public static boolean available() {
		return Util.getPlatform() == Util.OS.WINDOWS && machine() != null;
	}

	public static synchronized List<Login> all() {
		load();
		return List.copyOf(LOGINS);
	}

	public static synchronized Login find(String server, String nick) {
		load();
		for (Login login : LOGINS) if (login.server.equals(server) && login.nick.equalsIgnoreCase(nick)) return login;
		return null;
	}

	/** The password, or null when Windows won't open it (another user, a reinstalled system). */
	public static String open(Login login) {
		try {
			byte[] plain = Crypt32Util.cryptUnprotectData(login.sealed, entropy(login.server, login.nick), WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, null);
			return new String(plain, StandardCharsets.UTF_8);
		} catch (Win32Exception e) {
			AetherClient.LOG.warn("Saved password for {} on {} can't be opened: {}", login.nick, login.server, e.getMessage());
			return null;
		}
	}

	public static synchronized void put(String server, String nick, String command, String password) {
		load();
		byte[] sealed = Crypt32Util.cryptProtectData(password.getBytes(StandardCharsets.UTF_8), entropy(server, nick), WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, "Aether", null);
		LOGINS.removeIf(login -> login.server.equals(server) && login.nick.equalsIgnoreCase(nick));
		LOGINS.add(new Login(server, nick, command, sealed));
		save();
	}

	public static synchronized void remove(Login login) {
		load();
		LOGINS.removeIf(saved -> saved.server.equals(login.server) && saved.nick.equalsIgnoreCase(login.nick));
		save();
	}

	private static byte[] entropy(String server, String nick) {
		return ("aether-login\n" + machine() + "\n" + server + "\n" + nick.toLowerCase(java.util.Locale.ROOT)).getBytes(StandardCharsets.UTF_8);
	}

	/** This Windows installation's id; it changes when Windows is reinstalled, as the DPAPI keys do. */
	private static String machine() {
		if (machine != null) return machine;
		if (Util.getPlatform() != Util.OS.WINDOWS) return null;
		try {
			machine = Advapi32Util.registryGetStringValue(WinReg.HKEY_LOCAL_MACHINE, "SOFTWARE\\Microsoft\\Cryptography", "MachineGuid");
		} catch (Win32Exception e) {
			AetherClient.LOG.warn("No machine id, saved passwords are off: {}", e.getMessage());
		}
		return machine;
	}

	private static String machineHash() {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(("aether\n" + machine()).getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	private static void load() {
		if (loaded) return;
		loaded = true;
		if (!available() || !Files.exists(FILE)) return;
		try {
			JsonObject root = JsonParser.parseString(Files.readString(FILE, StandardCharsets.UTF_8)).getAsJsonObject();
			if (!machineHash().equals(root.has("machine") ? root.get("machine").getAsString() : "")) {
				AetherClient.LOG.warn("Saved passwords were written on another computer, not used");
				return;
			}
			for (var element : root.getAsJsonArray("logins")) {
				JsonObject entry = element.getAsJsonObject();
				LOGINS.add(new Login(entry.get("server").getAsString(), entry.get("nick").getAsString(), entry.get("command").getAsString(), Base64.getDecoder().decode(entry.get("sealed").getAsString())));
			}
		} catch (IOException | JsonParseException | IllegalStateException | IllegalArgumentException | NullPointerException e) {
			AetherClient.LOG.warn("Unreadable {}: {}", FILE, e.toString());
		}
	}

	private static void save() {
		JsonObject root = new JsonObject();
		root.addProperty("machine", machineHash());
		JsonArray logins = new JsonArray();
		for (Login login : LOGINS) {
			JsonObject entry = new JsonObject();
			entry.addProperty("server", login.server);
			entry.addProperty("nick", login.nick);
			entry.addProperty("command", login.command);
			entry.addProperty("sealed", Base64.getEncoder().encodeToString(login.sealed));
			logins.add(entry);
		}
		root.add("logins", logins);
		try {
			Files.createDirectories(FILE.getParent());
			Files.writeString(FILE, root.toString(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			AetherClient.LOG.warn("Couldn't write {}: {}", FILE, e.toString());
		}
	}
}
