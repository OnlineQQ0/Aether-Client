package dev.aether.ui;

import dev.aether.config.ConfigManager;
import dev.aether.config.Theme;
import dev.aether.module.ModuleManager;
import dev.aether.modules.ItemHud;
import dev.aether.modules.ItemHud.Box;
import dev.aether.modules.ItemHud.Group;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.renderer.RenderPipelines;

import java.util.ArrayList;
import java.util.List;

/**
 * Moving the HUD groups around: drag a group (it snaps to the screen edges and centre), Shift+drag an element
 * out of its group or into another, right-click a group for its options, scroll over one to scale it. Runs in
 * the full HUD editor screen and, while the chat is open, over the live HUD.
 */
public final class HudEditor {
	private static final int SNAP = 5;
	private static final int ROW = 15, MENU_W = 150;

	private final Minecraft mc = Minecraft.getInstance();
	private final ItemHud hud = ModuleManager.ITEM_HUD;
	/** In the chat only the groups showing something can be grabbed, and the editor's own buttons are hidden. */
	private final boolean inChat;
	/** Called by the "Done" button of the full editor. */
	private Runnable onDone = () -> {
	};

	private int width, height;
	private List<Box> boxes = new ArrayList<>();
	private int laidOutTick = -1;
	private Group dragGroup;
	private double grabX, grabY;
	private boolean snappedX, snappedY;
	private String dragItem;
	private Group dragFrom;
	private ItemHud.Cell dragCell;
	private Group menuGroup;
	private int menuX, menuY;
	private boolean showHints;
	private int[] doneRect, resetRect, helpRect;

	public HudEditor(boolean inChat) {
		this.inChat = inChat;
	}

	public HudEditor onDone(Runnable onDone) {
		this.onDone = onDone;
		return this;
	}

	private static Theme t() {
		return ConfigManager.THEME;
	}

