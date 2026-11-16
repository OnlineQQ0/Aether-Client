package dev.aether.ui;

import dev.aether.config.ConfigManager;
import dev.aether.config.Theme;
import dev.aether.input.Bind;
import dev.aether.modules.FastUse;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Step 1: pick an item - from your inventory (including armor and offhand) or from every item in the game.
 * Step 2: choose what to do with it, which hand, shift, whether to put it back, and the bind.
 * The rule matches the item (exactly, when picked from the inventory), not the slot.
 */
public class ItemPickerScreen extends Screen {
	private static final int SLOT = 20;

	private final Screen parent;
	private final FastUse module;
	private final HitList hits = new HitList();
	private final Widgets w = new Widgets(hits);
	private final TextField search = new TextField(40, c -> c >= 32 && c != 127, s -> scroll = 0);
	private final List<ItemStack> allItems = new ArrayList<>();
	private final List<String> allNames = new ArrayList<>();
	private final FastUse.Entry entry = new FastUse.Entry();

	private boolean allTab;
	private double scroll;
	private int maxScroll;
	private float scale = 1;

	public ItemPickerScreen(Screen parent, FastUse module) {
		super(Component.literal("Add item"));
		this.parent = parent;
		this.module = module;
		for (Item item : BuiltInRegistries.ITEM) {
			if (item == Items.AIR) continue;
			ItemStack stack = new ItemStack(item);
			allItems.add(stack);
			allNames.add(stack.getHoverName().getString().toLowerCase(Locale.ROOT));
		}
	}

	private static Theme t() {
		return ConfigManager.THEME;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void onClose() {
		minecraft.setScreen(parent);
	}

	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
		if (minecraft.level == null) {
			super.renderBackground(g, mouseX, mouseY, delta);
			return;
		}
		if (t().blur) renderBlurredBackground(g);
		g.fillGradient(0, 0, width, height, 0xAA050510, 0xDD050510);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		super.render(g, mouseX, mouseY, delta);
		scale = AetherScreen.menuScale(width, height);
		int vw = (int) (width / scale), vh = (int) (height / scale);
		w.beginFrame();
		hits.begin(mouseX / scale, mouseY / scale);
		Draw.pixelScale = (float) minecraft.getWindow().getGuiScale() * scale;
		g.pose().pushMatrix();
		g.pose().scale(scale, scale);

		int pw = Math.min(vw - 16, 420), ph = Math.min(vh - 16, 400);
		int x1 = (vw - pw) / 2, y1 = (vh - ph) / 2, x2 = x1 + pw, y2 = y1 + ph;
		Draw.panel(g, x1, y1, x2, y2, t().radius + 3, t().bg(), t().border());
		Draw.label(g, "FastUse  /  " + L.ui("fu.add", "Add item"), x1 + 16, y1 + 14, t().accent());
		boolean ready = entry.item != Items.AIR;
		Draw.scaledBold(g, ready ? L.ui("picker.step2", "Choose action & key") : L.ui("picker.step1", "Choose an item"), x1 + 16, y1 + 25, 1.5f, t().text());
		boolean closeHover = hits.hovered(x2 - 24, y1 + 10, x2 - 8, y1 + 26);
		Draw.icon(g, "x", x2 - 22, y1 + 13, 11, closeHover ? t().text() : t().textDim());
		hits.add(x2 - 26, y1 + 8, x2 - 6, y1 + 28, (mx, my, b) -> onClose());

		// tabs
		int ty = y1 + 48;
		String invTab = L.ui("picker.inventory", "Inventory"), allTabName = L.ui("picker.all", "All items");
		w.segmented(g, x1 + 16, ty, 170, 18, List.of(invTab, allTabName), allTab ? allTabName : invTab, v -> {
			allTab = v.equals(allTabName);
			scroll = 0;
		});
		if (allTab) {
			int sx = x1 + 194, sw = x2 - 16 - sx;
			Draw.panel(g, sx, ty, sx + sw, ty + 18, t().radius, t().card(), search.focused ? t().accent() : t().border());
			Draw.icon(g, "search", sx + 6, ty + 4, 10, t().textDim());
			search.render(g, sx + 20, ty + 5, sw - 26, L.ui("picker.search", "Search items..."), t().text(), t().textMuted(), t().accent());
			hits.add(sx, ty, sx + sw, ty + 18, (mx, my, b) -> search.focused = true);
		}

		int ay1 = ty + 26, ay2 = y2 - 150;
		if (allTab) drawAllItems(g, x1 + 16, ay1, x2 - 16, ay2);
		else drawInventory(g, x1 + 16, ay1, x2 - 16, ay2);

		drawConfigure(g, x1 + 16, ay2 + 10, x2 - 16, y2 - 14);
		g.pose().popMatrix();
		hits.end();
	}

