package dev.aether.util;

import net.minecraft.client.GuiMessage;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.util.StringDecomposer;

/** What Chat+ keeps with a chat message, for as long as the chat keeps the message itself. */
public interface ChatEntry {
	/** The text as the search sees it, worked out once (see {@link #fold}). */
	String aether$text();

	/** The lines the message is wrapped into, the lowest first; null if the chat's layout has changed since. */
	GuiMessage.Line[] aether$lines(int layout);

	void aether$keepLines(GuiMessage.Line[] lines, int layout);

	/** Whose head stands beside the message; null when nobody's does. */
	PlayerInfo aether$writer();

	void aether$writtenBy(PlayerInfo writer);

	static ChatEntry of(GuiMessage message) {
		return (ChatEntry) (Object) message;
	}

	/** Capital and small letters are one, and so are ё and е. */
	static int fold(int codepoint) {
		int small = Character.toLowerCase(codepoint);
		return small == 'ё' ? 'е' : small;
	}

	/** One character for every one drawn (colour codes aren't), so a place in the text is a place in the lines. */
	static String fold(FormattedText text) {
		StringBuilder folded = new StringBuilder();
		StringDecomposer.iterateFormatted(text, Style.EMPTY, (index, style, codepoint) -> {
			folded.appendCodePoint(fold(codepoint));
			return true;
		});
		return folded.toString();
	}
}
