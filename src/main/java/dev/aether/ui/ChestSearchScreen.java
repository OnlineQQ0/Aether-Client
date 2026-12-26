package dev.aether.ui;

import dev.aether.chests.Find;
import dev.aether.config.ConfigManager;
import dev.aether.config.Theme;
import dev.aether.input.Bind;
import dev.aether.modules.ChestMemory;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Everything that lies in the remembered containers of this world; a click shows the way to it. */
public final class ChestSearchScreen extends Screen {
	private static final int CELL = 20, TILE = 18, PAD = 8, FIELD = 18, GAP = 6, BAR = 9, THUMB = 3;
	private static final int DIRECTIONS = 4;
	private static final float SMALL = 0.75f;

	private final ChestMemory memory;
	/** The window it was opened from, to go back to; null for the world. */
	private final Screen from;
	/** The key that opened it, until it is let go: held down it would go on into the field. */
	private int held;

	private final TextField query = new TextField(60, c -> c >= ' ' && c != 127, text -> filter());
	private CompletableFuture<List<Find>> loading;
	private List<Find> finds, shown = List.of();
	private String count = "";
	/** Icons of the cells in view. */
	private Map<Find, ItemIcon> icons = new HashMap<>();
	private int iconsFrom = -1;
	private List<Find> iconsOf;

	private int columns, rows, left, top, right, bottom, gridX, gridY;
	/** In units from the top of the list: where it stands and where it glides to. */
	private double scroll, target;
	private long glidedAt;
	/** Where the slider was taken hold of, from its top; -1 while it isn't held. */
	private double grip = -1;

	private Find hovered;
	private List<Component> directions, tooltip;
	/** The game empties the result slot when the inventory's window goes away, though what it is made of stays. */
	private final ItemStack crafted;

	public ChestSearchScreen(ChestMemory memory, Screen from, int key) {
		super(Component.literal(L.tr("aether.chests.search", "Find things")));
		this.memory = memory;
		this.from = from;
		this.held = key;
		crafted = from instanceof InventoryScreen inventory ? inventory.getMenu().getResultSlot().getItem() : ItemStack.EMPTY;
		query.focused = true;
	}

	private static Theme t() {
		return ConfigManager.THEME;
	}

	@Override
	protected void init() {
		columns = Mth.clamp((width - 40 - PAD * 2 - BAR) / CELL, 6, 12);
		rows = Mth.clamp((height - 40 - PAD * 2 - FIELD - GAP) / CELL, 3, 8);
		int wide = PAD * 2 + columns * CELL - (CELL - TILE) + BAR, high = PAD * 2 + FIELD + GAP + rows * CELL - (CELL - TILE);
		left = (width - wide) / 2;
		top = (height - high) / 2;
		right = left + wide;
		bottom = top + high;
		gridX = left + PAD;
		gridY = top + PAD + FIELD + GAP;
		target = Mth.clamp(target, 0, furthest());
		iconsFrom = -1;
		if (loading == null) loading = memory.finds();
	}

	private void filter() {
		if (finds == null) return;
		shown = Find.matching(finds, query.value);
		count = query.value.isBlank() ? "" : Integer.toString(shown.size());
		scroll = target = 0;
	}

	@Override
	public void tick() {
		// asked too early, right after entering the world
		if (loading == null) loading = memory.finds();
		// the tooltip follows Shift and whatever else other mods show on it
		tooltip = null;
		if (minecraft.getOverlay() == null) return;
		// a resource pack is being loaded: the icons are made of the old one's pictures
		icons.clear();
		iconsFrom = -1;
	}

	// ------------------------------------------------------------------ the list

	private int furthest() {
		int all = (shown.size() + columns - 1) / columns;
		return Math.max(0, (all - rows) * CELL);
	}

	private int gridBottom() {
		return gridY + rows * CELL - (CELL - TILE);
	}

	private void scrollBy(double by) {
		target = Mth.clamp(target + by, 0, furthest());
	}

	private void glide() {
		long now = Util.getMillis();
		float passed = (now - glidedAt) / 1000f;
		glidedAt = now;
		scroll += (target - scroll) * (t().animations && grip < 0 ? 1 - Math.exp(-passed * 20) : 1);
		if (Math.abs(target - scroll) < 0.3) scroll = target;
	}

	private Find findAt(double mx, double my) {
		if (!Draw.inside(mx, my, gridX, gridY, gridX + columns * CELL, gridBottom())) return null;
		int column = (int) (mx - gridX) / CELL, row = (int) ((my - gridY + scroll) / CELL);
		int index = row * columns + column;
		return index < shown.size() ? shown.get(index) : null;
	}