	private void slot(GuiGraphics g, int x, int y, ItemStack stack, String emptyHint) {
		boolean hover = hits.hovered(x, y, x + SLOT - 2, y + SLOT - 2);
		ItemStack template = entry.template();
		boolean selected = !stack.isEmpty() && (template != null && !allTab ? FastUse.sameItem(stack, template) : stack.is(entry.item));
		Draw.panel(g, x, y, x + SLOT - 2, y + SLOT - 2, 3, selected ? t().accent(0x50) : hover ? t().border() : t().card(), selected ? t().accent() : t().border());
		if (stack.isEmpty()) {
			if (emptyHint != null) Draw.icon(g, emptyHint, x + 4, y + 4, 10, t().textMuted());
			return;
		}
		g.renderItem(stack, x + 1, y + 1);
		g.renderItemDecorations(Draw.font(), stack, x + 1, y + 1);
		if (hover) g.setTooltipForNextFrame(Draw.font(), stack, (int) (hits.mouseX * scale), (int) (hits.mouseY * scale));
		hits.add(x, y, x + SLOT - 2, y + SLOT - 2, (mx, my, b) -> {
			if (allTab) {
				entry.item = stack.getItem();
				entry.clearTemplate();
			} else {
				entry.setTemplate(stack);
			}
		});
	}

	private void drawInventory(GuiGraphics g, int x1, int y1, int x2, int y2) {
		Inventory inv = minecraft.player == null ? null : minecraft.player.getInventory();
		int total = SLOT + 14 + 9 * SLOT;
		int ox = x1 + Math.max(0, (x2 - x1 - total) / 2);
		if (inv == null) {
			Draw.textCenter(g, L.ui("picker.no_world", "Join a world to pick from your inventory"), (x1 + x2) / 2, y1 + 30, t().textMuted());
			return;
		}

		Draw.label(g, L.ui("picker.armor", "Armor"), ox, y1, t().textMuted());
		EquipmentSlot[] armor = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
		for (int i = 0; i < 4; i++) slot(g, ox, y1 + 10 + i * SLOT, minecraft.player.getItemBySlot(armor[i]), "shield-check");
		Draw.label(g, L.ui("picker.offhand", "Offhand"), ox, y1 + 14 + 4 * SLOT, t().textMuted());
		slot(g, ox, y1 + 24 + 4 * SLOT, minecraft.player.getOffhandItem(), "shield-plus");

		int gx = ox + SLOT + 14;
		Draw.label(g, L.ui("picker.inventory", "Inventory"), gx, y1, t().textMuted());
		for (int row = 0; row < 3; row++) {
			for (int col = 0; col < 9; col++) slot(g, gx + col * SLOT, y1 + 10 + row * SLOT, inv.getItem(9 + row * 9 + col), null);
		}
		int hy = y1 + 10 + 3 * SLOT + 8;
		Draw.label(g, L.ui("picker.hotbar", "Hotbar"), gx, hy, t().textMuted());
		for (int col = 0; col < 9; col++) slot(g, gx + col * SLOT, hy + 10, inv.getItem(col), null);
	}

	private void drawAllItems(GuiGraphics g, int x1, int y1, int x2, int y2) {
		String q = search.value.trim().toLowerCase(Locale.ROOT);
		List<ItemStack> shown = new ArrayList<>();
		for (int i = 0; i < allItems.size(); i++) {
			if (q.isEmpty() || allNames.get(i).contains(q)) shown.add(allItems.get(i));
		}
		int cols = Math.max(1, (x2 - x1) / SLOT);
		int ox = x1 + (x2 - x1 - cols * SLOT) / 2;
		int rows = (shown.size() + cols - 1) / cols;
		maxScroll = Math.max(0, rows * SLOT - (y2 - y1));
		scroll = Mth.clamp(scroll, 0, maxScroll);

		g.enableScissor(x1, y1, x2, y2);
		hits.clip(x1, y1, x2, y2);
		int startRow = (int) (scroll / SLOT);
		for (int i = startRow * cols; i < shown.size(); i++) {
			int row = i / cols, col = i % cols;
			int y = y1 + row * SLOT - (int) scroll;
			if (y > y2) break;
			slot(g, ox + col * SLOT, y, shown.get(i), null);
		}
		hits.unclip();
		g.disableScissor();
		if (shown.isEmpty()) Draw.textCenter(g, L.ui("picker.nothing", "Nothing found"), (x1 + x2) / 2, y1 + 20, t().textMuted());
		hits.scroll(x1, y1, x2, y2, a -> scroll = Mth.clamp(scroll - a * SLOT * 2, 0, maxScroll));
	}

