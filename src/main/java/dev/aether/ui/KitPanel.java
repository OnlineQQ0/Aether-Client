package dev.aether.ui;

import dev.aether.config.ConfigManager;
import dev.aether.config.Theme;
import dev.aether.kits.Kit;
import dev.aether.kits.KitCheck.Grade;
import dev.aether.kits.KitCheck.Lack;
import dev.aether.mixin.AbstractContainerScreenAccessor;
import dev.aether.modules.Kits;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.navigation.FocusNavigationEvent;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** The saved kits beside the inventory: chips to choose one, what it lacks, and the button that puts things in order. */
public final class KitPanel extends AbstractWidget {
	private static final int WIDTH = 104, NARROWEST = 62, HEIGHT = 166, PAD = 5, LINE = 13, ROW = 12, GAP = 4, BUTTON = 15, AWAY = 4;
	private static final float SMALL = 0.8f;
	/** Mods that fill the space right of the inventory with a list of all items. */
	static final boolean ITEM_LIST = Stream.of("jei", "roughlyenoughitems", "emi").anyMatch(FabricLoader.getInstance()::isModLoaded);

	private record Row(Lack lack, ItemIcon icon, String name, String amount) {
	}

	private record Chip(Kit kit, String label, int x, int width) {
	}

	private final Minecraft mc = Minecraft.getInstance();
	private final Kits kits;
	private final InventoryScreen screen;

	private boolean shown;
	private int placedLeft = -1, placedAt = -1, revision = -1;
	private final List<Row> rows = new ArrayList<>();
	private final List<Chip> chips = new ArrayList<>();
	private int chipsWidth, scroll;
	private Kit inView;
	private String more, failure;

	private Kit menu, renamed;
	private final TextField name = new TextField(20, c -> c >= ' ' && c != 127, s -> {
	});
	private boolean pressed;

	private KitPanel(Kits kits, InventoryScreen screen) {
		super(0, 0, 0, 0, Component.empty());
		this.kits = kits;
		this.screen = screen;
		name.onSubmit(text -> finishName(true));
	}

	public static void attach(Kits kits, InventoryScreen screen) {
		KitPanel panel = new KitPanel(kits, screen);
		Screens.getButtons(screen).add(panel);
		ScreenMouseEvents.allowMouseClick(screen).register((s, click) -> panel.anyClick(click));
		ScreenMouseEvents.allowMouseRelease(screen).register((s, click) -> !panel.released());
		ScreenMouseEvents.allowMouseScroll(screen).register((s, x, y, sideways, amount) -> !panel.scrolled(x, y, amount));
		ScreenKeyboardEvents.allowKeyPress(screen).register((s, key) -> {
			kits.interrupt();
			return !panel.key(key);
		});
	}

	private static Theme t() {
		return ConfigManager.THEME;
	}

	// ------------------------------------------------------------------ where it goes and what is in it

	/** Beside the inventory where nothing else is: not over the recipe book, the effects or another mod's things. */
	private void place() {
		var window = (AbstractContainerScreenAccessor) screen;
		int left = window.aether$left(), right = left + window.aether$width();
		if (left == placedLeft && mc.player.tickCount == placedAt) return;
		placedLeft = left;
		placedAt = mc.player.tickCount;
		// the open recipe book pushes the inventory out of the middle
		boolean book = left > (screen.width - window.aether$width()) / 2;
		boolean effects = !mc.player.getActiveEffects().isEmpty();
		int leftRoom = book ? 0 : left - AWAY - 2, rightRoom = effects || ITEM_LIST ? 0 : screen.width - 2 - right - AWAY;
		int wanted = kits.shelf().kits.isEmpty() ? PAD * 2 + LINE : WIDTH, least = Math.min(wanted, NARROWEST);
		int top = window.aether$top();
		if (leftRoom >= least && isFree(left - AWAY - Math.min(wanted, leftRoom), top, left - AWAY)) put(left - AWAY - Math.min(wanted, leftRoom), top, Math.min(wanted, leftRoom));
		else if (rightRoom >= least && isFree(right + AWAY, top, right + AWAY + Math.min(wanted, rightRoom))) put(right + AWAY, top, Math.min(wanted, rightRoom));
		else shown = false;
	}

	private void put(int x, int y, int width) {
		shown = true;
		if (this.width != width) revision = -1;
		setPosition(x, y);
		this.width = width;
	}

	private boolean isFree(int x1, int y1, int x2) {
		for (AbstractWidget other : Screens.getButtons(screen)) {
			// that button makes room for this panel, not the other way round
			if (other != this && !(other instanceof ChestSearchButton) && other.visible && other.getX() < x2 && other.getRight() > x1 && other.getY() < y1 + HEIGHT && other.getBottom() > y1) return false;
		}
		int left = placedLeft;
		for (Slot slot : screen.getMenu().slots) if (left + slot.x < x2 && left + slot.x + 16 > x1) return false;
		return true;
	}

