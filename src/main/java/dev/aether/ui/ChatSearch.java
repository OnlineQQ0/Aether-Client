package dev.aether.ui;

import dev.aether.config.ConfigManager;
import dev.aether.config.Theme;
import dev.aether.mixin.ChatScreenAccessor;
import dev.aether.mixin.CommandSuggestionsAccessor;
import dev.aether.module.ModuleManager;
import dev.aether.util.ChatHistory;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.navigation.FocusNavigationEvent;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

/**
 * Searching the chat: Ctrl+F, or the icon at the end of the input line, opens a field above it, and while there is text
 * in the field the chat shows only the messages with it ({@link ChatHistory#search}). One for every chat screen, so it
 * outlives a resized window and the question the game asks before opening a link.
 */
public final class ChatSearch {
	private static final int WIDTH = 180, NARROWEST = 100, HEIGHT = 16, ICON = 12;
	/** After every other mod has put its buttons on the screen. */
	private static final Identifier LAST = Identifier.fromNamespaceAndPath("aether", "last");
	private static ChatSearch current;

	private final Minecraft mc = Minecraft.getInstance();
	private final ChatScreen screen;
	private final Field field = new Field();
	private final Opener opener = new Opener();
	private boolean open;
	/** The key that opened or left the search, until it is let go: held down it would go on to the chat itself. */
	private int held = -1;

	private ChatSearch(ChatScreen screen) {
		this.screen = screen;
	}

	public static void register() {
		ScreenEvents.AFTER_INIT.addPhaseOrdering(Event.DEFAULT_PHASE, LAST);
		ScreenEvents.AFTER_INIT.register(LAST, (mc, screen, width, height) -> {
			if (!(screen instanceof ChatScreen chat) || !ModuleManager.CHAT_PLUS.isEnabled()) return;
			// in bed a player who may not chat gets this screen without the chat
			if (!mc.getChatStatus().isChatAllowed(mc.isLocalServer())) return;
			if (current == null || current.screen != chat) current = new ChatSearch(chat);
			current.attach();
		});
	}

	private static boolean here() {
		return current != null && current.mc.screen == current.screen;
	}

	/** Whether the field or the icon is at this point, so it isn't for the HUD or the message behind. */
	public static boolean covers(double x, double y) {
		return here() && (current.field.isMouseOver(x, y) || current.opener.isMouseOver(x, y));
	}

	public static boolean typing() {
		return here() && current.field.isFocused();
	}

	public static void backToInput() {
		if (typing()) current.screen.setFocused(current.input());
	}

	private EditBox input() {
		return ((ChatScreenAccessor) screen).aether$input();
	}

	private CommandSuggestions hints() {
		return ((ChatScreenAccessor) screen).aether$hints();
	}

	/** The screen was laid out, for the first time or anew. */
	private void attach() {
		EditBox input = input();
		// the game holds the focus on its input line, and both lines would blink their cursors
		input.setCanLoseFocus(true);
		int x = iconPlace();
		opener.setPosition(x, screen.height - 14);
		input.setWidth(x - 2 - input.getX());
		input.setCursorPosition(input.getCursorPosition());
		Screens.getButtons(screen).add(opener);
		Screens.getButtons(screen).add(field);
		place();
		ScreenEvents.beforeRender(screen).register((s, g, mouseX, mouseY, delta) -> field.visible = open && (field.isFocused() || !hinting()));
		ScreenKeyboardEvents.allowKeyPress(screen).register((s, key) -> !keyPressed(key));
		ScreenKeyboardEvents.allowKeyRelease(screen).register((s, key) -> {
			if (key.key() == held) held = -1;
			return true;
		});
		ScreenEvents.remove(screen).register(s -> ChatHistory.get().endSearch());
		if (!open) return;
		field.visible = true;
		screen.setFocused(field);
		ChatHistory.get().search(field.getValue());
	}

	/** The right end of the input line, or left of whatever other mods keep there. */
	private int iconPlace() {
		int x = screen.width - 2 - ICON, top = screen.height - 14, bottom = top + ICON;
		for (AbstractWidget widget : Screens.getButtons(screen)) {
			boolean beside = widget != input() && widget.visible && widget.getY() < bottom && widget.getBottom() > top;
			if (beside && widget.getX() > screen.width / 2) x = Math.min(x, widget.getX() - 2 - ICON);
		}
		return x;
	}

	/** Above the input line; narrower beside something that stands there (the button to leave the bed), or over it. */
	private void place() {
		int left = 2, right = Math.min(left + WIDTH, screen.width - 2), top = screen.height - 16 - HEIGHT;
		for (AbstractWidget widget : Screens.getButtons(screen)) {
			boolean inTheWay = widget != field && widget != opener && widget != input() && widget.visible
				&& widget.getY() < top + HEIGHT && widget.getBottom() > top && widget.getX() < right;
			if (!inTheWay) continue;
			if (widget.getX() - 4 - left >= NARROWEST) right = widget.getX() - 4;
			else top = widget.getY() - 2 - HEIGHT;
		}
		field.place(left, top, right);
	}

	/** Whether the hints of a command being written take the place above the input line. */
	private boolean hinting() {
		return hints().isVisible() || !((CommandSuggestionsAccessor) hints()).aether$usage().isEmpty();
	}

