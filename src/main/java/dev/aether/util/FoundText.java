package dev.aether.util;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.StringSplitter;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.FormattedCharSink;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;

/**
 * The lines of a found message with what was searched for picked out. That is worked out when one of them is first drawn,
 * for the whole message together, because a match can go on in the next line.
 */
public final class FoundText {
	private static final int[] NONE = {};

	private final GuiMessage.Line[] lines;
	private final String text, query;
	private final Line[] picked;
	private boolean worked;

	private FoundText(GuiMessage.Line[] lines, String text, String query) {
		this.lines = lines;
		this.text = text;
		this.query = query;
		this.picked = new Line[lines.length];
	}

	/** The same lines (the lowest first), ready to show where the query is; the text is folded like the query. */
	public static GuiMessage.Line[] mark(GuiMessage.Line[] lines, String text, String query) {
		FoundText found = new FoundText(lines, text, query);
		GuiMessage.Line[] marked = new GuiMessage.Line[lines.length];
		for (int i = 0; i < lines.length; i++) {
			GuiMessage.Line line = lines[i];
			found.picked[i] = found.new Line(line.content());
			marked[i] = new GuiMessage.Line(line.addedTime(), found.picked[i], line.tag(), line.endOfEntry());
			ChatFace face = ChatFace.of(line);
			ChatFace.of(marked[i]).aether$write(face.aether$writer(), face.aether$headed());
		}
		return marked;
	}

	public final class Line implements FormattedCharSequence {
		private FormattedCharSequence content;
		private int[] marks = NONE;

		private Line(FormattedCharSequence content) {
			this.content = content;
		}

		@Override
		public boolean accept(FormattedCharSink sink) {
			if (!worked) work();
			return content.accept(sink);
		}

		/** Where the matches are, from the line's left edge: from, to, from, to... */
		public int[] marks() {
			if (!worked) work();
			return marks;
		}
	}

	private void work() {
		worked = true;
		Walk walk = new Walk();
		FormattedCharSequence[] contents = new FormattedCharSequence[lines.length];
		int[][] marks = new int[lines.length][];
		for (int i = lines.length - 1; i >= 0; i--) {
			walk.begin(i < lines.length - 1);
			// the letters of right-to-left text are drawn in another order than they are written in: that stays unmarked
			if (!lines[i].content().accept(walk)) return;
			contents[i] = walk.end();
			marks[i] = walk.marks.toIntArray();
		}
		for (int i = 0; i < lines.length; i++) {
			picked[i].content = contents[i];
			picked[i].marks = marks[i];
		}
	}

	/** Goes along the text and the lines together and cuts the lines into pieces, matches in white and the rest as it was. */
	private final class Walk implements FormattedCharSink {
		private final StringSplitter widths = Minecraft.getInstance().font.getSplitter();
		private final StringBuilder piece = new StringBuilder();
		private final List<FormattedCharSequence> pieces = new ArrayList<>();
		private final IntArrayList marks = new IntArrayList();
		private Style style = Style.EMPTY;
		private boolean match, indent;
		private float x;
		/** The place in the text and the match at it or after it. */
		private int at, from = text.indexOf(query);

		void begin(boolean wrapped) {
			pieces.clear();
			marks.clear();
			x = 0;
			// the space or line break a message is wrapped at isn't drawn; unless it was a line break, the next line is indented
			indent = wrapped && at < text.length() && text.charAt(at) != '\n';
			if (wrapped && at < text.length() && (text.charAt(at) == ' ' || text.charAt(at) == '\n')) at++;
		}

		@Override
		public boolean accept(int index, Style style, int codepoint) {
			if (indent) {
				indent = false;
				piece.appendCodePoint(codepoint);
				this.style = style;
				cut();
				return true;
			}
			if (at >= text.length() || text.codePointAt(at) != ChatEntry.fold(codepoint)) return false;
			while (from >= 0 && at >= from + query.length()) from = text.indexOf(query, from + query.length());
			boolean match = from >= 0 && at >= from;
			if (match != this.match || !style.equals(this.style)) cut();
			this.match = match;
			this.style = style;
			piece.appendCodePoint(codepoint);
			at += Character.charCount(codepoint);
			return true;
		}

		private void cut() {
			if (piece.isEmpty()) return;
			FormattedCharSequence cut = FormattedCharSequence.forward(piece.toString(), match ? style.withColor(0xFFFFFF) : style);
			piece.setLength(0);
			pieces.add(cut);
			float right = x + widths.stringWidth(cut);
			if (match) mark(Mth.floor(x) - 1, Mth.ceil(right));
			x = right;
		}

		/** Pieces of one match in different colours make one mark. */
		private void mark(int left, int right) {
			if (!marks.isEmpty() && marks.getInt(marks.size() - 1) >= left) marks.set(marks.size() - 1, right);
			else {
				marks.add(left);
				marks.add(right);
			}
		}

		FormattedCharSequence end() {
			cut();
			match = false;
			return FormattedCharSequence.composite(List.copyOf(pieces));
		}
	}
}
