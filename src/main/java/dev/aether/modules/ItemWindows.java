package dev.aether.modules;

import dev.aether.AetherClient;
import dev.aether.config.ConfigManager;
import dev.aether.mixin.AbstractContainerScreenAccessor;
import dev.aether.mixin.CreativeScreenAccessor;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.ui.Draw;
import dev.aether.ui.Quads;
import dev.aether.ui.Tex;
import dev.aether.ui.WindowSkin;
import dev.aether.util.WindowTitle;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.client.gui.screens.inventory.BlastFurnaceScreen;
import net.minecraft.client.gui.screens.inventory.BrewingStandScreen;
import net.minecraft.client.gui.screens.inventory.CartographyTableScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.CrafterScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.DispenserScreen;
import net.minecraft.client.gui.screens.inventory.EnchantmentScreen;
import net.minecraft.client.gui.screens.inventory.FurnaceScreen;
import net.minecraft.client.gui.screens.inventory.GrindstoneScreen;
import net.minecraft.client.gui.screens.inventory.HopperScreen;
import net.minecraft.client.gui.screens.inventory.HorseInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.LoomScreen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.client.gui.screens.inventory.NautilusInventoryScreen;
import net.minecraft.client.gui.screens.inventory.ShulkerBoxScreen;
import net.minecraft.client.gui.screens.inventory.SmithingScreen;
import net.minecraft.client.gui.screens.inventory.SmokerScreen;
import net.minecraft.client.gui.screens.inventory.StonecutterScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;
import net.minecraft.world.inventory.Slot;
import org.joml.Matrix3x2f;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The inventory and the game's containers in the client's look. A menu a server drew itself, with pictures in the title
 * or with a resource pack, was laid out over the game's own window and stays the way it is.
 */
public class ItemWindows extends Module {
	/** The windows that are redrawn, by the exact class: those other mods derive from them have things of their own. The beacon isn't among them. */
	private static final Map<Class<? extends Screen>, List<String>> PICTURES = Map.ofEntries(
		Map.entry(InventoryScreen.class, List.of("container/inventory", "recipe_book")),
		Map.entry(CreativeModeInventoryScreen.class, List.of("container/creative_inventory/tab_items", "container/creative_inventory/tab_item_search", "container/creative_inventory/tab_inventory")),
		Map.entry(ContainerScreen.class, List.of("container/generic_54")),
		Map.entry(ShulkerBoxScreen.class, List.of("container/shulker_box")),
		Map.entry(HopperScreen.class, List.of("container/hopper")),
		Map.entry(DispenserScreen.class, List.of("container/dispenser")),
		Map.entry(CrafterScreen.class, List.of("container/crafter")),
		Map.entry(CraftingScreen.class, List.of("container/crafting_table", "recipe_book")),
		Map.entry(FurnaceScreen.class, List.of("container/furnace", "recipe_book")),
		Map.entry(BlastFurnaceScreen.class, List.of("container/blast_furnace", "recipe_book")),
		Map.entry(SmokerScreen.class, List.of("container/smoker", "recipe_book")),
		Map.entry(BrewingStandScreen.class, List.of("container/brewing_stand")),
		Map.entry(AnvilScreen.class, List.of("container/anvil")),
		Map.entry(EnchantmentScreen.class, List.of("container/enchanting_table")),
		Map.entry(GrindstoneScreen.class, List.of("container/grindstone")),
		Map.entry(SmithingScreen.class, List.of("container/smithing")),
		Map.entry(StonecutterScreen.class, List.of("container/stonecutter")),
		Map.entry(LoomScreen.class, List.of("container/loom")),
		Map.entry(CartographyTableScreen.class, List.of("container/cartography_table")),
		Map.entry(HorseInventoryScreen.class, List.of("container/horse")),
		Map.entry(NautilusInventoryScreen.class, List.of("container/nautilus")),
		Map.entry(MerchantScreen.class, List.of("container/villager"))
	);
	private static final int GAME_TEXT = 0xFF404040;
	/** What stands above this line of a window is its title. */
	private static final int TITLE_BELOW = 24;
	private static final float FADE_MS = 120;

