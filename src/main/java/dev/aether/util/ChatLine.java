package dev.aether.util;

import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a chat line the way plugin servers write them, where everything arrives as plain text: whether it is a private
 * message to the player, and who wrote it. The same arrows separate names from ordinary messages, so an arrow alone
 * says nothing: a private message has the player on its other side, closed off by a bracket ("[Name -> me] text") or,
 * after a real arrow, by a colon ("Name -> me: text").
 */
public record ChatLine(Kind kind, String from, String text) {
	public enum Kind {ORDINARY, TO_ME, BY_ME}

	/** The names stand at the head of a line. */
	private static final int HEAD = 100;
	private static final String ARROWS = "→➜➔➝➞➡⇒⇨⟶";
	/** Arrows and quotes that servers also put between a name and an ordinary message. */
	private static final String SEPARATORS = "➟»›▶►⮞▪";
	private static final Set<String> ME = Set.of("me", "you", "я", "мне", "вы", "вам", "ты", "тебе");
	/** Words an open line starts with in formats that name only the sender: "(ЛС) Name: text", "From Name: text". */
	private static final Set<String> TAGS = Set.of("лс", "личное", "личка", "личные", "pm", "dm", "msg", "private", "whisper", "from", "от");
	private static final String RANKS = "(?:\\[[^\\]]{0,24}\\]\\s*)*+";
	private static final Pattern TAGGED = Pattern.compile("^\\P{L}{0,6}\\p{L}+(?:\\s+(?:сообщени\\p{L}*|message))?\\s*[\\])>|]?\\s*[:»›|]?\\s*(?:(?:от|from)\\s+)?" + RANKS + "([A-Za-z0-9_]{2,24})\\s*[:»›]\\s*(.+)$", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
	private static final Pattern TOLD = Pattern.compile("^" + RANKS + "[^\\p{L}\\p{N}]{0,4}?(\\S{2,32})\\s+(?:шепчет|шепнула?|прошептала?|пишет|написала?|whispers?(?: to)?|whispered(?: to)?|tells?|messaged?)\\s+\\S{1,5}\\s*:\\s*(.+)$", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
	private static final Pattern NICK = Pattern.compile("(?<![\\p{L}\\p{N}_])(?=[0-9_]*[A-Za-z])[A-Za-z0-9_]{3,16}(?![\\p{L}\\p{N}_])");

	/** Most lines are done after one look over their head, without a pattern. */
	public static ChatLine read(String line, String nick) {
		ChatLine byArrow = byArrow(line, nick);
		if (byArrow != null) return byArrow;
		if (endsWithMe(line)) {
			Matcher told = TOLD.matcher(line);
			if (told.matches() && !isMe(told.group(1), nick)) return new ChatLine(Kind.TO_ME, told.group(1), told.group(2));
		}
		if (TAGS.contains(lower(firstWord(line)))) {
			Matcher tagged = TAGGED.matcher(line);
			if (tagged.matches()) return new ChatLine(isMe(tagged.group(1), nick) ? Kind.BY_ME : Kind.TO_ME, tagged.group(1), tagged.group(2));
		}
		return new ChatLine(Kind.ORDINARY, null, line);
	}

	/** "... you:" somewhere in the head. */
	private static boolean endsWithMe(String line) {
		int colon = line.indexOf(':');
		while (colon >= 0 && colon < HEAD) {
			if (ME.contains(lower(wordBefore(line, colon)))) return true;
			colon = line.indexOf(':', colon + 1);
		}
		return false;
	}

	private static ChatLine byArrow(String line, String nick) {
		int end = Math.min(line.length(), HEAD);
		for (int i = 1; i < end; i++) {
			char c = line.charAt(i);
			boolean arrow = ARROWS.indexOf(c) >= 0 || c == '>' && "-=".indexOf(line.charAt(i - 1)) >= 0;
			if (!arrow && c != '>' && SEPARATORS.indexOf(c) < 0) continue;
			int start = skipSpaces(line, i + 1), stop = wordEnd(line, start), after = skipSpaces(line, stop);
			if (stop == start || after >= line.length()) continue;
			char closing = line.charAt(after);
			// "Name » ты) хаха" is a smile: a bracket counts only when it was opened before the arrow
			if (!(closing == ':' && arrow) && !closes(line, i, closing)) continue;
			int left = i;
			while (left > 0 && "-=>".indexOf(line.charAt(left - 1)) >= 0) left--;
			String from = wordBefore(line, left), to = line.substring(start, stop);
			if (isMe(from, nick)) return new ChatLine(Kind.BY_ME, from, line);
			// "[Rank » Nick]" can be the head of the player's own ordinary message
			if (!ME.contains(lower(to)) && !(arrow && to.equalsIgnoreCase(nick))) continue;
			int text = skipSpaces(line, after + 1);
			if (text < line.length() && (line.charAt(text) == ':' || SEPARATORS.indexOf(line.charAt(text)) >= 0)) text = skipSpaces(line, text + 1);
			if (text >= line.length()) continue;
			return new ChatLine(Kind.TO_ME, from.isEmpty() ? nickBefore(line, left, name -> false) : from, line.substring(text));
		}
		return null;
	}

	/**
	 * Splits an ordinary line into its writer and what they wrote, at the first separator with a nick before it; null
	 * for a line nobody wrote, like a server's notice.
	 */
	public static ChatLine written(String line, Predicate<String> online) {
		int end = Math.min(line.length(), HEAD);
		for (int i = 1; i < end; i++) {
			char c = line.charAt(i);
			if (c != ':' && c != '>' && ARROWS.indexOf(c) < 0 && SEPARATORS.indexOf(c) < 0) continue;
			String writer = nickBefore(line, i, online);
			if (writer != null) return new ChatLine(Kind.ORDINARY, writer, line.substring(skipSpaces(line, i + 1)));
		}
		return null;
	}

	/**
	 * The one who wrote an ordinary line, by the first separator with a nick before it: somebody online with nothing
	 * but tags in brackets between the name and the separator, since "Name has won: 100" is a notice. Null otherwise.
	 */
	public static String writer(String line, Predicate<String> online) {
		int end = Math.min(line.length(), HEAD);
		for (int i = 1; i < end; i++) {
			char c = line.charAt(i);
			if (c != ':' && c != '>' && ARROWS.indexOf(c) < 0 && SEPARATORS.indexOf(c) < 0) continue;
			String name = nickBefore(line, i, online);
			if (name == null) continue;
			return online.test(name) && onlyTags(line, line.lastIndexOf(name, i) + name.length(), i) ? name : null;
		}
		return null;
	}

	private static boolean onlyTags(String line, int from, int to) {
		int depth = 0;
		for (int i = from; i < to; i++) {
			char c = line.charAt(i);
			if ("[({<".indexOf(c) >= 0) depth++;
			else if ("])}>".indexOf(c) >= 0) depth--;
			else if (depth <= 0 && Character.isLetterOrDigit(c)) return false;
		}
		return true;
	}

	/** The name among the ranks and clans of a line's head: one known to be online, else the last that isn't a bracketed tag. */
	private static String nickBefore(String line, int end, Predicate<String> online) {
		Matcher nicks = NICK.matcher(line).region(0, end).useTransparentBounds(true);
		String last = null;
		while (nicks.find()) {
			if (online.test(nicks.group())) return nicks.group();
			boolean tag = nicks.start() > 0 && nicks.end() < line.length() && "[(".indexOf(line.charAt(nicks.start() - 1)) >= 0 && "])".indexOf(line.charAt(nicks.end())) >= 0;
			if (!tag) last = nicks.group();
		}
		return last;
	}

	private static boolean isMe(String word, String nick) {
		return word.equalsIgnoreCase(nick) || ME.contains(lower(word));
	}

	private static String lower(String word) {
		return word.toLowerCase(Locale.ROOT);
	}

	private static boolean closes(String line, int before, char closing) {
		char opening = switch (closing) {
			case ']' -> '[';
			case ')' -> '(';
			case '}' -> '{';
			default -> 0;
		};
		if (opening == 0) return false;
		int depth = 0;
		for (int i = 0; i < before; i++) {
			char c = line.charAt(i);
			if (c == opening) depth++;
			else if (c == closing) depth--;
		}
		return depth > 0;
	}

	private static int skipSpaces(String line, int at) {
		while (at < line.length() && line.charAt(at) == ' ') at++;
		return at;
	}

	private static boolean inWord(char c) {
		return Character.isLetterOrDigit(c) || c == '_';
	}

	private static int wordEnd(String line, int at) {
		while (at < line.length() && inWord(line.charAt(at))) at++;
		return at;
	}

	private static String wordBefore(String line, int at) {
		while (at > 0 && !inWord(line.charAt(at - 1)) && "[](){}:".indexOf(line.charAt(at - 1)) < 0) at--;
		int start = at;
		while (start > 0 && inWord(line.charAt(start - 1))) start--;
		return line.substring(start, at);
	}

	private static String firstWord(String line) {
		int at = 0;
		while (at < line.length() && at < 6 && !Character.isLetter(line.charAt(at))) at++;
		return line.substring(at, wordEnd(line, at));
	}
}
