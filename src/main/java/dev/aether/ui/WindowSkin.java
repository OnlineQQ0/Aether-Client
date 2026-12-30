package dev.aether.ui;

import dev.aether.config.ConfigManager;
import dev.aether.config.Theme;
import dev.aether.mixin.CreativeScreenAccessor;
import dev.aether.util.WindowTitle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.AbstractFurnaceScreen;
import net.minecraft.client.gui.screens.inventory.AbstractMountInventoryScreen;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.client.gui.screens.inventory.BrewingStandScreen;
import net.minecraft.client.gui.screens.inventory.CartographyTableScreen;
import net.minecraft.client.gui.screens.inventory.CrafterScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.GrindstoneScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.LoomScreen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.client.gui.screens.inventory.SmithingScreen;
import net.minecraft.client.gui.screens.inventory.StonecutterScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.CreativeModeTab;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * The game's container windows as plates of the client. Places and sizes are those of the game's pictures, in its units;
 * the shapes are laid out in real pixels, so that the gaps between the slots are alike at every GUI scale.
 */
public final class WindowSkin {
	private static final int DANGER = 0xFFD98A8A, WARM = 0xFFDDB982;
	/** The plate over the world beside the inventory, the same in every theme like the gauges of the HUD. */
	private static final int OVER_WORLD = 0xD8181B24;

	/** One of the game's little pictures (or the part of it that is shown), redrawn. */
	@FunctionalInterface
	public interface Painter {
		/** The whole would lie at x, y with this width and height; of it a part of pw by ph at u, v is wanted. */
		void paint(GuiGraphics g, int x, int y, int w, int h, int u, int v, int pw, int ph);
	}

	private WindowSkin() {
	}

	private static Theme theme() {
		return ConfigManager.THEME;
	}

	/** Not seen through: tabs overlap the window, and a pale plate over a dark world would turn grey. */
	public static int ground() {
		return 0xFF000000 | theme().base.background;
	}

	/** An empty slot. The pale theme needs one dark enough for the white numbers of the game. */
	public static int cell() {
		return theme().light() ? 0xFFB4BACA : Draw.over(ground(), 0x14FFFFFF);
	}

	/** Behind lists, the player's model and other larger areas. */
	private static int hollow() {
		return theme().light() ? 0xFFDCDFE9 : theme().inset();
	}

	private static int hairline() {
		return theme().light() ? 0x1F000000 : 0x16FFFFFF;
	}

	/** Arrows and pictures of what belongs into a slot. */
	private static int faint() {
		return Draw.mix(ground(), theme().textMuted(), 0.75f);
	}

	private static int scale() {
		return Minecraft.getInstance().getWindow().getGuiScale();
	}

	// ------------------------------------------------------------------ shapes in real pixels

	/** From here to {@link #end} coordinates are real pixels; {@link #s} turns units into them. */
	private static int s = 1;
	private static Quads plate;

	private static void begin(GuiGraphics g) {
		s = scale();
		Draw.pixelScale = 1;
		g.pose().pushMatrix();
		g.pose().scale(1f / s);
		plate = Draw.begin(g, 32);
	}

	/** The plate as it was begun: when the shared texture filled up in the middle of it, it can't be used again. */
	private static Quads end(GuiGraphics g) {
		Draw.end(g);
		g.pose().popMatrix();
		Draw.pixelScale = s;
		return plate;
	}

	/** Units in, moved inward on every side by so many pixels. */
	private static void plate(GuiGraphics g, int x1, int y1, int x2, int y2, int inward, int radius, int color) {
		Draw.round(g, x1 * s + inward, y1 * s + inward, x2 * s - inward, y2 * s - inward, radius * s, color);
	}

	private static void edge(GuiGraphics g, int x1, int y1, int x2, int y2, int inward, int radius, int color) {
		Draw.outline(g, x1 * s + inward, y1 * s + inward, x2 * s - inward, y2 * s - inward, radius * s, color);
	}

	/** Half of the gap between two slots. */
	private static int gap() {
		return Math.max(1, s / 2);
	}

	/** A slot with its item at x, y; extra makes the wider cells of results. */
	private static void cell(GuiGraphics g, int x, int y, int extra, int color) {
		plate(g, x - 1 - extra, y - 1 - extra, x + 17 + extra, y + 17 + extra, gap(), 2, color);
	}