	/** The open window when it is drawn by the client, else null. */
	private static AbstractContainerScreen<?> open;

	/** The window that was last decided about, whichever way. */
	private AbstractContainerScreen<?> judged;
	private final Map<Identifier, Optional<WindowSkin.Painter>> painters = new HashMap<>();
	/** The texts of the window as they are drawn, by what the game wants written. */
	private final Map<Component, FormattedCharSequence> texts = new HashMap<>();

	/** The window and the recipe book, put together once and sent out again until something in them changes. */
	private Quads window, book;
	private int windowKey, bookKey;
	private final Matrix3x2f windowPose = new Matrix3x2f(), bookPose = new Matrix3x2f();

	/** How far each slot is lit, by its number in the menu. */
	private float[] lit = new float[0];
	private boolean anyLit;
	private long lastFrame;

	public ItemWindows() {
		super("item_windows", "Item Windows", "Inventory and chests in the client's look", Category.HUD, "archive");
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			// a closed window holds on to the player and the whole world
			if (judged != null && client.screen != judged) forget();
		});
		ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(new SimpleSynchronousResourceReloadListener() {
			@Override
			public Identifier getFabricId() {
				return Identifier.fromNamespaceAndPath(AetherClient.MOD_ID, "item_windows");
			}

			@Override
			public void onResourceManagerReload(ResourceManager manager) {
				painters.clear();
				Tex.forgetMasks();
				forget();
			}
		});
	}

	/** Whether the open window is drawn by the client. */
	public static boolean shown() {
		return open != null && open == mc.screen;
	}

	@Override
	public void onDisable() {
		forget();
	}

	private void forget() {
		judged = null;
		open = null;
		window = null;
		book = null;
		texts.clear();
		lit = new float[0];
		anyLit = false;
	}

	/** A container window is about to draw its background: decides once whose look it gets. */
	public void enter(AbstractContainerScreen<?> screen) {
		if (screen == judged) return;
		forget();
		if (screen != mc.screen) return;
		judged = screen;
		if (!isGames(screen)) return;
		open = screen;
		lastFrame = Util.getMillis();
	}

	private static boolean isGames(AbstractContainerScreen<?> screen) {
		List<String> pictures = PICTURES.get(screen.getClass());
		if (pictures == null) return false;
		for (String picture : pictures) if (!isGames(Identifier.withDefaultNamespace("textures/gui/" + picture + ".png"))) return false;
		return !WindowTitle.drawsWindow(screen.getTitle()) && !WindowTitle.drawsWindow(((AbstractContainerScreenAccessor) screen).aether$inventoryTitle());
	}

	/** Not from a resource pack of the server or the player; the client's own pack has nothing for these windows. */
	private static boolean isGames(Identifier picture) {
		return mc.getResourceManager().getResource(picture).map(resource -> resource.sourcePackId().equals("vanilla")).orElse(false);
	}

	/** In place of the picture of a window or of the recipe book. */
	public void background(GuiGraphics g, Identifier picture, int x, int y, float v) {
		if (picture.getPath().equals("textures/gui/recipe_book.png")) {
			int key = key(x, y, 0);
			if (Draw.usable(book) && key == bookKey && g.pose().equals(bookPose, 0)) book.submit(g);
			else {
				bookKey = key;
				bookPose.set(g.pose());
				book = WindowSkin.book(g, x, y);
			}
			return;
		}
		// a chest is put together from two pieces of its picture
		if (v != 0) return;
		int key = key(x, y, slots(open));
		if (Draw.usable(window) && key == windowKey && g.pose().equals(windowPose, 0)) {
			window.submit(g);
			return;
		}
		windowKey = key;
		windowPose.set(g.pose());
		var size = (AbstractContainerScreenAccessor) open;
		window = WindowSkin.window(g, open, x, y, size.aether$width(), size.aether$height());
	}

	private static int key(int x, int y, int slots) {
		int key = slots * 31 + ConfigManager.THEME.base.ordinal();
		return ((key * 31 + mc.getWindow().getGuiScale()) * 31 + x) * 31 + y;
	}

	/** Where the slots are and which of them are there: tabs, saddles and such change them while the window is open. */
	private static int slots(AbstractContainerScreen<?> screen) {
		int key = screen instanceof CreativeModeInventoryScreen ? System.identityHashCode(CreativeScreenAccessor.aether$tab()) : 0;
		List<Slot> slots = screen.getMenu().slots;
		for (int i = 0; i < slots.size(); i++) {
			Slot slot = slots.get(i);
			key = key * 31 + (slot.isActive() ? slot.x * 397 + slot.y : -1);
		}
		return key;
	}

	/** Redraws one of the game's sprites; false when it stays as it is. A sprite a resource pack brings is always left alone. */
	public boolean sprite(GuiGraphics g, Identifier sprite, int x, int y, int w, int h, int u, int v, int pw, int ph, int color) {
		var painter = painters.computeIfAbsent(sprite, id -> {
			if (!id.getNamespace().equals("minecraft") || !isGames(id.withPath(path -> "textures/gui/sprites/" + path + ".png"))) return Optional.empty();
			return Optional.ofNullable(WindowSkin.painter(id.getPath()));
		});
		if (painter.isEmpty()) return false;
		Draw.fade = ARGB.alphaFloat(color);
		painter.get().paint(g, x, y, w, h, u, v, pw, ph);
		Draw.fade = 1;
		return true;
	}

	/** Writes one of the texts the game has for its grey window, and tells whether it was one. */
	public boolean label(GuiGraphics g, Component text, int x, int y, int color) {
		if (color != GAME_TEXT) return false;
		var theme = ConfigManager.THEME;
		int shown = y < TITLE_BELOW ? theme.text() : theme.textDim();
		if (texts.size() > 16) texts.clear();
		FormattedCharSequence own = texts.computeIfAbsent(text, title -> WindowTitle.onGround(title, WindowSkin.ground(), shown));
		// servers put a title into the middle with spaces, and merchants have theirs there: the middle stays where it was
		String plain = text.getString();
		boolean centered = plain.startsWith(" ") || open instanceof MerchantScreen && y < TITLE_BELOW;
		int left = centered ? x + (mc.font.width(text) - mc.font.width(own)) / 2 : x;
		g.drawString(mc.font, own, left, y, shown, false);
		return true;
	}

	/** Lights the slot under the mouse and lets the ones before it go out: behind the items, and thinly over them. */
	public void highlight(GuiGraphics g, Slot hovered, boolean over) {
		if (!over) follow(hovered);
		if (!anyLit) return;
		List<Slot> slots = open.getMenu().slots;
		for (int i = 0; i < Math.min(lit.length, slots.size()); i++) if (lit[i] > 0) WindowSkin.highlight(g, slots.get(i), lit[i], over);
	}

	private void follow(Slot hovered) {
		List<Slot> slots = open.getMenu().slots;
		if (lit.length != slots.size()) lit = new float[slots.size()];
		long now = Util.getMillis();
		float step = Math.min(1, (now - lastFrame) / FADE_MS);
		lastFrame = now;
		if (!anyLit && hovered == null) return;
		anyLit = false;
		for (int i = 0; i < lit.length; i++) {
			boolean on = slots.get(i) == hovered && hovered.isHighlightable();
			if (!on && lit[i] == 0) continue;
			lit[i] = on ? Math.min(1, lit[i] + step) : Math.max(0, lit[i] - step);
			anyLit |= lit[i] > 0;
		}
	}
}