	private void open() {
		open = true;
		place();
		field.visible = true;
		screen.setFocused(field);
		// what was searched for before is still there, but selected: typing replaces it
		field.moveCursorToEnd(false);
		field.setHighlightPos(0);
	}

	private void close() {
		field.setValue("");
		hide();
	}

	private void hide() {
		open = false;
		field.visible = false;
		screen.setFocused(input());
	}

	private boolean keyPressed(KeyEvent key) {
		if (key.key() == held) return true;
		boolean typing = field.isFocused();
		if (key.key() == GLFW.GLFW_KEY_F && key.hasControlDownWithQuirk() && !key.hasShiftDown() && !key.hasAltDown()) {
			held = key.key();
			if (!open) open();
			else if (typing) close();
			else {
				field.visible = true;
				screen.setFocused(field);
			}
			return true;
		}
		// Esc puts away the list of suggestions first, then the search, then the chat
		if (open && key.isEscape() && (typing || !hints().isVisible())) {
			held = key.key();
			close();
			return true;
		}
		if (!open || !typing) return false;
		ChatComponent chat = mc.gui.getChat();
		switch (key.key()) {
			case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
				held = key.key();
				ChatHistory.get().stopHere();
				hide();
			}
			case GLFW.GLFW_KEY_UP -> chat.scrollChat(1);
			case GLFW.GLFW_KEY_DOWN -> chat.scrollChat(-1);
			case GLFW.GLFW_KEY_PAGE_UP -> chat.scrollChat(chat.getLinesPerPage() - 1);
			case GLFW.GLFW_KEY_PAGE_DOWN -> chat.scrollChat(1 - chat.getLinesPerPage());
			default -> field.keyPressed(key);
		}
		return true;
	}

	/** The game's own text field, for its cursor and selection, on the client's glass with an icon and the count. */
	private final class Field extends EditBox {
		private static final int BEFORE = 19, AFTER = 6;
		private int left, top, right;
		private int counted = -1, countWidth;
		private Component count;
		/** The list of suggestions was open when the search took over from the input line. */
		private boolean hinted;

		Field() {
			super(Minecraft.getInstance().font, WIDTH, 9, Component.literal(L.ui("ed.search", "Search...")));
			setBordered(false);
			setMaxLength(100);
			setHint(getMessage());
			setResponder(text -> {
				if (open) ChatHistory.get().search(text);
			});
			visible = false;
		}

		void place(int left, int top, int right) {
			this.left = left;
			this.top = top;
			this.right = right;
			setPosition(left + BEFORE, top + 4);
			fit();
		}

		private void fit() {
			setWidth(right - AFTER - (count == null ? 0 : countWidth + AFTER) - getX());
		}

		@Override
		public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
			int found = ChatHistory.get().count();
			if (found != counted) {
				counted = found;
				count = found < 0 ? null : Draw.c(String.valueOf(found));
				countWidth = count == null ? 0 : Draw.font().width(count);
				fit();
			}
			Theme theme = ConfigManager.THEME;
			Draw.pixelScale = (float) mc.getWindow().getGuiScale();
			Draw.fade = 1;
			// over the messages nothing of them may show through
			Draw.glassPlate(g, left, top, right, top + HEIGHT, Draw.eased(this, isFocused()), Draw.withAlpha(theme.inset(), top + HEIGHT > screen.height - 40 ? 0xE8 : 0xFF));
			Draw.icon(g, "search", left + 5, top + 3, 10, theme.textDim());
			setTextColor(theme.text());
			setTextShadow(!theme.light());
			super.renderWidget(g, mouseX, mouseY, delta);
			if (count != null) g.drawString(Draw.font(), count, right - AFTER - countWidth, top + 4, theme.textDim(), false);
		}

		@Override
		public void setFocused(boolean focused) {
			if (focused && !isFocused()) {
				hinted = hints().isVisible();
				hints().setAllowSuggestions(false);
			} else if (!focused && isFocused() && hinted) {
				hints().setAllowSuggestions(true);
				hints().updateCommandInfo();
			}
			super.setFocused(focused);
		}

		@Override
		public boolean isMouseOver(double x, double y) {
			return isActive() && Draw.inside(x, y, left, top, right, top + HEIGHT);
		}

		/** The arrow keys in the input line go through sent messages, not over to this field. */
		@Override
		public ComponentPath nextFocusPath(FocusNavigationEvent event) {
			return null;
		}
	}

	private final class Opener extends AbstractWidget {
		Opener() {
			super(0, 0, ICON, ICON, Component.literal(L.ui("ed.search", "Search...")));
		}

		@Override
		protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
			Draw.pixelScale = (float) mc.getWindow().getGuiScale();
			Draw.fade = 1;
			// the input line is dark in every theme, but the HUD shows through it
			g.fill(getX(), getY(), getRight(), getBottom(), 0xA0000000);
			Draw.icon(g, "search", getX() + 2, getY() + 2, 8, Draw.mix(0xA0FFFFFF, open ? Draw.LILAC : 0xFFFFFFFF, Draw.eased(this, open || isHovered())));
			handleCursor(g);
		}

		@Override
		public void onClick(MouseButtonEvent click, boolean twice) {
			if (open) close();
			else open();
		}

		@Override
		public boolean shouldTakeFocusAfterInteraction() {
			return false;
		}

		@Override
		public ComponentPath nextFocusPath(FocusNavigationEvent event) {
			return null;
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput narration) {
			defaultButtonNarrationText(narration);
		}
	}
}