	private static void icon(GuiGraphics g, String name, int x, int y, int size, int color) {
		Draw.icon(g, name, x * s, y * s, size * s, color);
	}

	/** The part of an icon between shares of its sides. */
	private static void iconPart(GuiGraphics g, String name, int x, int y, int size, float u1, float v1, float u2, float v2, int color) {
		Draw.iconPart(g, name, x * s, y * s, size * s, u1, v1, u2, v2, color);
	}

	// ------------------------------------------------------------------ windows

	/** The whole window with its slots and what stands between them, around the game's own corner x, y. */
	public static Quads window(GuiGraphics g, AbstractContainerScreen<?> screen, int x, int y, int width, int height) {
		g.pose().pushMatrix();
		g.pose().translate(x, y);
		begin(g);
		// tabs stand on all four corners of the creative inventory
		int radius = screen instanceof CreativeModeInventoryScreen ? 0 : 6;
		plate(g, 0, 0, width, height, 0, radius, ground());
		edge(g, 0, 0, width, height, 0, radius, hairline());
		between(g, screen);
		List<Slot> slots = screen.getMenu().slots;
		int wide = wideSlot(screen);
		for (int i = 0; i < slots.size(); i++) {
			Slot slot = slots.get(i);
			if (slot.isActive() && slot.x >= 0 && slot.y >= 0) cell(g, slot.x, slot.y, i == wide ? 4 : 0, cell());
		}
		if (screen instanceof CreativeModeInventoryScreen creative && creative.isInventoryOpen()) icon(g, "trash-2", 175, 114, 12, faint());
		Quads plate = end(g);
		g.pose().popMatrix();
		return plate;
	}

	/** The slot of a result, which the game draws larger. */
	private static int wideSlot(AbstractContainerScreen<?> screen) {
		return switch (screen) {
			case CraftingScreen ignored -> 0;
			case StonecutterScreen ignored -> 1;
			case AbstractFurnaceScreen<?> ignored -> 2;
			case MerchantScreen ignored -> 2;
			case CartographyTableScreen ignored -> 2;
			case LoomScreen ignored -> 3;
			case CrafterScreen ignored -> 45;
			default -> -1;
		};
	}

	private static void between(GuiGraphics g, AbstractContainerScreen<?> screen) {
		switch (screen) {
			case InventoryScreen ignored -> {
				hollow(g, 26, 8, 75, 78);
				icon(g, "arrow-right", 135, 28, 16, faint());
			}
			case CraftingScreen ignored -> icon(g, "arrow-right", 93, 35, 16, faint());
			case AbstractFurnaceScreen<?> ignored -> {
				icon(g, "arrow-right", 83, 34, 16, faint());
				icon(g, "flame", 56, 36, 14, faint());
			}
			case BrewingStandScreen ignored -> {
				plate(g, 60, 44, 78, 48, 0, 2, cell());
				icon(g, "arrow-down", 95, 23, 14, faint());
				bubbles(g, 63, 14, 0, faint());
			}
			case AnvilScreen ignored -> {
				icon(g, "hammer", 17, 9, 20, faint());
				icon(g, "plus", 53, 49, 12, faint());
				icon(g, "arrow-right", 105, 47, 16, faint());
			}
			case GrindstoneScreen ignored -> icon(g, "arrow-right", 98, 34, 16, faint());
			case SmithingScreen ignored -> {
				icon(g, "hammer", 10, 9, 20, faint());
				icon(g, "arrow-right", 71, 48, 16, faint());
			}
			case CartographyTableScreen ignored -> {
				icon(g, "plus", 18, 36, 10, faint());
				icon(g, "arrow-right", 41, 34, 16, faint());
			}
			case StonecutterScreen ignored -> {
				hollow(g, 51, 13, 117, 70);
				groove(g, 119, 15, 131, 71);
			}
			case LoomScreen ignored -> {
				hollow(g, 59, 12, 117, 70);
				groove(g, 119, 13, 131, 69);
				hollow(g, 140, 7, 162, 49);
			}
			case MerchantScreen ignored -> {
				hollow(g, 4, 17, 101, 159);
				icon(g, "arrow-right", 189, 37, 16, faint());
			}
			case AbstractMountInventoryScreen<?> ignored -> hollow(g, 25, 17, 79, 71);
			case CreativeModeInventoryScreen creative -> {
				if (creative.isInventoryOpen()) {
					hollow(g, 72, 5, 106, 50);
					break;
				}
				groove(g, 175, 18, 187, 128);
				if (CreativeScreenAccessor.aether$tab().getType() == CreativeModeTab.Type.SEARCH) plate(g, 80, 4, 170, 16, 0, 2, cell());
			}
			default -> {
			}
		}
	}

