package dev.aether.util;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import dev.aether.AetherClient;
import dev.aether.module.ModuleManager;
import dev.aether.ui.AetherTitleScreen;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.ProgressScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.ServerReconfigScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Answers the launcher about the running game. A file {@code aether-ask} in the game folder with the words "status" and
 * "shot" is the question; the answers are {@code config/aether/answer/status.json} and {@code shot.png}. "leave 900" takes
 * the player off the server for so many seconds (0: until told otherwise), "leave 900 after" waits for the end of a fight,
 * "back" ends such an absence, "go ГРИФ #16" or "go 16" takes them to another mode of the server, and "places" asks which
 * there are; what came of it is told in {@code done.json}. A game that
 * saves power (eco mode, a minimized window) draws in full for the few moments a picture takes and goes back to resting.
 */
public final class Answers {
	private static final Path FOLDER = FabricLoader.getInstance().getConfigDir().resolve("aether").resolve("answer");
	private static final String QUESTION = "aether-ask";
	/** A game that was resting has chunks to build first: at least this long, at most that long. */
	private static final long SETTLE = 700, GIVE_UP = 3_000;
	private static final int STEADY_FRAMES = 5;

	private static volatile boolean reading;
	/** When a picture was asked for, 0 when none is wanted. */
	private static long pictureAsked;
	private static boolean resting;
	private static int steadyFrames;

	private Answers() {
	}

	/** Once a second, together with the eco flag. */
	static void tick(Minecraft mc) {
		Path question = mc.gameDirectory.toPath().resolve(QUESTION);
		if (reading || !Files.exists(question)) return;
		reading = true;
		Util.ioPool().execute(() -> read(mc, question));
	}

	private static void read(Minecraft mc, Path question) {
		try {
			List<String> words = Files.readAllLines(question);
			// just created and not written yet: it is there a second later
			if (words.stream().allMatch(String::isBlank)) return;
			Files.delete(question);
			mc.execute(() -> answer(mc, words.stream().map(String::trim).toList()));
		} catch (IOException e) {
			AetherClient.LOG.warn("Could not read {}: {}", question, e.toString());
		} finally {
			reading = false;
		}
	}

	private static void answer(Minecraft mc, List<String> words) {
		if (words.contains("status")) {
			JsonObject status = status(mc);
			SafeFile.later(FOLDER.resolve("status.json"), status::toString);
		}
		for (String word : words) {
			JsonObject done = word.equals("places") ? places(mc) : carryOut(word);
			if (done != null) SafeFile.later(FOLDER.resolve("done.json"), done::toString);
		}
		if (!words.contains("shot") || pictureAsked != 0) return;
		pictureAsked = Util.getMillis();
		resting = EcoMode.active() || mc.getWindow().isMinimized() || mc.getWindow().isIconified();
		steadyFrames = 0;
	}

	/** Null for a word that is no order. */
	private static JsonObject carryOut(String word) {
		var reconnect = ModuleManager.AUTO_RECONNECT;
		String[] order = word.split(" ");
		String result = switch (order[0]) {
			case "back" -> reconnect.comeBack() ? "back" : "nowhere";
			case "go" -> reconnect.go(word.substring(2).trim());
			case "leave" -> order.length > 1 && order[1].matches("\\d{1,6}") ? reconnect.leave(Math.min(Long.parseLong(order[1]), 24 * 3600), order.length > 2) : null;
			default -> null;
		};
		if (result == null) return null;
		JsonObject done = new JsonObject();
		done.addProperty("result", result);
		return done;
	}

	/** Where one could go on this server. */
	private static JsonObject places(Minecraft mc) {
		JsonObject said = new JsonObject();
		var server = mc.player == null ? null : ModuleManager.AUTO_RECONNECT.server();
		said.addProperty("result", server == null ? "nowhere" : "places");
		if (server == null) return said;
		JsonArray names = new JsonArray();
		ModuleManager.SERVER_SHORTCUTS.places(server.ip).forEach(names::add);
		said.add("places", names);
		said.addProperty("numbered", ModuleManager.SERVER_SHORTCUTS.numbered(server.ip));
		String side = Sidebar.title();
		if (side != null) said.addProperty("mode", side);
		return said;
	}

