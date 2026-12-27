package dev.aether.util;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.aether.AetherClient;
import dev.aether.module.Module;
import dev.aether.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL32;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Random;

/**
 * Measures what a frame costs in a scene that is the same every time: a crowd in enchanted armour, dropped items, chests
 * and particles on a square under the open sky, with a full HUD, while the camera turns. The launcher starts the game with
 * {@code -Daether.frames=<result file>} again and again, each time without another mod, to find what eats the frame rate.
 * <p>
 * The window is never shown: a frame is finished and then thrown away instead of being handed to the desktop, so neither
 * the display's rate nor another window in front changes the numbers, and nobody is kept from using the computer.
 */
public final class FrameTest {
	private static final String RESULT = System.getProperty("aether.frames");
	/** Measure once more with the client's own modules off. */
	private static final boolean BARE = Boolean.getBoolean("aether.frames.bare");
	private static final String WORLD = "aether-frames";
	private static final long SEED = 20261227L;

	/** One turn of the camera, so every window sees the same. */
	private static final int TURN_TICKS = 160;
	private static final int WINDOWS = Integer.getInteger("aether.frames.windows", 3);
	private static final int SETTLE_TICKS = 300, SETTLE_AT_MOST = 1600;
	private static final int CROWD = 80, DROPS = 150, SQUARE = 18, DISTANCE = 12;
	private static final double X = 8.5, Z = 8.5;
	/** The ground of the square, known once the server has made the place. */
	private static volatile double y = Double.NaN;
	private static boolean fresh;

	private enum Stage { MENU, OPENING, SETTLING, MEASURING, DONE }

	private static Stage stage = Stage.MENU;
	private static int ticks, quiet;
	private static boolean bare;
	private static final JsonArray windows = new JsonArray(), bareWindows = new JsonArray();
	private static long startedAt;

	private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();
	private static long frames, waited, windowNanos, windowCpu;
	private static final long[] fences = new long[3];
	private static int newest;

	private FrameTest() {
	}

	public static boolean active() {
		return RESULT != null;
	}

	public static void tick(Minecraft mc) {
		// a game nobody touches would be slowed down after a minute
		mc.getFramerateLimitTracker().onInputReceived();
		switch (stage) {
			case MENU -> {
				boolean menu = mc.screen instanceof TitleScreen || mc.screen instanceof dev.aether.ui.AetherTitleScreen;
				if (!menu || mc.getOverlay() != null) ticks = 0;
				else if (++ticks >= 20) open(mc);
			}
			case OPENING -> {
				if (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null || mc.screen instanceof LevelLoadingScreen) return;
				mc.setScreen(null);
				setUp(mc);
				next(Stage.SETTLING);
			}
			case SETTLING -> {
				play(mc);
				quiet = mc.levelRenderer.hasRenderedAllSections() ? quiet + 1 : 0;
				if (ticks < (bare ? TURN_TICKS / 2 : SETTLE_TICKS) || quiet < 40 && ticks < SETTLE_AT_MOST) return;
				if (ModuleManager.TRAINING_BOT.bots().isEmpty()) {
					fail(mc, "the crowd never came");
					return;
				}
				if (startedAt == 0) startedAt = System.currentTimeMillis();
				next(Stage.MEASURING);
				beginWindow();
			}
			case MEASURING -> {
				play(mc);
				if (ticks % TURN_TICKS != 0) return;
				JsonArray into = bare ? bareWindows : windows;
				into.add(endWindow(mc));
				if (into.size() < WINDOWS) beginWindow();
				else if (BARE && !bare) {
					bare = true;
					for (Module module : ModuleManager.all()) if (module.isEnabled()) module.setEnabled(false);
					next(Stage.SETTLING);
				} else finish(mc);
			}
			case DONE -> {
			}
		}
	}

	private static void next(Stage to) {
		stage = to;
		ticks = quiet = 0;
	}