	private static void hollow(GuiGraphics g, int x1, int y1, int x2, int y2) {
		plate(g, x1, y1, x2, y2, 0, 3, hollow());
	}

	/** What the knob of a list runs in. */
	private static void groove(GuiGraphics g, int x1, int y1, int x2, int y2) {
		int middle = (x1 + x2) / 2;
		plate(g, middle - 2, y1, middle + 2, y2, 0, 2, hollow());
	}

	/** The recipe book beside a window. */
	public static Quads book(GuiGraphics g, int x, int y) {
		g.pose().pushMatrix();
		g.pose().translate(x, y);
		begin(g);
		plate(g, 0, 0, 147, 166, 0, 6, ground());
		edge(g, 0, 0, 147, 166, 0, 6, hairline());
		hollow(g, 7, 7, 140, 159);
		icon(g, "search", 11, 14, 11, theme().textMuted());
		Quads plate = end(g);
		g.pose().popMatrix();
		return plate;
	}

	/** The slot under the mouse, behind its item and once more thinly over it: panes that fill a slot hide what is behind them. */
	public static void highlight(GuiGraphics g, Slot slot, float shown, boolean over) {
		int white = over ? 0x18 : theme().light() ? 0x66 : 0x20;
		begin(g);
		cell(g, slot.x, slot.y, 0, Draw.withAlpha(0xFFFFFF, Math.round(white * shown)));
		end(g);
	}

	// ------------------------------------------------------------------ the game's sprites