	/** Hooks an editor onto every chat screen while the item HUD is on. */
	public static void installInChat() {
		ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
			if (!(screen instanceof ChatScreen)) return;
			HudEditor editor = new HudEditor(true);
			ScreenEvents.afterRender(screen).register((s, g, mx, my, delta) -> {
				if (editor.active()) editor.render(g, mx, my, s.width, s.height);
			});
			ScreenMouseEvents.allowMouseClick(screen).register((s, e) -> !editor.active() || !editor.mouseClicked(e.x(), e.y(), e.button(), e.hasShiftDown()));
			ScreenMouseEvents.allowMouseDrag(screen).register((s, e, dx, dy) -> !editor.active() || !editor.mouseDragged(e.x(), e.y()));
			ScreenMouseEvents.allowMouseRelease(screen).register((s, e) -> !editor.active() || !editor.mouseReleased(e.x(), e.y()));
			ScreenMouseEvents.allowMouseScroll(screen).register((s, mx, my, h2, v) -> !editor.active() || !editor.mouseScrolled(mx, my, v));
			ScreenEvents.remove(screen).register(s -> {
				if (editor.changed) ConfigManager.markDirty();
			});
		});
	}

	private boolean changed;

	private boolean active() {
		return hud.isEnabled() && mc.player != null && (!inChat || hud.editInChat());
	}

	private Box boxAt(double x, double y) {
		if (inChat && ChatSearch.covers(x, y)) return null;
		for (int i = boxes.size() - 1; i >= 0; i--) {
			Box b = boxes.get(i);
			if (x >= b.x() - 2 && x < b.x() + b.w() + 2 && y >= b.y() - 2 && y < b.y() + b.h() + 2) return b;
		}
		return null;
	}

	/** Index of the cell under the point in a box, or -1. */
	private static int cellAt(Box b, double x, double y) {
		float s = b.group().scale;
		double lx = (x - b.x()) / s - b.pad(), ly = (y - b.y()) / s - b.pad();
		for (int i = 0; i < b.rects().size(); i++) {
			int[] r = b.rects().get(i);
			if (lx >= r[0] - 2 && lx < r[0] + r[2] + 3 && ly >= r[1] - 1 && ly < r[1] + r[3] + 2) return i;
		}
		return -1;
	}

	/** Where in the target group a dropped element goes: before the first cell whose middle is past the mouse. */
	private static int insertIndex(Box b, double x, double y) {
		float s = b.group().scale;
		double lx = (x - b.x()) / s - b.pad(), ly = (y - b.y()) / s - b.pad();
		for (int i = 0; i < b.rects().size(); i++) {
			int[] r = b.rects().get(i);
			double mid = b.group().vertical ? r[1] + r[3] / 2.0 : r[0] + r[2] / 2.0;
			if ((b.group().vertical ? ly : lx) < mid) return b.group().items.indexOf(b.cells().get(i).id());
		}
		return b.group().items.size();
	}

	public void render(GuiGraphics g, int mx, int my, int width, int height) {
		this.width = width;
		this.height = height;
		Draw.pixelScale = (float) mc.getWindow().getGuiScale();
		Draw.fade = 1;
		// the full editor also shows empty elements, so they can be placed; the chat shows the HUD as it is
		boolean moving = dragGroup != null || dragItem != null || menuGroup != null;
		int tick = mc.player.tickCount;
		if (!inChat || moving || tick != laidOutTick) boxes = hud.layout(width, height, !inChat);
		laidOutTick = tick;

		if (dragGroup != null) {
			if (snappedX) g.fill(width / 2, 0, width / 2 + 1, height, t().accent(0x90));
			if (snappedY) g.fill(0, height / 2, width, height / 2 + 1, t().accent(0x90));
		}

		Box hover = dragItem == null && menuGroup == null ? boxAt(mx, my) : null;
		Box dropTarget = dragItem != null ? boxAt(mx, my) : null;
		for (Box b : boxes) {
			// the HUD itself is drawn under the chat already
			if (!inChat) hud.draw(g, b);
			boolean active = b == hover || b.group() == dragGroup || b == dropTarget || b.group() == menuGroup;
			if (active || !inChat || dragItem != null) {
				Draw.outline(g, b.x() - 2, b.y() - 2, b.x() + b.w() + 2, b.y() + b.h() + 2, 3, active ? t().accent(0xE0) : 0x70FFFFFF);
			}
			if (b.group() == dragFrom && dragItem != null) {
				int i = b.cells().indexOf(dragCell);
				if (i >= 0) {
					int[] r = b.rects().get(i);
					float s = b.group().scale;
					int x = b.x() + Math.round((b.pad() + r[0]) * s), y = b.y() + Math.round((b.pad() + r[1]) * s);
					g.fill(x, y, x + Math.round(r[2] * s), y + Math.round(r[3] * s), 0x90000000);
				}
			}
		}
		if (hover != null && dragGroup == null) {
			int i = cellAt(hover, mx, my);
			if (i >= 0 && hover.cells().size() > 1) {
				int[] r = hover.rects().get(i);
				float s = hover.group().scale;
				int x = hover.x() + Math.round((hover.pad() + r[0]) * s), y = hover.y() + Math.round((hover.pad() + r[1]) * s);
				Draw.outline(g, x - 1, y - 1, x + Math.round(r[2] * s) + 1, y + Math.round(r[3] * s) + 1, 2, 0x50FFFFFF);
			}
		}

		if (dragItem != null && dragCell != null) {
			int x = mx - 8, y = my - 8;
			Draw.round(g, x - 3, y - 3, x + ItemHud.cellWidth(dragCell) + 3, y + 19, 3, 0xC00B0D14);
			Draw.outline(g, x - 3, y - 3, x + ItemHud.cellWidth(dragCell) + 3, y + 19, 3, t().accent(0xE0));
			if (dragCell.sprite() != null) g.blitSprite(RenderPipelines.GUI_TEXTURED, dragCell.sprite(), x, y, 16, 16);
			else if (!dragCell.icon().isEmpty()) g.renderItem(dragCell.icon(), x, y);
			Draw.textShadow(g, dragCell.text(), x + (ItemHud.hasIcon(dragCell) ? 17 : 0), y + 5, dragCell.color());
		}

		drawTopBar(g, mx, my);
		if (menuGroup != null) drawMenu(g, mx, my);
	}

	// ------------------------------------------------------------------ top bar and hints

	private void drawTopBar(GuiGraphics g, int mx, int my) {
		int y = 6, h = 20, gap = 6;
		int x = width - 6;
		if (!inChat) {
			doneRect = new int[]{x - 62, y, 62, h};
			x -= 62 + gap;
			resetRect = new int[]{x - 62, y, 62, h};
			x -= 62 + gap;
			button(g, resetRect, L.ui("hud.reset", "Reset"), false, mx, my);
			button(g, doneRect, L.ui("hud.done", "Done"), true, mx, my);
		}
		// hints stay folded away behind a "?" until asked for
		helpRect = new int[]{x - h, y, h, h};
		button(g, helpRect, "?", showHints, mx, my);
		if (inside(helpRect, mx, my) && !showHints) {
			String tip = L.ui("hud.help", "How to move the HUD");
			int tw = (int) (Draw.width(tip) * 0.85f) + 12;
			Draw.menuPanel(g, helpRect[0] - tw - 4, y + 3, helpRect[0] - 4, y + 17);
			Draw.scaled(g, tip, helpRect[0] - tw + 2, y + 7, 0.85f, t().textDim(), false);
		}
		if (showHints) {
			String[] lines = {
				L.ui("hud.hint.drag", "Drag a group to move it (snaps to edges and centre)"),
				L.ui("hud.hint.shift", "Shift + drag an element: pull it out, or drop it into another group"),
				L.ui("hud.hint.right", "Right-click a group: layout, background, size, split"),
				L.ui("hud.hint.scroll", "Scroll over a group: size"),
				inChat ? L.ui("hud.hint.more", "More (and hidden elements) in Render > Item Counter > Arrange") : L.ui("hud.hint.done", "Esc or Done: save and close")
			};
			int w = 0;
			for (String l : lines) w = Math.max(w, (int) (Draw.width(l) * 0.85f));
			int px2 = helpRect[0] + h, px1 = px2 - w - 20, py1 = y + h + 4, py2 = py1 + lines.length * 12 + 10;
			Draw.menuPanel(g, px1, py1, px2, py2);
			for (int i = 0; i < lines.length; i++) Draw.scaled(g, lines[i], px1 + 10, py1 + 7 + i * 12, 0.85f, t().textDim(), false);
		}
	}

	private void button(GuiGraphics g, int[] r, String text, boolean primary, int mx, int my) {
		float hover = Draw.eased("hud:" + text, inside(r, mx, my));
		if (primary) Draw.primaryButton(g, r[0], r[1], r[0] + r[2], r[1] + r[3], 4, hover);
		else Draw.glassPlate(g, r[0], r[1], r[0] + r[2], r[1] + r[3], hover, Draw.withAlpha(t().bg(), 0xE0));
		Draw.textCenterScaled(g, text, r[0] + r[2] / 2f, r[1] + 7, 0.9f, primary ? Draw.ON_PRIMARY : t().text());
	}

	private static boolean inside(int[] r, double x, double y) {
		return r != null && x >= r[0] && x < r[0] + r[2] && y >= r[1] && y < r[1] + r[3];
	}

	// ------------------------------------------------------------------ group menu

	private List<String> menuRows() {
		Group gr = menuGroup;
		List<String> rows = new ArrayList<>();
		rows.add(gr.vertical ? L.ui("hud.vertical", "Layout: column") : L.ui("hud.horizontal", "Layout: row"));
		rows.add(gr.background ? L.ui("hud.bg_on", "Background: on") : L.ui("hud.bg_off", "Background: off"));
		rows.add(L.tr("aether.ui.hud.bg_alpha", "Background opacity: %d%%", Math.round(gr.bgAlpha / 2.55f)));
		rows.add(L.tr("aether.ui.hud.scale", "Size: %d%%", Math.round(gr.scale * 100)));
		if (gr.items.size() > 1) rows.add(L.ui("hud.split", "Split into separate elements"));
		rows.add(L.ui("hud.center", "Centre horizontally"));
		return rows;
	}

	private void drawMenu(GuiGraphics g, int mx, int my) {
		List<String> rows = menuRows();
		int h = rows.size() * ROW + 4;
		menuX = Math.min(menuX, width - MENU_W - 2);
		menuY = Math.min(menuY, height - h - 2);
		Draw.menuPanel(g, menuX, menuY, menuX + MENU_W, menuY + h);
		for (int i = 0; i < rows.size(); i++) {
			int ry = menuY + 2 + i * ROW;
			boolean hover = mx >= menuX && mx < menuX + MENU_W && my >= ry && my < ry + ROW;
			if (hover) Draw.round(g, menuX + 2, ry, menuX + MENU_W - 2, ry + ROW, 3, t().border());
			Draw.scaled(g, rows.get(i), menuX + 7, ry + 4, 0.85f, t().text(), false);
			// opacity and size rows are adjusted with the boxes at their right edge
			if (i == 2 || i == 3) {
				boolean minus = hover && mx >= menuX + MENU_W - 34 && mx < menuX + MENU_W - 19;
				boolean plus = hover && mx >= menuX + MENU_W - 19;
				Draw.round(g, menuX + MENU_W - 33, ry + 2, menuX + MENU_W - 20, ry + ROW - 2, 2, minus ? t().accent(0x60) : t().inset());
				Draw.round(g, menuX + MENU_W - 17, ry + 2, menuX + MENU_W - 4, ry + ROW - 2, 2, plus ? t().accent(0x60) : t().inset());
				Draw.textCenter(g, "-", menuX + MENU_W - 26, ry + 3, t().text());
				Draw.textCenter(g, "+", menuX + MENU_W - 10, ry + 3, t().text());
			}
		}
	}

	/** Returns true if the click was inside the menu. */
	private boolean clickMenu(double mx, double my, int button) {
		List<String> rows = menuRows();
		int h = rows.size() * ROW + 4;
		if (mx < menuX || mx >= menuX + MENU_W || my < menuY || my >= menuY + h) return false;
		int i = (int) ((my - menuY - 2) / ROW);
		if (i < 0 || i >= rows.size()) return true;
		Group gr = menuGroup;
		// the "-" box or a right-click lowers, anything else raises
		boolean down = mx >= menuX + MENU_W - 34 && mx < menuX + MENU_W - 19 || button == 1;
		switch (i) {
			case 0 -> gr.vertical = !gr.vertical;
			case 1 -> gr.background = !gr.background;
			case 2 -> gr.bgAlpha = Math.max(0, Math.min(255, gr.bgAlpha + (down ? -0x1A : 0x1A)));
			case 3 -> gr.scale = Math.max(0.5f, Math.min(3f, Math.round((gr.scale + (down ? -0.1f : 0.1f)) * 10) / 10f));
			default -> {
				if (rows.get(i).equals(L.ui("hud.split", "Split into separate elements"))) {
					split(gr);
					menuGroup = null;
				} else {
					gr.px = 0.5f;
				}
			}
		}
		changed();
		return true;
	}

	private void changed() {
		changed = true;
		ConfigManager.markDirty();
	}

	private void split(Group gr) {
		for (int i = gr.items.size() - 1; i >= 1; i--) {
			Group single = new Group();
			single.items.add(gr.items.remove(i));
			single.background = gr.background;
			single.bgAlpha = gr.bgAlpha;
			single.scale = gr.scale;
			single.px = gr.px;
			// stack the pieces next to where the group was
			single.py = Math.min(1, gr.py + i * 0.04f);
			hud.groups.add(single);
		}
	}

	// ------------------------------------------------------------------ input; each returns true when it used the event

	public boolean mouseClicked(double mx, double my, int button, boolean shift) {
		if (menuGroup != null) {
			if (clickMenu(mx, my, button)) return true;
			menuGroup = null;
			return true;
		}
		if (button == 0 && inside(helpRect, mx, my)) {
			showHints = !showHints;
			return true;
		}
		if (button == 0 && inside(doneRect, mx, my)) {
			onDone.run();
			return true;
		}
		if (button == 0 && inside(resetRect, mx, my)) {
			hud.defaultLayout();
			changed();
			return true;
		}
		Box b = boxAt(mx, my);
		if (b == null) return !inChat;
		if (button == 1) {
			menuGroup = b.group();
			menuX = (int) mx + 4;
			menuY = (int) my + 4;
			return true;
		}
		if (button != 0) return true;
		int cell = cellAt(b, mx, my);
		if (shift && cell >= 0) {
			dragCell = b.cells().get(cell);
			dragItem = dragCell.id();
			dragFrom = b.group();
		} else {
			dragGroup = b.group();
			grabX = mx - b.x();
			grabY = my - b.y();
		}
		return true;
	}

	public boolean mouseDragged(double mx, double my) {
		if (dragGroup == null) return dragItem != null;
		Box b = boxes.stream().filter(x -> x.group() == dragGroup).findFirst().orElse(null);
		if (b == null) return true;
		// positions as fractions of the free space: 0 and 1 are the edges, 0.5 the centre; snap near those
		float fx = ItemHud.toFraction(mx - grabX, b.w(), width), fy = ItemHud.toFraction(my - grabY, b.h(), height);
		float snapX = SNAP / (float) Math.max(1, width - b.w()), snapY = SNAP / (float) Math.max(1, height - b.h());
		snappedX = Math.abs(fx - 0.5f) < snapX;
		snappedY = Math.abs(fy - 0.5f) < snapY;
		if (snappedX) fx = 0.5f;
		else if (fx < snapX) fx = 0;
		else if (fx > 1 - snapX) fx = 1;
		if (snappedY) fy = 0.5f;
		else if (fy < snapY) fy = 0;
		else if (fy > 1 - snapY) fy = 1;
		dragGroup.px = fx;
		dragGroup.py = fy;
		return true;
	}

	public boolean mouseReleased(double mx, double my) {
		if (dragItem != null) {
			dropItem(mx, my);
			dragItem = null;
			dragFrom = null;
			dragCell = null;
			changed();
			return true;
		}
		if (dragGroup != null) {
			dragGroup = null;
			snappedX = snappedY = false;
			changed();
			return true;
		}
		return false;
	}

	private void dropItem(double mx, double my) {
		Box target = boxAt(mx, my);
		if (target != null && target.group() == dragFrom && dragFrom.items.size() == 1) return;
		if (target != null) {
			int index = insertIndex(target, mx, my);
			int old = dragFrom.items.indexOf(dragItem);
			dragFrom.items.remove(dragItem);
			if (target.group() == dragFrom && old < index) index--;
			target.group().items.add(Math.max(0, Math.min(index, target.group().items.size())), dragItem);
		} else {
			// dropped on empty space: the element becomes a group of its own right there
			dragFrom.items.remove(dragItem);
			Group single = new Group();
			single.items.add(dragItem);
			single.background = dragFrom.background;
			single.bgAlpha = dragFrom.bgAlpha;
			single.scale = dragFrom.scale;
			int w = Math.round((ItemHud.cellWidth(dragCell) + 6) * single.scale), h = Math.round(22 * single.scale);
			single.px = ItemHud.toFraction(mx - 8, w, width);
			single.py = ItemHud.toFraction(my - 8, h, height);
			hud.groups.add(single);
		}
		hud.groups.removeIf(gr -> gr.items.isEmpty());
	}

	public boolean mouseScrolled(double mx, double my, double vertical) {
		Box b = boxAt(mx, my);
		if (b == null) return false;
		Group gr = b.group();
		gr.scale = Math.max(0.5f, Math.min(3f, Math.round((gr.scale + (vertical > 0 ? 0.1f : -0.1f)) * 10) / 10f));
		changed();
		return true;
	}

	/** Esc closes the group menu first. */
	public boolean escape() {
		if (menuGroup == null) return false;
		menuGroup = null;
		return true;
	}
}