	private void rebuild() {
		revision = kits.revision();
		failure = kits.failure();
		chips.clear();
		int x = 0;
		for (Kit kit : kits.shelf().kits) {
			String label = Draw.ellipsize(kit.name, 64, SMALL);
			int wide = Math.round(Draw.width(label) * SMALL) + 10;
			chips.add(new Chip(kit, label, x, wide));
			x += wide + 2;
		}
		chipsWidth = Math.max(0, x - 2);
		scroll(0);
		if (inView != kits.shelf().chosen()) bringIntoView(kits.shelf().chosen());
		rows.clear();
		more = null;
		List<Lack> lacks = kits.lacks();
		int room = (HEIGHT - PAD * 2 - LINE - GAP * 2 - BUTTON) / ROW - (failure == null ? 0 : 2);
		for (Lack lack : lacks) {
			if (rows.size() == room - 1 && lacks.size() > room) {
				more = "+" + (lacks.size() - rows.size());
				break;
			}
			String amount = lack.grade() == Grade.DIFFERENT ? "" : Integer.toString(lack.amount());
			int space = width - PAD * 2 - 14 - (amount.isEmpty() ? 0 : Math.round(Draw.width(amount) * SMALL) + 4);
			rows.add(new Row(lack, new ItemIcon(lack.want()), Draw.ellipsize(lack.want().getHoverName().getString(), space, SMALL), amount));
		}
		height = PAD * 2 + LINE;
		if (kits.shelf().chosen() == null) return;
		if (!rows.isEmpty()) height += GAP + (rows.size() + (more == null ? 0 : 1)) * ROW;
		if (failure != null) height += GAP + failureLines().size() * 9;
		height += GAP + BUTTON;
	}

	private List<String> failureLines() {
		return Draw.wrap(failure, Math.round((width - PAD * 2) / SMALL), 2);
	}

	// ------------------------------------------------------------------ parts, shared by drawing and clicking

	private int x1() {
		return getX() + PAD;
	}

	private int x2() {
		return getX() + width - PAD;
	}

	private int lineY() {
		return getY() + PAD;
	}

	private int buttonY() {
		return getY() + height - PAD - BUTTON;
	}

	/** Where the chips end and the small buttons begin. */
	private int chipsEnd() {
		return x2() - LINE - (kits.shelf().chosen() == null ? 2 : LINE + 2);
	}

	private boolean overLine(double mx, double my, int from, int to) {
		return mx >= from && mx < to && my >= lineY() && my < lineY() + LINE;
	}

	private boolean overMore(double mx, double my) {
		return kits.shelf().chosen() != null && overLine(mx, my, x2() - LINE * 2, x2() - LINE);
	}

	private Chip chipAt(double mx, double my) {
		if (!overLine(mx, my, x1(), chipsEnd())) return null;
		for (Chip chip : chips) if (mx >= x1() - scroll + chip.x && mx < x1() - scroll + chip.x + chip.width) return chip;
		return null;
	}

	private int menuY() {
		return lineY() + LINE + 2;
	}

	private int menuRow(double mx, double my) {
		return mx >= x1() && mx < x2() && my >= menuY() + 2 && my < menuY() + 2 + 3 * LINE ? (int) (my - menuY() - 2) / LINE : -1;
	}

	// ------------------------------------------------------------------ drawing