	/** Who redraws a sprite of the game's windows, or null when it looks right on the client's plates as it is. */
	public static @Nullable Painter painter(String sprite) {
		if (sprite.startsWith("container/slot/")) {
			Identifier picture = Identifier.withDefaultNamespace(sprite);
			return (g, x, y, w, h, u, v, pw, ph) -> slotPicture(g, picture, x, y);
		}
		if (sprite.startsWith("container/creative_inventory/tab_")) {
			boolean top = sprite.contains("tab_top"), chosen = !sprite.contains("unselected");
			return (g, x, y, w, h, u, v, pw, ph) -> creativeTab(g, x, y, w, h, top, chosen);
		}
		boolean lit = sprite.endsWith("_highlighted"), off = sprite.contains("_disabled");
		return switch (sprite) {
			case "container/slot" -> (g, x, y, w, h, u, v, pw, ph) -> cells(g, x, y, 1, 1);
			case "container/horse/chest_slots" -> (g, x, y, w, h, u, v, pw, ph) -> cells(g, x, y, pw / 18, ph / 18);
			case "container/crafter/disabled_slot" -> (g, x, y, w, h, u, v, pw, ph) -> shut(g, x, y, w, h);
			case "container/crafter/powered_redstone" -> (g, x, y, w, h, u, v, pw, ph) -> lone(g, "zap", x + 1, y + 1, 14, DANGER);
			case "container/crafter/unpowered_redstone" -> (g, x, y, w, h, u, v, pw, ph) -> lone(g, "zap", x + 1, y + 1, 14, faint());

			case "container/furnace/burn_progress", "container/blast_furnace/burn_progress", "container/smoker/burn_progress" ->
				(g, x, y, w, h, u, v, pw, ph) -> part(g, "arrow-right", x + 4, y, 16, 0, 0, pw / (float) w, 1, theme().text());
			case "container/furnace/lit_progress", "container/blast_furnace/lit_progress", "container/smoker/lit_progress" ->
				(g, x, y, w, h, u, v, pw, ph) -> part(g, "flame", x, y, 14, 0, v / (float) h, 1, 1, WARM);
			case "container/brewing_stand/fuel_length" -> (g, x, y, w, h, u, v, pw, ph) -> bar(g, x, y, w, h, u, pw, WARM);
			case "container/brewing_stand/brew_progress" -> (g, x, y, w, h, u, v, pw, ph) -> part(g, "arrow-down", x - 2, y + 7, 14, 0, 0, 1, ph / (float) h, theme().text());
			case "container/brewing_stand/bubbles" -> (g, x, y, w, h, u, v, pw, ph) -> {
				begin(g);
				bubbles(g, x, y, v, theme().text());
				end(g);
			};

			case "container/anvil/error", "container/grindstone/error", "container/smithing/error", "container/cartography_table/error", "container/villager/out_of_stock" ->
				(g, x, y, w, h, u, v, pw, ph) -> {
					begin(g);
					plate(g, x, y, x + w, y + h, 0, 0, ground());
					icon(g, "x", x + (w - 14) / 2, y + (h - 14) / 2, 14, DANGER);
					end(g);
				};
			case "container/loom/error" -> (g, x, y, w, h, u, v, pw, ph) -> {
				begin(g);
				edge(g, x, y, x + w, y + h, gap(), 2, DANGER);
				end(g);
			};
			case "container/anvil/text_field", "container/anvil/text_field_disabled" -> (g, x, y, w, h, u, v, pw, ph) -> block(g, x, y, w, h, off ? hollow() : cell());

			case "container/enchanting_table/enchantment_slot", "container/enchanting_table/enchantment_slot_highlighted", "container/enchanting_table/enchantment_slot_disabled",
				"container/stonecutter/recipe", "container/stonecutter/recipe_highlighted", "container/loom/pattern", "container/loom/pattern_highlighted" ->
				(g, x, y, w, h, u, v, pw, ph) -> tile(g, x, y, w, h, off ? hollow() : lit ? brighter() : cell());
			case "container/stonecutter/recipe_selected", "container/loom/pattern_selected" -> (g, x, y, w, h, u, v, pw, ph) -> tile(g, x, y, w, h, chosen());

			case "container/stonecutter/scroller", "container/loom/scroller", "container/creative_inventory/scroller", "container/villager/scroller" ->
				(g, x, y, w, h, u, v, pw, ph) -> knob(g, x, y, w, h, theme().light() ? theme().accent() : theme().textDim());
			case "container/stonecutter/scroller_disabled", "container/loom/scroller_disabled", "container/creative_inventory/scroller_disabled", "container/villager/scroller_disabled" ->
				(g, x, y, w, h, u, v, pw, ph) -> knob(g, x, y, w, h, faint());
			case "container/villager/trade_arrow" -> (g, x, y, w, h, u, v, pw, ph) -> lone(g, "arrow-right", x, y, 10, theme().textDim());
			case "container/villager/trade_arrow_out_of_stock" -> (g, x, y, w, h, u, v, pw, ph) -> lone(g, "x", x, y, 10, DANGER);
			case "container/villager/experience_bar_background" -> (g, x, y, w, h, u, v, pw, ph) -> bar(g, x, y, w, h, u, pw, cell());
			case "container/villager/experience_bar_current" -> (g, x, y, w, h, u, v, pw, ph) -> bar(g, x, y, w, h, u, pw, theme().successColor());
			case "container/villager/experience_bar_result" -> (g, x, y, w, h, u, v, pw, ph) -> bar(g, x, y, w, h, u, pw, theme().text());
			case "container/inventory/effect_background", "container/inventory/effect_background_ambient" -> (g, x, y, w, h, u, v, pw, ph) -> {
				begin(g);
				plate(g, x, y, x + w, y + h, s, 5, OVER_WORLD);
				edge(g, x, y, x + w, y + h, s, 5, 0x16FFFFFF);
				end(g);
			};

			case "recipe_book/button", "recipe_book/button_highlighted" -> (g, x, y, w, h, u, v, pw, ph) -> {
				begin(g);
				plate(g, x, y, x + w, y + h, 0, 4, lit ? brighter() : cell());
				icon(g, "book-open", x + (w - 12) / 2, y + (h - 12) / 2, 12, theme().text());
				end(g);
			};
			case "recipe_book/page_forward", "recipe_book/page_forward_highlighted" -> (g, x, y, w, h, u, v, pw, ph) -> lone(g, "chevron-right", x - 1, y + 1, 14, lit ? theme().text() : theme().textDim());
			case "recipe_book/page_backward", "recipe_book/page_backward_highlighted" -> (g, x, y, w, h, u, v, pw, ph) -> lone(g, "chevron-left", x - 1, y + 1, 14, lit ? theme().text() : theme().textDim());
			case "recipe_book/filter_enabled", "recipe_book/filter_enabled_highlighted", "recipe_book/filter_disabled", "recipe_book/filter_disabled_highlighted" ->
				(g, x, y, w, h, u, v, pw, ph) -> filter(g, x, y, w, h, "hammer", !off, lit);
			case "recipe_book/furnace_filter_enabled", "recipe_book/furnace_filter_enabled_highlighted", "recipe_book/furnace_filter_disabled", "recipe_book/furnace_filter_disabled_highlighted" ->
				(g, x, y, w, h, u, v, pw, ph) -> filter(g, x, y, w, h, "flame", !off, lit);
			case "recipe_book/slot_craftable", "recipe_book/slot_many_craftable", "recipe_book/slot_uncraftable", "recipe_book/slot_many_uncraftable" ->
				(g, x, y, w, h, u, v, pw, ph) -> recipe(g, x, y, w, h, !sprite.contains("uncraftable"), sprite.contains("many"), false);
			case "recipe_book/crafting_overlay", "recipe_book/crafting_overlay_highlighted", "recipe_book/crafting_overlay_disabled", "recipe_book/crafting_overlay_disabled_highlighted",
				"recipe_book/furnace_overlay", "recipe_book/furnace_overlay_highlighted", "recipe_book/furnace_overlay_disabled", "recipe_book/furnace_overlay_disabled_highlighted" ->
				(g, x, y, w, h, u, v, pw, ph) -> recipe(g, x, y, w, h, !off, false, lit);
			case "recipe_book/overlay_recipe" -> (g, x, y, w, h, u, v, pw, ph) -> {
				begin(g);
				plate(g, x, y, x + w, y + h, 0, 5, ground());
				edge(g, x, y, x + w, y + h, 0, 5, theme().light() ? 0x30000000 : 0x30FFFFFF);
				end(g);
			};
			case "recipe_book/tab", "recipe_book/tab_selected" -> {
				boolean chosen = sprite.endsWith("_selected");
				yield (g, x, y, w, h, u, v, pw, ph) -> bookTab(g, x, y, w, h, chosen);
			}
			default -> null;
		};
	}

