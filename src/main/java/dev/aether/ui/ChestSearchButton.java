package dev.aether.ui;

import dev.aether.config.ConfigManager;
import dev.aether.config.Theme;
import dev.aether.input.Bind;
import dev.aether.mixin.AbstractContainerScreenAccessor;
import dev.aether.module.ModuleManager;
import dev.aether.modules.ChestMemory;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.navigation.FocusNavigationEvent;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Opens the search of the chest memory from the inventory or a container, at the window's top right corner. */
public final class ChestSearchButton extends AbstractWidget {
	private static final int SIZE = 16, AWAY = 4, STEP = 4;

	private final Minecraft mc = Minecraft.getInstance();
	private final ChestMemory memory;
	private final AbstractContainerScreen<?> screen;
	private int placedLeft = -1, placedAt = -1;

	private ChestSearchButton(ChestMemory memory, AbstractContainerScreen<?> screen) {
		super(0, 0, SIZE, SIZE, Component.literal(L.tr("aether.chests.search", "Find things")));
		this.memory = memory;
		this.screen = screen;
	}

	public static void attach(ChestMemory memory, AbstractContainerScreen<?> screen) {
		Screens.getButtons(screen).add(new ChestSearchButton(memory, screen));
	}

	// ------------------------------------------------------------------ where it goes

	/**
	 * Right of the window at its top; further down where something stands there, else on the left, else over the window.
	 * Without room it isn't shown.
	 */
	private void place() {
		var window = (AbstractContainerScreenAccessor) screen;
		int left = window.aether$left(), top = window.aether$top(), right = left + window.aether$width();
		if (left == placedLeft && mc.player.tickCount == placedAt) return;
		placedLeft = left;
		placedAt = mc.player.tickCount;
		int lowest = top + window.aether$height() - SIZE;
		// the open recipe book pushes the window out of the middle and takes the left side
		boolean book = left > (screen.width - window.aether$width()) / 2;
		active = !KitPanel.ITEM_LIST && beside(right + AWAY, top, lowest) || !book && beside(left - AWAY - SIZE, top, lowest) || put(right - SIZE, top - AWAY - SIZE);
	}

	private boolean beside(int x, int top, int lowest) {
		for (int y = top; y <= lowest; y += STEP) if (put(x, y)) return true;
		return false;
	}

	private boolean put(int x, int y) {
		if (!isFree(x, y, x + SIZE, y + SIZE)) return false;
		setPosition(x, y);
		return true;
	}

	private boolean isFree(int x1, int y1, int x2, int y2) {
		if (x1 < 2 || y1 < 2 || x2 > screen.width - 2 || y2 > screen.height - 2) return false;
		for (AbstractWidget other : Screens.getButtons(screen)) {
			if (other != this && other.visible && other.getX() < x2 && other.getRight() > x1 && other.getY() < y2 && other.getBottom() > y1) return false;
		}
		ScreenRectangle summary = ModuleManager.ITEM_TIPS.summaryBeside(screen);
		if (summary != null && summary.left() < x2 && summary.right() > x1 && summary.top() < y2 && summary.bottom() > y1) return false;
		return !(screen instanceof InventoryScreen) || !overEffects(x2, y1);
	}

	/** The game lists the effects right of the inventory from its top down, closer together when there are many. */
	private boolean overEffects(int x2, int y1) {
		int effects = mc.player.getActiveEffects().size();
		var window = (AbstractContainerScreenAccessor) screen;
		int from = window.aether$left() + window.aether$width() + 2;
		if (effects == 0 || x2 <= from || screen.width - from < 32) return false;
		return y1 < window.aether$top() + (effects > 5 ? 132 : 33 * (effects - 1)) + 32 + 2;
	}

	// ------------------------------------------------------------------ the button

	@Override
	protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
		place();
		if (!active) return;
		Theme theme = ConfigManager.THEME;
		Draw.pixelScale = (float) mc.getWindow().getGuiScale();
		Draw.fade = 1;
		float lit = Draw.eased(this, isHovered());
		Draw.begin(g);
		Draw.glassPlate(g, getX(), getY(), getRight(), getBottom(), lit, theme.inset());
		Draw.icon(g, "search", getX() + 3, getY() + 3, 10, Draw.mix(theme.textDim(), theme.text(), lit));
		Draw.end(g);
		if (isHovered()) g.setTooltipForNextFrame(Draw.font(), Draw.c(getMessage().getString()), mouseX, mouseY);
		handleCursor(g);
	}

	@Override
	public void onClick(MouseButtonEvent click, boolean twice) {
		memory.openSearch(screen, Bind.NONE);
	}

	@Override
	public boolean shouldTakeFocusAfterInteraction() {
		return false;
	}

	/** Tab and the arrows go through the window's own buttons only. */
	@Override
	public ComponentPath nextFocusPath(FocusNavigationEvent event) {
		return null;
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput narration) {
		defaultButtonNarrationText(narration);
	}
}