	private void drawConfigure(GuiGraphics g, int x1, int y1, int x2, int y2) {
		g.fill(x1, y1 - 5, x2, y1 - 4, t().border());
		boolean ready = entry.item != Items.AIR;
		if (ready) {
			ItemStack stack = entry.display();
			g.renderItem(stack, x1, y1);
			if (hits.hovered(x1, y1, x1 + 16, y1 + 16)) g.setTooltipForNextFrame(Draw.font(), stack, (int) (hits.mouseX * scale), (int) (hits.mouseY * scale));
			int chipsW = 0;
			if (entry.hasTemplate()) {
				// exact / fallback chips on the right of the name
				int cw = Math.min(150, (x2 - x1) / 4);
				chipsW = cw * 2 + 8;
				int cx = x2 - chipsW + 4;
				smallChip(g, cx, y1, cw, L.ui("fu.exact", "Exact item"), true, entry.exact, () -> entry.exact = !entry.exact);
				smallChip(g, cx + cw + 4, y1, cw, L.ui("fu.fallback", "Else any of type"), entry.exact, entry.fallback, () -> entry.fallback = !entry.fallback);
				if (hits.hovered(cx, y1, x2, y1 + 16)) g.setTooltipForNextFrame(Draw.font(), Draw.c(L.ui("fu.exact.hint", "Exact: same name, enchantments and head skin (durability ignored). Else any of type: if the exact item is gone, take any item of this type.")), (int) (hits.mouseX * scale), (int) (hits.mouseY * scale));
			}
			Draw.bold(g, Draw.ellipsize(stack.getHoverName().getString(), x2 - x1 - 24 - chipsW), x1 + 20, y1 + 4, t().text());
		} else {
			Draw.text(g, L.ui("picker.none", "No item selected"), x1, y1 + 4, t().textMuted());
		}

		// action
		int y = y1 + 22;
		Draw.label(g, L.ui("picker.action", "Action"), x1, y, t().textMuted());
		y += 10;
		FastUse.Action[] actions = FastUse.Action.values();
		int gap = 4, bw = (x2 - x1 - gap * (actions.length - 1)) / actions.length;
		for (int i = 0; i < actions.length; i++) {
			FastUse.Action a = actions[i];
			int bx = x1 + i * (bw + gap);
			boolean sel = a == entry.action;
			boolean hover = hits.hovered(bx, y, bx + bw, y + 18);
			if (sel) Draw.selection(g, bx, y, bx + bw, y + 18, t().radius, t().card(), 1.1f);
			else Draw.panel(g, bx, y, bx + bw, y + 18, t().radius, hover ? t().border() : t().card(), t().border());
			Draw.textCenter(g, Draw.ellipsize(AetherScreen.actionLabel(a), bw - 6), bx + bw / 2, y + 5, sel ? t().text() : t().textDim());
			hits.add(bx, y, bx + bw, y + 18, (mx, my, b) -> entry.action = a);
		}
		y += 22;
		Draw.scaled(g, Draw.ellipsize(AetherScreen.actionHint(entry.action), x2 - x1, 0.85f), x1, y, 0.85f, t().textDim(), false);
		y += 12;

		// options
		Draw.label(g, L.ui("picker.options", "Options"), x1, y, t().textMuted());
		y += 10;
		int third = (x2 - x1 - 8) / 3;
		boolean uses = entry.action.uses();
		option(g, x1, y, third, entry.offhand ? "shield-plus" : "user", entry.offhand ? L.ui("fu.offhand", "Offhand") : L.ui("fu.mainhand", "Main hand"),
			entry.action != FastUse.Action.EQUIP, true, () -> entry.offhand = !entry.offhand);
		option(g, x1 + third + 4, y, third, "arrow-big-up", L.ui("picker.shift", "Hold Shift"), uses, entry.sneak, () -> entry.sneak = !entry.sneak);
		option(g, x1 + 2 * (third + 4), y, x2 - x1 - 2 * (third + 4), "undo-2", L.ui("picker.return", "Put back after"), entry.action.canReturn(), entry.returnAfter, () -> entry.returnAfter = !entry.returnAfter);

		// key + buttons
		int ky = y2 - 20;
		Draw.text(g, L.ui("picker.key", "Key"), x1, ky + 6, t().textDim());
		int kx = x1 + Draw.width(L.ui("picker.key", "Key")) + 8;
		w.bindBox(g, kx, ky, 120, 20, "picker", entry.bind, v -> entry.bind = v);
		String cancel = L.ui("picker.cancel", "Cancel"), add = L.ui("picker.add", "Add");
		w.button(g, x2 - 160, ky, 76, 20, cancel, false, this::onClose);
		if (ready) {
			w.button(g, x2 - 78, ky, 78, 20, add, true, this::add);
		} else {
			Draw.panel(g, x2 - 78, ky, x2, ky + 20, t().radius, t().card(), t().border());
			Draw.textCenter(g, add, x2 - 39, ky + 6, t().textMuted());
		}
	}