	/** The faint outline of what belongs into an empty slot, from the game's own picture in a colour that shows on this ground. */
	private static void slotPicture(GuiGraphics g, Identifier sprite, int x, int y) {
		int color = theme().light() ? 0xFF7C8398 : Draw.mix(cell(), theme().textMuted(), 0.7f);
		begin(g);
		Draw.mask(g, sprite, x * s, y * s, 16 * s, s, color);
		end(g);
	}

	private static int brighter() {
		return Draw.over(cell(), theme().light() ? 0x66FFFFFF : 0x1CFFFFFF);
	}

	private static int chosen() {
		return theme().light() ? theme().selected() : Draw.over(theme().selected(), 0x10FFFFFF);
	}

	private static void cells(GuiGraphics g, int x, int y, int columns, int rows) {
		begin(g);
		for (int row = 0; row < rows; row++) for (int column = 0; column < columns; column++) cell(g, x + 1 + column * 18, y + 1 + row * 18, 0, cell());
		end(g);
	}

	private static void shut(GuiGraphics g, int x, int y, int w, int h) {
		begin(g);
		plate(g, x, y, x + w, y + h, 0, 0, ground());
		edge(g, x, y, x + w, y + h, gap(), 2, cell());
		end(g);
	}

	private static void lone(GuiGraphics g, String icon, int x, int y, int size, int color) {
		begin(g);
		icon(g, icon, x, y, size, color);
		end(g);
	}

	private static void part(GuiGraphics g, String icon, int x, int y, int size, float u1, float v1, float u2, float v2, int color) {
		begin(g);
		iconPart(g, icon, x, y, size, u1, v1, u2, v2, color);
		end(g);
	}

	private static void block(GuiGraphics g, int x, int y, int w, int h, int color) {
		begin(g);
		plate(g, x, y, x + w, y + h, 0, 2, color);
		end(g);
	}

	/** One of several plates that touch each other in the game's picture. */
	private static void tile(GuiGraphics g, int x, int y, int w, int h, int color) {
		begin(g);
		plate(g, x, y, x + w, y + h, gap(), 2, color);
		end(g);
	}