	/** Whether frames are drawn in full because a picture is being taken. */
	public static boolean drawing() {
		return pictureAsked != 0;
	}

	/** The same for a game nobody is looking at, where the picture may leave out what a visible window has to show. */
	public static boolean pictureOfResting() {
		return pictureAsked != 0 && resting;
	}

	/** After every drawn frame, HUD and screens included. */
	public static void frameDrawn(Minecraft mc) {
		if (pictureAsked == 0 || resting && mc.level != null && !settled(mc)) return;
		pictureAsked = 0;
		Screenshot.takeScreenshot(mc.getMainRenderTarget(), image -> Util.ioPool().execute(() -> write(image)));
	}

	/** The chunks around are built: the builder has had nothing to do for some frames in a row. */
	private static boolean settled(Minecraft mc) {
		long waited = Util.getMillis() - pictureAsked;
		steadyFrames = mc.levelRenderer.hasRenderedAllSections() ? steadyFrames + 1 : 0;
		return waited > GIVE_UP || waited > SETTLE && steadyFrames >= STEADY_FRAMES;
	}

	private static void write(NativeImage image) {
		Path file = FOLDER.resolve("shot.png"), aside = FOLDER.resolve("shot.png.tmp");
		try (image) {
			Files.createDirectories(FOLDER);
			image.writeToFile(aside);
			SafeFile.swapIn(aside, file);
		} catch (IOException e) {
			AetherClient.LOG.warn("The picture for the launcher was not saved: {}", e.toString());
		}
	}

	private static JsonObject status(Minecraft mc) {
		LocalPlayer player = mc.player;
		boolean inWorld = player != null && mc.level != null;
		JsonObject status = new JsonObject();
		status.addProperty("at", System.currentTimeMillis());
		status.addProperty("nick", mc.getUser().getName());
		status.addProperty("inWorld", inWorld);
		status.addProperty("eco", EcoMode.active());
		var server = Journal.online() ? mc.getCurrentServer() : inWorld ? null : ModuleManager.AUTO_RECONNECT.server();
		if (server != null) {
			status.addProperty("server", server.ip);
			status.addProperty("name", server.name);
		}
		if (!inWorld) {
			status.addProperty("screen", nameOf(mc.screen));
			long until = ModuleManager.AUTO_RECONNECT.awayUntil();
			if (until != 0) status.addProperty("awayUntil", until);
			return status;
		}
		status.addProperty("health", tenths(player.getHealth()));
		status.addProperty("maxHealth", tenths(player.getMaxHealth()));
		status.addProperty("food", player.getFoodData().getFoodLevel());
		status.addProperty("x", player.getBlockX());
		status.addProperty("y", player.getBlockY());
		status.addProperty("z", player.getBlockZ());
		status.addProperty("dimension", mc.level.dimension().identifier().toString());
		if (ServerLag.known()) status.addProperty("tps", tenths(ServerLag.tps()));
		if (server == null) return status;
		String side = Sidebar.title(), mode = side != null ? side : ModuleManager.SERVER_SHORTCUTS.mode();
		if (mode != null) status.addProperty("mode", mode);
		if (Combat.active()) status.addProperty("fight", true);
		status.addProperty("since", ModuleManager.AUTO_RECONNECT.since());
		status.addProperty("players", player.connection.getListedOnlinePlayers().size());
		status.addProperty("ping", NetUtil.ping());
		return status;
	}

	private static double tenths(double value) {
		return Math.round(value * 10) / 10.0;
	}

	private static String nameOf(Screen screen) {
		return switch (screen) {
			case TitleScreen menu -> "menu";
			case AetherTitleScreen menu -> "menu";
			case JoinMultiplayerScreen list -> "menu";
			case ConnectScreen connecting -> "connecting";
			case ServerReconfigScreen moving -> "connecting";
			case LevelLoadingScreen loading -> "connecting";
			case ProgressScreen progress -> "connecting";
			case DisconnectedScreen disconnected -> "disconnected";
			case null, default -> "other";
		};
	}
}