	private void smallChip(GuiGraphics g, int x, int y, int width, String text, boolean available, boolean on, Runnable flip) {
		boolean hover = available && hits.hovered(x, y, x + width, y + 16);
		if (on && available) Draw.selection(g, x, y, x + width, y + 16, t().radius, t().card(), 1f);
		else Draw.panel(g, x, y, x + width, y + 16, t().radius, !available ? Draw.alpha(t().card(), 0.4f) : hover ? t().border() : t().card(), t().border());
		int color = !available ? t().textMuted() : on ? t().text() : t().textDim();
		Draw.icon(g, on ? "check" : "x", x + 5, y + 3, 10, color);
		Draw.text(g, Draw.ellipsize(text, width - 22), x + 18, y + 4, color);
		if (available) hits.add(x, y, x + width, y + 16, (mx, my, b) -> flip.run());
	}

	/** Toggle chip with an icon; the first one (hand) switches between two states instead of on/off. */
	private void option(GuiGraphics g, int x, int y, int width, String icon, String text, boolean available, boolean on, Runnable flip) {
		boolean hover = available && hits.hovered(x, y, x + width, y + 20);
		if (on && available) Draw.selection(g, x, y, x + width, y + 20, t().radius, t().card(), 1f);
		else Draw.panel(g, x, y, x + width, y + 20, t().radius, !available ? Draw.alpha(t().card(), 0.4f) : hover ? t().border() : t().card(), t().border());
		int color = !available ? t().textMuted() : on ? t().text() : t().textDim();
		Draw.icon(g, icon, x + 6, y + 5, 10, color);
		Draw.text(g, Draw.ellipsize(text, width - 24), x + 20, y + 6, color);
		if (available) hits.add(x, y, x + width, y + 20, (mx, my, b) -> flip.run());
	}

	private void add() {
		module.entries.add(entry);
		ConfigManager.markDirty();
		onClose();
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (w.capturingBind != null) {
			if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) w.cancelCapture();
			else w.finishCapture(Bind.mouse(event.button()));
			return true;
		}
		search.focused = false;
		hits.click(event.x() / scale, event.y() / scale, event.button());
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (hits.dragging != null) hits.dragging.drag(event.x() / scale, event.y() / scale);
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		hits.dragging = null;
		return true;
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
		return hits.scrollAt(mx / scale, my / scale, vertical);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		w.swallowChar = false;
		if (w.capturingBind != null) {
			w.swallowChar = true;
			int key = event.key();
			if (key == GLFW.GLFW_KEY_ESCAPE) w.cancelCapture();
			else if (key == GLFW.GLFW_KEY_BACKSPACE || key == GLFW.GLFW_KEY_DELETE) w.finishCapture(Bind.NONE);
			else w.finishCapture(key);
			return true;
		}
		if (search.focused) return search.keyPressed(event);
		return super.keyPressed(event);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (w.swallowChar) {
			w.swallowChar = false;
			return true;
		}
		if (search.focused) return search.charTyped(event);
		if (allTab && event.codepoint() > 32) {
			search.focused = true;
			return search.charTyped(event);
		}
		return false;
	}
}