	@Override
	protected void renderWidget(GuiGraphics g, int mx, int my, float delta) {
		place();
		if (!shown) return;
		if (revision != kits.revision()) rebuild();
		Draw.pixelScale = (float) mc.getWindow().getGuiScale();
		Draw.fade = 1;
		boolean free = menu == null && renamed == null;
		boolean overButton = free && Draw.inside(mx, my, x1(), buttonY(), x2(), buttonY() + BUTTON);
		// an open menu takes the place of what is under it
		boolean chosen = kits.shelf().chosen() != null, body = chosen && menu == null, arranging = kits.arranging(), ready = arranging || kits.canArrange();

		Draw.begin(g);
		Draw.menuPanel(g, getX(), getY(), getX() + width, getY() + height);
		if (renamed != null) Draw.glassPlate(g, x1(), lineY(), x2(), lineY() + LINE, 1, t().inset());
		else {
			smallButton(g, "plus", x2() - LINE, overLine(mx, my, x2() - LINE, x2()));
			if (chosen) smallButton(g, "ellipsis", x2() - LINE * 2, menu != null || overMore(mx, my));
		}
		if (body) {
			Draw.fade = ready ? 1 : 0.45f;
			Draw.glassPlate(g, x1(), buttonY(), x2(), buttonY() + BUTTON, Draw.eased("kits:arrange", ready && overButton), Draw.mix(t().inset(), t().card(), 0.7f));
			Draw.fade = 1;
		}
		Draw.end(g);

		if (renamed != null) name.render(g, x1() + 5, lineY() + 3, width - PAD * 2 - 10, "", t().text(), t().textMuted(), t().accent(), 0.85f);
		else drawChips(g, mx, my, free);
		if (body) {
			drawRows(g, mx, my, free);
			if (failure != null) {
				List<String> lines = failureLines();
				for (int i = 0; i < lines.size(); i++) Draw.scaled(g, lines.get(i), x1(), buttonY() - GAP - (lines.size() - i) * 9 + 1, SMALL, status(Kits.DIFFERENT), false);
			}
			String label = arranging ? L.tr("aether.kits.stop", "Stop") : L.tr("aether.kits.arrange", "Arrange");
			Draw.textCenterScaled(g, label, (x1() + x2()) / 2f, buttonY() + 4, 0.85f, ready ? t().text() : t().textMuted());
		}
		if (menu != null) drawMenu(g, mx, my);
		else if (renamed == null && overLine(mx, my, x2() - LINE, x2())) g.setTooltipForNextFrame(Draw.font(), Draw.c(L.tr("aether.kits.save", "Save as a kit")), mx, my);
	}

	private void smallButton(GuiGraphics g, String icon, int x, boolean lit) {
		if (lit) Draw.glassPlate(g, x, lineY(), x + LINE, lineY() + LINE, 1, t().inset());
		Draw.icon(g, icon, x + 2, lineY() + 2, 9, lit ? t().text() : t().textDim());
	}

	private void drawChips(GuiGraphics g, int mx, int my, boolean free) {
		Chip hovered = free ? chipAt(mx, my) : null;
		int y = lineY();
		g.enableScissor(x1(), y - 2, chipsEnd(), y + LINE + 2);
		Draw.begin(g);
		for (Chip chip : chips) {
			int x = x1() - scroll + chip.x;
			if (chip.kit == kits.shelf().chosen()) Draw.selectedPlate(g, x, y, x + chip.width, y + LINE, 1);
			else if (chip == hovered) Draw.glassPlate(g, x, y, x + chip.width, y + LINE, 0, Draw.withAlpha(t().inset(), 0x90));
		}
		Draw.end(g);
		for (Chip chip : chips) Draw.scaled(g, chip.label, x1() - scroll + chip.x + 5, y + 3.5f, SMALL, chip.kit == kits.shelf().chosen() || chip == hovered ? t().text() : t().textDim(), false);
		// chips that go on past the edge fade into the panel
		int ground = t().light() ? 0xFFFFFFFF : 0xFF0A0A12, left = x1(), right = chipsEnd();
		Draw.begin(g);
		if (scroll > 0) Draw.hgradient(g, left, y - 2, left + 10, y + LINE + 2, 0, ground, Draw.withAlpha(ground, 0));
		if (chipsWidth - scroll > right - left) Draw.hgradient(g, right - 10, y - 2, right, y + LINE + 2, 0, Draw.withAlpha(ground, 0), ground);
		Draw.end(g);
		g.disableScissor();
	}

	private void drawRows(GuiGraphics g, int mx, int my, boolean free) {
		int y = lineY() + LINE + GAP;
		for (Row row : rows) {
			g.pose().pushMatrix();
			g.pose().translate(x1(), y + 1);
			g.pose().scale(10 / 16f, 10 / 16f);
			row.icon.draw(g, 0, 0);
			g.pose().popMatrix();
			boolean different = row.lack.grade() == Grade.DIFFERENT;
			Draw.scaled(g, row.name, x1() + 13, y + 2.5f, SMALL, different ? status(Kits.DIFFERENT) : t().textDim(), false);
			if (!different) Draw.textRightScaled(g, row.amount, x2(), y + 2.5f, SMALL, row.lack.grade() == Grade.MISSING ? status(Kits.MISSING) : t().text());
			if (free && Draw.inside(mx, my, x1(), y, x2(), y + ROW)) Kits.tooltip(g, row.lack.want(), row.lack.difference(), mx, my);
			y += ROW;
		}
		if (more != null) Draw.scaled(g, more, x1() + 13, y + 2.5f, SMALL, t().textMuted(), false);
	}

	/** Status colours are made for a dark ground. */
	private static int status(int color) {
		return t().light() ? Draw.mix(color, 0xFF000000, 0.35f) : color;
	}