	private static void open(Minecraft mc) {
		next(Stage.OPENING);
		mc.options.framerateLimit().set(260);
		mc.options.enableVsync().set(false);
		mc.options.pauseOnLostFocus = false;
		mc.options.hideGui = false;
		// servers rarely send more, and the hills around have to be made first
		if (mc.options.renderDistance().get() > DISTANCE) mc.options.renderDistance().set(DISTANCE);
		mc.options.simulationDistance().set(5);
		if (mc.getLevelSource().levelExists(WORLD)) {
			mc.createWorldOpenFlows().openWorld(WORLD, () -> fail(mc, "the world didn't open"));
			return;
		}
		fresh = true;
		WorldDataConfiguration data = WorldDataConfiguration.DEFAULT;
		LevelSettings settings = new LevelSettings(WORLD, GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(data.enabledFeatures()), data);
		mc.createWorldOpenFlows().createFreshLevel(WORLD, settings, new WorldOptions(SEED, false, false), WorldPresets::createNormalWorldDimensions, mc.screen);
	}

	// ---- the scene

	private static void command(Minecraft mc, String text) {
		var server = mc.getSingleplayerServer();
		server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), text));
	}

	private static void setUp(Minecraft mc) {
		var server = mc.getSingleplayerServer();
		server.execute(() -> {
			ServerLevel level = server.overworld();
			var player = server.getPlayerList().getPlayers().getFirst();
			level.getChunk(BlockPos.containing(X, 0, Z));
			// the square stands where the ground was when the world was made, and that is where the player was left
			double y = fresh ? level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) X, (int) Z) : Math.round(player.getY());
			for (int x = -SQUARE; x <= SQUARE; x++) for (int z = -SQUARE; z <= SQUARE; z++) {
				if (x * x + z * z > SQUARE * SQUARE) continue;
				for (int up = 0; up < 12; up++) level.setBlock(BlockPos.containing(X + x, y + up, Z + z), Blocks.AIR.defaultBlockState(), 2);
				level.setBlock(BlockPos.containing(X + x, y - 1, Z + z), Blocks.SMOOTH_STONE.defaultBlockState(), 2);
			}
			for (int i = 0; i < 24; i++) {
				double angle = Math.PI * 2 * i / 24;
				level.setBlock(BlockPos.containing(X + Math.cos(angle) * (SQUARE - 2), y, Z + Math.sin(angle) * (SQUARE - 2)), (i % 3 == 0 ? Blocks.ENDER_CHEST : i % 3 == 1 ? Blocks.CHEST : Blocks.PURPLE_SHULKER_BOX).defaultBlockState(), 2);
			}
			player.teleportTo(X, y, Z);
			FrameTest.y = y;
		});
		for (String line : List.of(
				"gamerule spawn_mobs false", "gamerule advance_time false", "gamerule advance_weather false", "time set 6000", "weather clear", "kill @e[type=item]",
				"gamemode creative @a", "clear @a",
				"item replace entity @a hotbar.0 with netherite_sword[enchantments={sharpness:5,unbreaking:3}]", "item replace entity @a hotbar.1 with ender_pearl 16",
				"item replace entity @a hotbar.2 with golden_apple 40", "item replace entity @a weapon.offhand with totem_of_undying",
				"item replace entity @a armor.head with netherite_helmet[enchantments={protection:4}]", "item replace entity @a armor.chest with netherite_chestplate[enchantments={protection:4}]",
				"item replace entity @a armor.legs with netherite_leggings[enchantments={protection:4}]", "item replace entity @a armor.feet with netherite_boots[enchantments={protection:4}]",
				"effect give @a speed infinite 1", "effect give @a strength infinite 1", "effect give @a fire_resistance infinite 0",
				"scoreboard objectives add frames dummy {\"text\":\"Scene\"}", "scoreboard objectives setdisplay sidebar frames",
				"bossbar add aether:frames {\"text\":\"Scene\"}", "bossbar set aether:frames players @a")) command(mc, line);
		for (int i = 0; i < 12; i++) command(mc, "scoreboard players set line_" + i + " frames " + i);
		server.execute(() -> {
			ServerLevel level = server.overworld();
			List<Item> kinds = List.of(Items.ELYTRA, Items.TOTEM_OF_UNDYING, Items.NETHERITE_SWORD, Items.STONE, Items.DIAMOND, Items.ENDER_PEARL, Items.NETHERITE_CHESTPLATE, Items.GOLDEN_APPLE);
			Random places = new Random(3);
			for (int i = 0; i < DROPS; i++) {
				ItemEntity item = new ItemEntity(level, X - 14 + 28 * places.nextDouble(), y + 0.2, Z - 14 + 28 * places.nextDouble(), new ItemStack(kinds.get(i % kinds.size())), 0, 0, 0);
				item.setNeverPickUp();
				item.setUnlimitedLifetime();
				level.addFreshEntity(item);
			}
		});
	}

	/** The crowd walks around the camera and strikes, sparks fly, the camera turns. */
	private static void play(Minecraft mc) {
		ticks++;
		var crowd = ModuleManager.TRAINING_BOT.bots();
		// the crowd wears what the player does, and that arrives from the server a moment after the start
		if (crowd.isEmpty() && !Double.isNaN(y) && !mc.player.getItemBySlot(EquipmentSlot.FEET).isEmpty()) {
			for (int i = 0; i < CROWD; i++) ModuleManager.TRAINING_BOT.spawn("Player" + (10 + i));
			ModuleManager.TRAINING_BOT.equipLikeMe();
			return;
		}
		for (int i = 0; i < crowd.size(); i++) {
			var one = crowd.get(i);
			double away = 3 + 13.0 * i / CROWD, angle = i * 2.4 + ticks * 0.15 / away;
			float yaw = (float) Math.toDegrees(angle);
			one.setPos(X + Math.cos(angle) * away, y, Z + Math.sin(angle) * away);
			one.setYRot(yaw);
			one.setYHeadRot(yaw);
			if ((ticks + i) % 12 == 0) one.swing(InteractionHand.MAIN_HAND);
			if ((ticks + i) % 6 == 0) for (int n = 0; n < 4; n++) {
				mc.level.addParticle(n == 0 ? ParticleTypes.TOTEM_OF_UNDYING : ParticleTypes.CRIT, one.getX(), one.getY() + 1, one.getZ(), Math.cos(n + i) * 0.3, 0.2, Math.sin(n + i) * 0.3);
			}
		}
		var player = mc.player;
		player.setXRot(8);
		player.xRotO = 8;
		player.yRotO = player.getYRot();
		player.setYRot(360f * (ticks % TURN_TICKS) / TURN_TICKS);
		if (player.getYRot() < player.yRotO) player.yRotO -= 360;
	}

	// ---- the numbers

	/** Instead of showing the frame: the next one waits until the one before the last is drawn, as it does with two frames on the way. */
	public static void present() {
		long fence = GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
		GL11.glFlush();
		newest = (newest + 1) % fences.length;
		if (fences[newest] != 0) {
			long at = System.nanoTime();
			GL32.glClientWaitSync(fences[newest], 0, 1_000_000_000L);
			waited += System.nanoTime() - at;
			GL32.glDeleteSync(fences[newest]);
		}
		fences[newest] = fence;
		frames++;
	}

	private static void beginWindow() {
		frames = waited = 0;
		windowCpu = THREADS.getCurrentThreadCpuTime();
		windowNanos = System.nanoTime();
	}

	/** Milliseconds a frame took, how many of them the game thread worked and how many it waited for the video card. */
	private static JsonObject endWindow(Minecraft mc) {
		double all = Math.max(1, frames) * 1e6;
		JsonObject window = new JsonObject();
		window.addProperty("frames", frames);
		window.addProperty("ms", (System.nanoTime() - windowNanos) / all);
		window.addProperty("cpu", (THREADS.getCurrentThreadCpuTime() - windowCpu) / all);
		window.addProperty("wait", waited / all);
		window.addProperty("entities", mc.level.getEntityCount());
		window.addProperty("chunks", mc.levelRenderer.countRenderedSections());
		window.addProperty("away", mc.player.position().distanceTo(new net.minecraft.world.phys.Vec3(X, y, Z)));
		return window;
	}

	private static void finish(Minecraft mc) {
		JsonObject result = new JsonObject();
		result.addProperty("from", startedAt);
		result.addProperty("to", System.currentTimeMillis());
		result.add("windows", windows);
		if (BARE) result.add("bare", bareWindows);
		try {
			Path file = Path.of(RESULT), aside = file.resolveSibling(file.getFileName() + ".tmp");
			Files.writeString(aside, result.toString());
			Files.move(aside, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			AetherClient.LOG.error("Could not write what was measured", e);
		}
		next(Stage.DONE);
		mc.stop();
	}

	private static void fail(Minecraft mc, String why) {
		AetherClient.LOG.error("Nothing measured: {}", why);
		next(Stage.DONE);
		mc.stop();
	}

	/** The window is made without being shown, and the mouse stays with whoever is using it. */
	public static void hideWindow() {
		GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
	}
}