	/** The models of the cells in view, found anew only when others come into it. */
	private void prepareIcons(int first, int last) {
		if (first == iconsFrom && shown == iconsOf) return;
		Map<Find, ItemIcon> before = icons;
		icons = new HashMap<>();
		for (int i = first; i < last; i++) {
			Find find = shown.get(i);
			ItemIcon icon = before.get(find);
			icons.put(find, icon == null ? new ItemIcon(find.stack) : icon);
		}
		iconsFrom = first;
		iconsOf = shown;
	}

	// ------------------------------------------------------------------ drawing

	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
		if (t().blur) renderBlurredBackground(g);
		g.fillGradient(0, 0, width, height, 0x90050510, 0xB0050510);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		if (finds == null && loading != null && loading.isDone()) {
			finds = loading.join();
			filter();
		}
		glide();
		Draw.pixelScale = (float) minecraft.getWindow().getGuiScale();
		Draw.fade = 1;
		Draw.begin(g);
		Draw.menuPanel(g, left, top, right, bottom);
		Draw.glassPlate(g, left + PAD, top + PAD, right - PAD, top + PAD + FIELD, 1, t().inset());
		Draw.icon(g, "search", left + PAD + 6, top + PAD + 4, 10, t().textDim());
		Draw.end(g);
		int textX = left + PAD + 21, textY = top + PAD + 5, countX = right - PAD - 7;
		query.render(g, textX, textY, countX - textX - 26, "", t().text(), t().textMuted(), t().accent());
		if (query.value.isEmpty()) Draw.text(g, getTitle().getString(), textX + 3, textY, t().textMuted());
		if (!count.isEmpty()) Draw.textRight(g, count, countX, textY, t().textDim());
		if (shown.isEmpty()) {
			if (finds == null) return;
			String nothing = finds.isEmpty() ? L.tr("aether.chests.empty", "Nothing remembered yet") : L.ui("picker.nothing", "Nothing found");
			Draw.textCenter(g, nothing, width / 2, (gridY + bottom) / 2 - 8, t().textMuted());
			return;
		}
		Find under = grip < 0 ? findAt(mouseX, mouseY) : null;
		drawGrid(g, under);
		drawSlider(g, mouseX, mouseY);
		if (under != null) drawTooltip(g, under, mouseX, mouseY);
	}

	private void drawGrid(GuiGraphics g, Find under) {
		int offset = (int) Math.round(scroll), first = offset / CELL * columns;
		int last = Math.min(shown.size(), first + (rows + 1) * columns);
		prepareIcons(first, last);
		g.enableScissor(gridX - 1, gridY - 1, gridX + columns * CELL, gridBottom() + 1);
		int tile = t().light() ? 0x0E000000 : 0x0BFFFFFF;
		Draw.begin(g, (last - first) * 8);
		for (int i = first; i < last; i++) {
			int x = x(i), y = y(i, offset);
			if (shown.get(i) == under) Draw.glassPlate(g, x, y, x + TILE, y + TILE, 1, t().inset());
			else Draw.round(g, x, y, x + TILE, y + TILE, 3, tile);
		}
		Draw.end(g);
		for (int i = first; i < last; i++) icons.get(shown.get(i)).draw(g, x(i) + 1, y(i, offset) + 1);
		drawAmounts(g, first, last, offset);
		g.disableScissor();
	}

	/** White with a shadow like the game's own; on the pale tiles of the light theme a dark one on a tag of their own colour. */
	private void drawAmounts(GuiGraphics g, int first, int last, int offset) {
		boolean light = t().light();
		if (light) {
			Draw.begin(g, (last - first) * 8);
			for (int i = first; i < last; i++) {
				int x2 = x(i) + TILE, y2 = y(i, offset) + TILE;
				Draw.round(g, x2 - (int) Math.ceil(Draw.width(shown.get(i).amount) * SMALL) - 2, y2 - 7, x2, y2, 2, 0xC4ECECF0);
			}
			Draw.end(g);
		}
		for (int i = first; i < last; i++) {
			String amount = shown.get(i).amount;
			float wide = (light ? Draw.width(amount) : Draw.shadowedWidth(amount)) * SMALL;
			Draw.scaled(g, amount, x(i) + TILE - 1 - wide, y(i, offset) + TILE - 7, SMALL, light ? t().text() : 0xFFFFFFFF, !light);
		}
	}

	private int x(int index) {
		return gridX + index % columns * CELL;
	}

	private int y(int index, int offset) {
		return gridY + index / columns * CELL - offset;
	}

	// ------------------------------------------------------------------ the slider

	private int thumbHeight() {
		int track = gridBottom() - gridY;
		return Math.max(16, track * track / (track + furthest()));
	}

	private double thumbY() {
		return gridY + (gridBottom() - gridY - thumbHeight()) * scroll / furthest();
	}

	private void drawSlider(GuiGraphics g, int mouseX, int mouseY) {
		if (furthest() == 0) return;
		int x = right - PAD - THUMB, y = (int) Math.round(thumbY());
		float lit = Draw.eased(this, grip >= 0 || overSlider(mouseX, mouseY));
		Draw.begin(g);
		Draw.round(g, x, gridY, x + THUMB, gridBottom(), 1, t().light() ? 0x14000000 : 0x60050509);
		Draw.round(g, x, y, x + THUMB, y + thumbHeight(), 1, Draw.mix(Draw.alpha(t().textMuted(), 0.7f), t().accent(), lit));
		Draw.end(g);
	}

	private boolean overSlider(double mx, double my) {
		return furthest() > 0 && Draw.inside(mx, my, right - PAD - THUMB - 3, gridY, right - 2, gridBottom());
	}

	private void slideTo(double my) {
		int room = gridBottom() - gridY - thumbHeight();
		target = scroll = Mth.clamp((my - grip - gridY) / room, 0, 1) * furthest();
	}

	// ------------------------------------------------------------------ the tooltip

	private void drawTooltip(GuiGraphics g, Find find, int mouseX, int mouseY) {
		if (find != hovered) {
			hovered = find;
			directions = memory.directions(find, DIRECTIONS);
			tooltip = null;
		}
		if (tooltip == null) {
			tooltip = new ArrayList<>(getTooltipFromItem(minecraft, find.stack));
			tooltip.addAll(directions);
		}
		g.setTooltipForNextFrame(font, tooltip, find.stack.getTooltipImage(), mouseX, mouseY, find.stack.get(DataComponents.TOOLTIP_STYLE));
	}

	// ------------------------------------------------------------------ input

	@Override
	public boolean mouseClicked(MouseButtonEvent click, boolean twice) {
		if (overSlider(click.x(), click.y())) {
			double into = click.y() - thumbY();
			grip = into >= 0 && into < thumbHeight() ? into : thumbHeight() / 2.0;
			slideTo(click.y());
			return true;
		}
		Find find = findAt(click.x(), click.y());
		if (find == null) return super.mouseClicked(click, twice);
		memory.follow(find);
		// the way there begins in the world, not in the chest it was looked up from
		if (from instanceof AbstractContainerScreen<?>) minecraft.player.closeContainer();
		else minecraft.setScreen(null);
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent click, double dx, double dy) {
		if (grip < 0) return super.mouseDragged(click, dx, dy);
		slideTo(click.y());
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent click) {
		grip = -1;
		return super.mouseReleased(click);
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double sideways, double amount) {
		scrollBy(-amount * CELL * 2);
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent key) {
		if (key.key() == held) return true;
		held = Bind.NONE;
		switch (key.key()) {
			case GLFW.GLFW_KEY_ESCAPE -> {
				if (query.value.isEmpty()) onClose();
				else {
					query.set("");
					filter();
				}
			}
			case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
			}
			case GLFW.GLFW_KEY_UP -> scrollBy(-CELL);
			case GLFW.GLFW_KEY_DOWN -> scrollBy(CELL);
			case GLFW.GLFW_KEY_PAGE_UP -> scrollBy(-rows * CELL);
			case GLFW.GLFW_KEY_PAGE_DOWN -> scrollBy(rows * CELL);
			default -> query.keyPressed(key);
		}
		return true;
	}

	@Override
	public boolean keyReleased(KeyEvent key) {
		if (key.key() == held) held = Bind.NONE;
		return super.keyReleased(key);
	}

	@Override
	public boolean charTyped(CharacterEvent typed) {
		return held != Bind.NONE || query.charTyped(typed);
	}

	@Override
	public void onClose() {
		minecraft.setScreen(from);
		if (!crafted.isEmpty()) ((InventoryScreen) from).getMenu().getResultSlot().set(crafted);
	}

	/** A portal closes windows, but it wouldn't tell the server about the container behind this one. */
	@Override
	public boolean isAllowedInPortal() {
		return true;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
