package dev.aether.arena;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import dev.aether.ui.ArenaScreen;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;

/**
 * The training arena: a single-player world of its own ({@value #FOLDER} in the saves) whose server runs
 * {@link ArenaSession}. Everything here runs in this game, the world's server included; nothing reaches another
 * server.
 */
public final class Arena {
	public static final String FOLDER = "aether-arena";
	private static volatile ArenaSession session;

	private Arena() {
	}

	public static void register() {
		ServerLifecycleEvents.SERVER_STARTED.register(server -> session = isArenaWorld(server) ? new ArenaSession(server) : null);
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			ArenaSession running = session;
			if (running != null && running.server == server) running.stop();
			session = null;
		});
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			ArenaSession running = session;
			if (running != null && running.server == server) running.tick();
		});
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
			ArenaSession running = session;
			return running == null || running.allowDamage(entity);
		});
		ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
			ArenaSession running = session;
			return running == null || running.allowDeath(entity);
		});
	}

	/** In the arena, the pause menu gets a way back to the arena settings. */
	public static void registerClient() {
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (!(screen instanceof PauseScreen) || !active()) return;
			Screens.getButtons(screen).add(Button.builder(Component.translatable("aether.ui.arena"), b -> client.setScreen(new ArenaScreen(screen)))
					.bounds(width / 2 - 50, height - 30, 100, 20).build());
		});
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registries) -> dispatcher.register(ClientCommandManager.literal("arena").executes(ctx -> {
			Minecraft mc = Minecraft.getInstance();
			// the chat screen closes after the command runs, so the arena screen opens on the next tick
			mc.schedule(() -> mc.setScreen(new ArenaScreen(null)));
			return 1;
		})));
	}

	private static boolean isArenaWorld(MinecraftServer server) {
		Path root = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
		return server.isSingleplayer() && root.getFileName() != null && FOLDER.equals(root.getFileName().toString());
	}

	/** True while this game plays the arena world. */
	public static boolean active() {
		ArenaSession running = session;
		return running != null && running.server == Minecraft.getInstance().getSingleplayerServer();
	}

	/** Wins and losses since the style or the map last changed, or null outside the arena. */
	public static int[] score() {
		ArenaSession running = session;
		return active() ? new int[]{running.wins, running.losses} : null;
	}

	/** Saves the settings and, inside the arena, starts a new round with them. */
	public static void apply() {
		ArenaSettings settings = ArenaSettings.get();
		settings.save();
		ArenaSession running = session;
		if (!active()) return;
		ArenaSettings round = settings.snapshot();
		running.server.execute(() -> running.restart(round));
	}

	/** Opens the arena world, making it the first time; leaves whatever world or server the game is in first. */
	public static void enter(Minecraft mc, Screen back) {
		ArenaSettings.get().save();
		if (active()) {
			apply();
			mc.setScreen(null);
			return;
		}
		if (mc.level != null) {
			boolean local = mc.isLocalServer();
			mc.level.disconnect(ClientLevel.DEFAULT_QUIT_MESSAGE);
			if (local) mc.disconnectWithSavingScreen();
			else mc.disconnectWithProgressScreen();
		}
		if (mc.getLevelSource().levelExists(FOLDER)) {
			mc.createWorldOpenFlows().openWorld(FOLDER, () -> mc.setScreen(back));
			return;
		}
		LevelSettings level = new LevelSettings("Aether Arena", GameType.SURVIVAL, false, Difficulty.NORMAL, true,
				new GameRules(WorldDataConfiguration.DEFAULT.enabledFeatures()), WorldDataConfiguration.DEFAULT);
		mc.createWorldOpenFlows().createFreshLevel(FOLDER, level, new WorldOptions(0, false, false), WorldPresets::createFlatWorldDimensions, back);
	}
}