	private static void knob(GuiGraphics g, int x, int y, int w, int h, int color) {
		begin(g);
		int middle = x + w / 2;
		plate(g, middle - 2, y, middle + 2, y + h, 0, 2, color);
		end(g);
	}

	private static void bar(GuiGraphics g, int x, int y, int w, int h, int from, int length, int color) {
		begin(g);
		Draw.roundPart(g, x * s, y * s, (x + w) * s, (y + h) * s, h * s / 2, (x + from) * s, (x + from + length) * s, color);
		end(g);
	}

	private static final int[][] BUBBLES = {{5, 25, 3}, {2, 19, 2}, {8, 16, 2}, {4, 11, 2}, {8, 6, 1}, {3, 2, 1}};

	/** They rise: what lies above the line at top isn't shown yet. */
	private static void bubbles(GuiGraphics g, int x, int y, int top, int color) {
		for (int[] bubble : BUBBLES) {
			if (bubble[1] + bubble[2] / 2 < top) continue;
			int r = bubble[2] + 1, cx = x + bubble[0] + 1, cy = y + bubble[1] + 1;
			Draw.outline(g, cx * s - r * s, cy * s - r * s, cx * s + r * s, cy * s + r * s, r * s, color);
		}
	}

	private static void filter(GuiGraphics g, int x, int y, int w, int h, String icon, boolean on, boolean lit) {
		begin(g);
		plate(g, x, y, x + w, y + h, 0, 4, on ? chosen() : lit ? brighter() : cell());
		icon(g, on ? "check" : "x", x + 4, y + (h - 8) / 2, 8, on ? theme().text() : theme().textDim());
		icon(g, icon, x + 13, y + (h - 10) / 2, 10, theme().text());
		end(g);
	}

	private static void recipe(GuiGraphics g, int x, int y, int w, int h, boolean craftable, boolean several, boolean lit) {
		begin(g);
		int color = craftable ? lit ? brighter() : cell() : lit ? cell() : Draw.mix(hollow(), cell(), 0.45f);
		if (several) plate(g, x + 2, y + 2, x + w, y + h, 0, 3, Draw.mix(hollow(), color, 0.6f));
		int less = several ? 2 : 0;
		plate(g, x, y, x + w - less, y + h - less, gap(), 3, color);
		if (!craftable) edge(g, x, y, x + w - less, y + h - less, gap(), 3, Draw.withAlpha(DANGER, 0x60));
		end(g);
	}

	/** The tabs lie half under the book; the chosen one covers its edge and becomes a part of it. */
	private static void bookTab(GuiGraphics g, int x, int y, int w, int h, boolean chosen) {
		begin(g);
		int right = x + w - (chosen ? 3 : 5);
		Draw.roundCorners(g, x * s, y * s + 1, right * s + (chosen ? 1 : 0), (y + h) * s - 1, 5 * s, chosen ? ground() : hollow(), true, false, true, false);
		end(g);
	}

	private static void creativeTab(GuiGraphics g, int x, int y, int w, int h, boolean top, boolean chosen) {
		begin(g);
		int above = top ? y : y + 4, below = top ? y + h - 4 : y + h;
		int inside = chosen ? 1 : 0;
		if (top) Draw.roundCorners(g, x * s + 1, above * s, (x + w) * s - 1, below * s + inside, 5 * s, chosen ? ground() : hollow(), true, true, false, false);
		else Draw.roundCorners(g, x * s + 1, above * s - inside, (x + w) * s - 1, below * s, 5 * s, chosen ? ground() : hollow(), false, false, true, true);
		end(g);
	}

	/** The number of the recipe book's page, around the middle it has in the game. */
	public static void page(GuiGraphics g, Font font, Component text, int x, int y) {
		var own = WindowTitle.onGround(text, hollow(), theme().textDim());
		g.drawString(font, own, x + (font.width(text) - font.width(own)) / 2, y, theme().textDim(), false);
	}

	/** The words and numbers of the enchanting table's offers, which the game colours for parchment. */
	public static int offerText(int color) {
		return switch (color) {
			case 0xFF685E4A -> theme().textDim();
			case 0xFFFFFF80 -> theme().text();
			case 0xFF342F25 -> theme().textMuted();
			default -> color;
		};
	}
}
