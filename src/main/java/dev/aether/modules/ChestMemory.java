package dev.aether.modules;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.aether.AetherClient;
import dev.aether.chests.Find;
import dev.aether.chests.Trail;
import dev.aether.chests.Visits;
import dev.aether.chests.WorldMemory;
import dev.aether.config.ConfigManager;
import dev.aether.config.Theme;
import dev.aether.input.Bind;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BindSetting;
import dev.aether.ui.ChestSearchButton;
import dev.aether.ui.ChestSearchScreen;
import dev.aether.ui.Draw;
import dev.aether.util.Notify;
import dev.aether.util.Projection;
import dev.aether.util.RenderTypes3D;
import dev.aether.util.WorldFile;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShapeRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Remembers what lay in the containers the player opened and finds a thing again: a search over all of them, and marks
 * on the way to the places it lies in.
 */
public class ChestMemory extends Module {
	private static final float LABEL = 0.8f;
	private static final int LABEL_HEIGHT = 11;

	private final BindSetting search = bindSetting("search", "Find things", Bind.NONE);

	private final Visits visits = new Visits();
	private volatile boolean left;
	private ClientLevel level;
	private WorldMemory memory;
	private Trail trail;
	/** Slots of the open container with what is looked for. */
	private final List<Slot> wanted = new ArrayList<>();
	private final float[] at = new float[3];
	/** Labels on the screen in this frame, four edges each: a farther one doesn't cover a nearer one. */
	private final float[] placed = new float[Trail.MOST * 4];
	private final Trail.Mark[] labelled = new Trail.Mark[Trail.MOST];