	private void drawMenu(GuiGraphics g, int mx, int my) {
		int over = menuRow(mx, my), y = menuY();
		Draw.begin(g);
		Draw.menuPanel(g, x1(), y, x2(), y + 4 + 3 * LINE);
		if (over >= 0) Draw.selectedPlate(g, x1() + 2, y + 2 + over * LINE, x2() - 2, y + 2 + (over + 1) * LINE, 1);
		Draw.end(g);
		String[] labels = {L.tr("aether.kits.rename", "Rename"), L.tr("aether.kits.save_over", "Save over"), L.tr("aether.kits.delete", "Delete")};
		for (int i = 0; i < labels.length; i++) Draw.scaled(g, Draw.ellipsize(labels[i], x2() - x1() - 10, SMALL), x1() + 7, y + 5.5f + i * LINE, SMALL, t().text(), false);
	}

	// ------------------------------------------------------------------ input

	/**
	 * Every click in the inventory comes here first. The one that ends the arranging does nothing else to this panel, and
	 * nothing at all while the arranging has a stack on the cursor: beside the window it would throw that stack away.
	 */
	private boolean anyClick(MouseButtonEvent click) {
		boolean here = isMouseOver(click.x(), click.y());
		if (kits.interrupt() && (here || !mc.player.containerMenu.getCarried().isEmpty())) {
			pressed = true;
			return false;
		}
		if (!here) {
			menu = null;
			if (renamed != null) finishName(true);
		}
		return true;
	}

	@Override
	public boolean isMouseOver(double mx, double my) {
		return shown && (Draw.inside(mx, my, getX(), getY(), getX() + width, getY() + height) || menu != null && menuRow(mx, my) >= 0);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent click, boolean twice) {
		pressed = true;
		double mx = click.x(), my = click.y();
		if (menu != null) {
			Kit kit = menu;
			menu = null;
			switch (menuRow(mx, my)) {
				case 0 -> startName(kit);
				case 1 -> kits.saveOver(kit);
				case 2 -> kits.delete(kit);
				default -> {
				}
			}
			return true;
		}
		if (renamed != null) {
			if (!overLine(mx, my, x1(), x2())) finishName(true);
			return true;
		}
		if (overLine(mx, my, x2() - LINE, x2())) {
			kits.saveNew();
			placedLeft = -1;
		} else if (overMore(mx, my)) menu = kits.shelf().chosen();
		else if (kits.shelf().chosen() != null && Draw.inside(mx, my, x1(), buttonY(), x2(), buttonY() + BUTTON)) kits.arrange(screen);
		else {
			Chip chip = chipAt(mx, my);
			if (chip == null) return true;
			if (click.button() == 1) menu = chip.kit;
			else kits.choose(chip.kit);
		}
		return true;
	}

	/** A release outside the window would throw what the cursor holds; one that began on the panel must not. */
	private boolean released() {
		boolean ours = pressed;
		pressed = false;
		return ours;
	}

	@Override
	public boolean shouldTakeFocusAfterInteraction() {
		return false;
	}

	private boolean scrolled(double mx, double my, double amount) {
		if (!shown || !overLine(mx, my, getX(), chipsEnd())) return false;
		scroll((int) (-amount * 14));
		return true;
	}

	private void scroll(int by) {
		int most = Math.max(0, chipsWidth - (chipsEnd() - x1()));
		scroll = (int) Math.max(0, Math.min(most, (long) scroll + by));
	}

	private void bringIntoView(Kit kit) {
		inView = kit;
		int room = chipsEnd() - x1();
		for (Chip chip : chips) if (chip.kit == kit) scroll(chip.x < scroll ? chip.x - scroll : Math.max(0, chip.x + chip.width - room - scroll));
	}

	private void startName(Kit kit) {
		renamed = kit;
		name.set(kit.name);
		name.focused = true;
		screen.setFocused(this);
	}

	private void finishName(boolean keep) {
		Kit kit = renamed;
		renamed = null;
		name.focused = false;
		screen.setFocused(null);
		if (keep && kit != null) kits.rename(kit, name.value);
	}

	private boolean key(KeyEvent key) {
		if (menu != null && key.key() == GLFW.GLFW_KEY_ESCAPE) {
			menu = null;
			return true;
		}
		if (renamed == null) return false;
		if (key.key() == GLFW.GLFW_KEY_ESCAPE) finishName(false);
		else name.keyPressed(key);
		return true;
	}

	@Override
	public boolean charTyped(CharacterEvent typed) {
		return renamed != null && name.charTyped(typed);
	}

	/** Tab and the arrows go through the inventory's own buttons only. */
	@Override
	public ComponentPath nextFocusPath(FocusNavigationEvent event) {
		return null;
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput narration) {
	}
}
