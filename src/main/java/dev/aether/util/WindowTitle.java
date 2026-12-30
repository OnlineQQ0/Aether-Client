package dev.aether.util;

import dev.aether.ui.Draw;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/** What the title of a container window tells: whether a server drew its own menu with it, and how it reads on another ground. */
public final class WindowTitle {
	/** Letters are at most this wide; what is wider, or moves the text back, is a piece of a picture. */
	private static final int WIDEST_LETTER = 16;
	private static final double READABLE = 5;

	private WindowTitle() {
	}

	/** Characters without a meaning of their own, which resource packs give pictures and shifts to. */
	public static boolean isPicture(int codePoint) {
		return Character.getType(codePoint) == Character.PRIVATE_USE;
	}

	/** Whether a title draws the window itself: characters of a font of its own, pictures, or steps back over the text. */
	public static boolean drawsWindow(Component title) {
		Font font = Minecraft.getInstance().font;
		return !title.getVisualOrderText().accept((index, style, codePoint) -> {
			if (!style.getFont().equals(FontDescription.DEFAULT) || isPicture(codePoint)) return false;
			int width = font.width(Character.toString(codePoint));
			return width >= 0 && width <= WIDEST_LETTER;
		});
	}

	/**
	 * The title in the client's font. A colour a server chose for the game's grey window stays, but is moved toward the
	 * usual text colour until it can be read on this ground.
	 */
	public static FormattedCharSequence onGround(Component title, int ground, int text) {
		return restyled(title.getVisualOrderText(), Draw.UI, ground, text);
	}

	/** An item's name in the client's bold font. Pieces in a font of a server's own keep it, as do pictures, which every font of the client takes from the game's. */
	public static FormattedCharSequence named(FormattedCharSequence name, int ground, int text) {
		return restyled(name, Draw.BOLD, ground, text);
	}

	/** The letters stay in the order they are drawn in: made into a component again, a language written from the right would be turned around twice. */
	private static FormattedCharSequence restyled(FormattedCharSequence line, Style font, int ground, int text) {
		List<FormattedCharSequence> whole = new ArrayList<>();
		StringBuilder run = new StringBuilder();
		Style[] last = {null};
		line.accept((index, style, codePoint) -> {
			if (!style.equals(last[0])) {
				if (!run.isEmpty()) whole.add(part(run, last[0], font, ground, text));
				last[0] = style;
			}
			run.appendCodePoint(codePoint);
			return true;
		});
		if (!run.isEmpty()) whole.add(part(run, last[0], font, ground, text));
		return FormattedCharSequence.composite(whole);
	}

	private static FormattedCharSequence part(StringBuilder run, Style style, Style font, int ground, int text) {
		// the client has a bold font; the game's way, drawing every letter twice, would blur it
		Style own = style.getFont().equals(FontDescription.DEFAULT) ? style.withFont((style.isBold() ? Draw.BOLD : font).getFont()).withBold(false) : style;
		FormattedCharSequence part = FormattedCharSequence.forward(run.toString(), own.withColor(readable(style.getColor(), ground, text)));
		run.setLength(0);
		return part;
	}

	private static TextColor readable(TextColor color, int ground, int text) {
		if (color == null) return null;
		int own = 0xFF000000 | color.getValue(), shown = own;
		for (int step = 1; step <= 10 && contrast(shown, ground) < READABLE; step++) shown = Draw.mix(own, text, step / 10f);
		return TextColor.fromRgb(shown & 0xFFFFFF);
	}

	private static double contrast(int a, int b) {
		double la = light(a), lb = light(b);
		return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
	}

	private static double light(int color) {
		return 0.2126 * linear(ARGB.red(color)) + 0.7152 * linear(ARGB.green(color)) + 0.0722 * linear(ARGB.blue(color));
	}

	private static double linear(int channel) {
		return Math.pow(channel / 255.0, 2.2);
	}
}