	public ChestMemory() {
		super("chest_memory", "Chest Memory", "Remembers what lies where and finds it again", Category.PLAYER, "package-search");
		UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
			if (isEnabled() && player == mc.player) visits.onUse(player, hit.getBlockPos());
			return InteractionResult.PASS;
		});
		UseEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
			if (player == mc.player) visits.forgetUse();
			return InteractionResult.PASS;
		});
		UseItemCallback.EVENT.register((player, world, hand) -> {
			if (player == mc.player) visits.forgetUse();
			return InteractionResult.PASS;
		});
		ClientSendMessageEvents.COMMAND.register(command -> visits.forgetUse());
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (isEnabled() && inGame() && screen instanceof AbstractContainerScreen<?> container) onOpen(container);
		});
		// told by the network thread, and what that one gives the game to do is dropped when the player leaves by himself
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> left = true);
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (!left || client.getConnection() != null) return;
			left = false;
			leave();
		});
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> leave());
		WorldRenderEvents.AFTER_ENTITIES.register(this::render);
	}

	// ------------------------------------------------------------------ remembering

	private void onOpen(AbstractContainerScreen<?> screen) {
		if (mc.level != level) enter();
		List<BlockPos> blocks = visits.onOpen(screen, memory);
		if (blocks != null && trail != null) trail.visit(blocks);
		boolean own = screen instanceof InventoryScreen && !mc.player.hasInfiniteMaterials();
		if (own || visits.open() == screen.getMenu()) ChestSearchButton.attach(this, screen);
	}

	/** What is in an open window has arrived. */
	public void onContents(int containerId) {
		visits.onContents(containerId);
	}

	@Override
	public void onTick() {
		// a dropped connection is left before its world goes away
		if (mc.level != level && mc.getConnection().getConnection().isConnected()) enter();
		if (memory == null) return;
		visits.tick();
		memory.tick();
		if (trail != null) tickTrail();
	}

	@Override
	public void onDisable() {
		leave();
	}

	/** Another dimension, another game mode behind the same address, or a new connection. */
	private void enter() {
		String world = worldName();
		String name = world == null ? null : WorldFile.name(WorldMemory.FOLDER, world, mc.level);
		if (memory == null || name == null || !memory.isFor(name, mc.level.registryAccess())) {
			leave();
			if (name != null) memory = new WorldMemory(name, mc.level.registryAccess());
		} else {
			visits.finish();
			if (trail != null) trail.mark(mc.level, mc.player.position());
		}
		level = mc.level;
	}

	private void leave() {
		visits.finish();
		visits.forgetUse();
		if (memory != null) memory.close();
		memory = null;
		level = null;
		stopFollowing();
	}

	/** The server's address, or the folder of a singleplayer world; null in a replay. */
	private static String worldName() {
		if (mc.getSingleplayerServer() != null) return mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName().toString();
		return mc.getCurrentServer() == null ? null : mc.getCurrentServer().ip;
	}

	// ------------------------------------------------------------------ finding

	/** Everything remembered in this world by kinds; null while the file is still being read. */
	public CompletableFuture<List<Find>> finds() {
		if (memory == null || !memory.isReady()) return null;
		return memory.finds(mc.level, mc.player.position()).exceptionally(e -> {
			AetherClient.LOG.error("Chest memory: the search could not be put together", e);
			return List.of();
		});
	}

	public void openSearch(Screen from, int key) {
		if (memory == null) return;
		visits.note();
		mc.setScreen(new ChestSearchScreen(this, from, key));
	}

	@Override
	public boolean onBindPressed(int bind) {
		if (bind != search.get() || memory == null) return false;
		if (trail != null && !trail.marks().isEmpty()) stopFollowing();
		else openSearch(null, bind);
		return true;
	}

	/** Shows the way to a thing. */
	public void follow(Find find) {
		trail = new Trail(find, mc.level, mc.player.position());
		if (trail.marks().isEmpty()) Notify.show(Notify.Kind.CLIENT, directions(find, 1).getFirst().getString());
	}

	public List<Component> directions(Find find, int most) {
		return find.directions(mc.level, mc.player.position(), most);
	}

	private void stopFollowing() {
		trail = null;
		wanted.clear();
	}

	private void tickTrail() {
		trail.tick(mc.level, mc.player.position(), memory);
		wanted.clear();
		visits.collect(trail::leadsTo, wanted);
		// what is in the chest one came for stays lit until it is closed
		if (trail.isOver() && visits.open() == null) stopFollowing();
	}

	// ------------------------------------------------------------------ drawing

	/** Called with the slots drawn and the origin at the window's corner. */
	public void drawMarks(GuiGraphics g, AbstractContainerScreen<?> screen) {
		if (wanted.isEmpty() || screen.getMenu() != visits.open()) return;
		Draw.pixelScale = (float) mc.getWindow().getGuiScale();
		Draw.fade = 1;
		Draw.begin(g);
		for (Slot slot : wanted) Draw.slotMark(g, slot.x, slot.y, Kits.TAKE, true);
		Draw.end(g);
	}

	private void render(WorldRenderContext context) {
		if (trail == null || trail.marks().isEmpty()) return;
		Vec3 camera = mc.gameRenderer.getMainCamera().position();
		VertexConsumer lines = context.consumers().getBuffer(RenderTypes3D.lines(true));
		int color = Draw.withAlpha(ConfigManager.THEME.accent(), Math.round(255 * trail.strength()));
		for (Trail.Mark mark : trail.marks()) {
			BlockPos from = mark.corner();
			ShapeRenderer.renderShape(context.matrices(), lines, mark.shape(), from.getX() - camera.x, from.getY() - camera.y, from.getZ() - camera.z, color, 3);
		}
	}

	/** The amount and the distance over each marked block, the nearer ones first when there isn't room for all. */
	public void renderHud(GuiGraphics g) {
		// the HUD stands in front of the darkened world, and beside a window the labels would be all one sees
		if (trail == null || trail.marks().isEmpty() || mc.screen instanceof AbstractContainerScreen<?>) return;
		int shown = 0;
		for (Trail.Mark mark : trail.marks()) {
			Vec3 top = mark.top();
			if (!Projection.toScreen(top.x, top.y, top.z, g.guiWidth(), g.guiHeight(), at)) continue;
			float half = Draw.width(mark.label()) * LABEL / 2 + 4;
			float x1 = at[0] - half, y1 = at[1] - LABEL_HEIGHT, x2 = at[0] + half, y2 = at[1];
			if (x2 < 0 || y2 < 0 || x1 > g.guiWidth() || y1 > g.guiHeight() || covered(shown, x1, y1, x2, y2)) continue;
			labelled[shown] = mark;
			placed[shown * 4] = x1;
			placed[shown * 4 + 1] = y1;
			placed[shown * 4 + 2] = x2;
			placed[shown * 4 + 3] = y2;
			shown++;
		}
		if (shown == 0) return;
		Theme theme = ConfigManager.THEME;
		float pixels = Draw.pixelScale;
		Draw.fade = trail.strength();
		Draw.begin(g);
		for (int i = 0; i < shown; i++) {
			g.pose().pushMatrix();
			g.pose().translate(Math.round(placed[i * 4] * pixels) / pixels, Math.round(placed[i * 4 + 1] * pixels) / pixels);
			Draw.menuPanel(g, 0, 0, Math.round(placed[i * 4 + 2] - placed[i * 4]), LABEL_HEIGHT);
			g.pose().popMatrix();
		}
		Draw.end(g);
		for (int i = 0; i < shown; i++) {
			Draw.scaled(g, labelled[i].label(), Math.round((placed[i * 4] + 4) * pixels) / pixels, Math.round((placed[i * 4 + 1] + 2.5f) * pixels) / pixels, LABEL, theme.text(), false);
		}
		Draw.fade = 1;
	}

	private boolean covered(int shown, float x1, float y1, float x2, float y2) {
		for (int i = 0; i < shown * 4; i += 4) if (x1 < placed[i + 2] && x2 > placed[i] && y1 < placed[i + 3] && y2 > placed[i + 1]) return true;
		return false;
	}
}
