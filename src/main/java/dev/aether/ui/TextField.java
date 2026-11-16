package dev.aether.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import org.lwjgl.glfw.GLFW;

import java.util.function.Consumer;
import java.util.function.IntPredicate;

/** Minimal single line text input drawn in the menu's style. */
public class TextField {
	public String value = "";
	public boolean focused;
	public final int maxLength;
	private final IntPredicate allowed;
	private final Consumer<String> onChange;
	private Consumer<String> onSubmit = s -> {
	};

	public TextField(int maxLength, IntPredicate allowed, Consumer<String> onChange) {
		this.maxLength = maxLength;
		this.allowed = allowed;
		this.onChange = onChange;
	}

	public TextField onSubmit(Consumer<String> onSubmit) {
		this.onSubmit = onSubmit;
		return this;
	}

	public void set(String value) {
		this.value = value.length() > maxLength ? value.substring(0, maxLength) : value;
	}

	public void render(GuiGraphics g, int x, int y, int width, String placeholder, int textColor, int hintColor, int caretColor) {
		render(g, x, y, width, placeholder, textColor, hintColor, caretColor, 1f);
	}

	/** Same, with the text drawn at a scale. */
	public void render(GuiGraphics g, int x, int y, int width, String placeholder, int textColor, int hintColor, int caretColor, float scale) {
		String shown = value.isEmpty() && !focused ? placeholder : value;
		int color = value.isEmpty() && !focused ? hintColor : textColor;
		String clipped = shown;
		while (Draw.width(clipped) * scale > width - 4 && clipped.length() > 1) clipped = clipped.substring(1);
		Draw.scaled(g, clipped, x, y, scale, color, false);
		if (focused && (System.currentTimeMillis() / 500) % 2 == 0) {
			int cx = x + Math.round(Draw.width(clipped) * scale) + 1;
			Draw.vline(g, cx, y - 1, y + Math.round(9 * scale), caretColor);
		}
	}

	public boolean keyPressed(KeyEvent e) {
		if (!focused) return false;
		switch (e.key()) {
			case GLFW.GLFW_KEY_BACKSPACE -> {
				if (!value.isEmpty()) {
					value = e.hasControlDown() ? "" : value.substring(0, value.length() - 1);
					onChange.accept(value);
				}
			}
			case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
				onSubmit.accept(value);
				focused = false;
			}
			case GLFW.GLFW_KEY_ESCAPE -> focused = false;
			default -> {
				if (e.isPaste()) {
					String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
					StringBuilder sb = new StringBuilder(value);
					clip.codePoints().filter(allowed).forEach(sb::appendCodePoint);
					set(sb.toString());
					onChange.accept(value);
				}
			}
		}
		return true;
	}

	public boolean charTyped(CharacterEvent e) {
		if (!focused) return false;
		if (allowed.test(e.codepoint()) && value.length() < maxLength) {
			value += e.codepointAsString();
			onChange.accept(value);
		}
		return true;
	}
}
