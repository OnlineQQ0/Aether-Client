package dev.aether.prices;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A price as servers write it under a lot: "Цена: 1 250 монет", "Price per item: $1.5k".
 *
 * @param pieces   what the amount buys: 0 for the whole stack, 1 for a single item, more when the line says how many
 * @param currency the same for every way of writing it ("монет" and "coins", "руб." and "₽"), empty when nothing is said
 * @param written  the currency as a price is shown with it, empty for plain coins
 * @param selling  the line tells what the item is bought up for, not what it costs
 */
public record PriceLine(double amount, int pieces, String currency, String written, boolean selling) {
	private static final int LONGEST = 200;
	private static final double MOST = 1e15;

	private static final Pattern WORD = Pattern.compile("(?<!\\p{L})цен[аеуы]|стоимост|price|cost");
	private static final Pattern NOT_ASKED = Pattern.compile("(?:средн|стар|прошл)\\p{L}*\\s+(?:цен|стоимост)|(?:average|avg\\.?|old|last)\\s+price");
	private static final Pattern SELLING = Pattern.compile("скуп|прода(?:ть|ж)|(?<!\\p{L})sell(?!er)");
	private static final Pattern PORTION = Pattern.compile("(?:за|per|for|/)\\s*(\\d{1,5})(?!\\d)\\s*(?:шт|ед|предмет|item|pc|piece)"
			+ "|за\\s*(?:1(?!\\s?[\\d.,])|одну|один|шт|единиц|ед(?!\\p{L}))|/\\s*(?:шт|item|ea(?!\\p{L})|pc)|per\\s+(?:item|piece|unit|one)|(?<!\\p{L})each|apiece");
	private static final Pattern NUMBER = Pattern.compile("(\\d{1,3}(?:[ .,'’_]\\d{3})+(?!\\d)(?:[.,]\\d+)?|\\d+(?:[.,]\\d+)?)"
			+ "(?:\\s*(ккк|кк|к|kkk|kk|k|тысяч[аи]?|тыс|миллиард\\p{L}*|млрд|миллион\\p{L}*|млн|м|bn|b|m)(?!\\p{L}))?");
	private static final Pattern CURRENCY = Pattern.compile("[\\s.]*(?:([\\p{Sc}\\p{So}\\p{Co}])|(\\p{L}{1,16}+)(?!\\p{L}|\\s*:))");
	private static final Pattern ENDING = Pattern.compile("(?:ами|ов|ев|ей|ам|ах|[ыиаяуюоеь]|s)$");
	/** Words that come after a price without being its currency. */
	private static final Set<String> OTHER_WORDS = Set.of("за", "по", "на", "в", "и", "или", "до", "от", "с", "шт", "штук", "штуку", "ед", "x", "х", "всего",
			"осталось", "истекает", "нажмите", "лкм", "пкм", "купить", "per", "each", "apiece", "for", "or", "and", "the", "to", "total", "left", "click", "buy", "ends");

	/** The price in a line, or null when it doesn't name one. */
	public static PriceLine read(String line) {
		return line.length() > LONGEST ? null : in(plain(line));
	}

	/** Small letters, no colour codes, and one kind of space: numbers are written with several. */
	static String plain(String line) {
		char[] text = new char[line.length()];
		int length = 0;
		for (int i = 0; i < text.length; i++) {
			char c = line.charAt(i);
			if (c == '§') i++;
			else text[length++] = c == '\u00a0' || c == '\u202f' || c == '\u2009' ? ' ' : Character.toLowerCase(c);
		}
		return new String(text, 0, length);
	}

	static PriceLine in(String text) {
		// most lines of a lore end here
		if (!text.contains("цен") && !text.contains("стоимост") && !text.contains("price") && !text.contains("cost")) return null;
		Matcher word = WORD.matcher(text);
		if (!word.find() || NOT_ASKED.matcher(text).find()) return null;
		Matcher number = NUMBER.matcher(text);
		Matcher portion = PORTION.matcher(text);
		int pieces = 0, from = word.end();
		if (portion.find()) {
			pieces = portion.group(1) == null ? 1 : Integer.parseInt(portion.group(1));
			// "6400 (100 за шт)": the last number before the words is the one they are about; "за шт: 100" has it after them
			int last = -1;
			number.region(from, Math.max(from, portion.start()));
			while (number.find()) last = number.start();
			from = last >= 0 ? last : Math.max(from, portion.end());
		}
		number.region(from, text.length());
		if (!number.find()) return null;
		double amount = amount(number.group(1), number.group(2));
		if (!(amount > 0 && amount < MOST)) return null;
		String currency = currency(text, number.start(), number.end());
		return new PriceLine(amount, pieces, identity(currency), shown(currency), SELLING.matcher(text).find());
	}

	/** What one item costs when the whole stack has so many. */
	public double each(int count) {
		return amount / (pieces == 0 ? count : pieces);
	}

	/** The sign or word beside the number; a sign in front of it counts more than whatever follows. */
	private static String currency(String text, int start, int end) {
		int before = start;
		while (before > 0 && text.charAt(before - 1) == ' ') before--;
		if (before > 0) {
			int sign = text.codePointBefore(before), type = Character.getType(sign);
			if (type == Character.CURRENCY_SYMBOL || type == Character.PRIVATE_USE) return Character.toString(sign);
		}
		Matcher after = CURRENCY.matcher(text).region(end, text.length());
		if (!after.lookingAt()) return "";
		if (after.group(1) != null) return after.group(1);
		String word = after.group(2);
		if (OTHER_WORDS.contains(word)) return "";
		if (word.startsWith("монет") || word.startsWith("coin") || word.startsWith("коин")) return "coins";
		if (word.equals("р") || word.equals("руб") || word.equals("rub") || word.startsWith("рубл")) return "₽";
		if (word.equals("usd") || word.startsWith("доллар") || word.startsWith("dollar")) return "$";
		if (word.equals("eur") || word.startsWith("евро") || word.startsWith("euro")) return "€";
		return word;
	}

	/** "Рубин", "рубина" and "рубинов" are one currency. */
	private static String identity(String currency) {
		return currency.length() < 4 ? currency : currency.equals("coins") ? currency : ENDING.matcher(currency).replaceFirst("");
	}

	private static String shown(String currency) {
		// a server's own sign is drawn with a font of its own, which the client's line doesn't have
		return currency.equals("coins") || !currency.isEmpty() && Character.getType(currency.codePointAt(0)) == Character.PRIVATE_USE ? "" : currency;
	}

	/** "1 000 000", "1,000,000", "1.5" with an optional "к"/"кк"/"млн"-like suffix. */
	private static double amount(String digits, String suffix) {
		StringBuilder clean = new StringBuilder(digits.length());
		int dots = 0, commas = 0, last = -1;
		for (int i = 0; i < digits.length(); i++) {
			char c = digits.charAt(i);
			if (c == ' ' || c == '\'' || c == '’' || c == '_') continue;
			if (c == '.') dots++;
			if (c == ',') commas++;
			if (c == '.' || c == ',') last = clean.length();
			clean.append(c);
		}
		// one kind only and more than once, or once with three digits after it: it groups thousands. A suffix ("1.500к") or a leading zero says otherwise
		boolean decimal = dots > 0 && commas > 0 || dots + commas == 1 && (clean.length() - last != 4 || suffix != null || clean.charAt(0) == '0');
		StringBuilder number = new StringBuilder(clean.length());
		for (int i = 0; i < clean.length(); i++) {
			char c = clean.charAt(i);
			if (c != '.' && c != ',') number.append(c);
			else if (decimal && i == last) number.append('.');
		}
		return Double.parseDouble(number.toString()) * scale(suffix);
	}

	private static double scale(String suffix) {
		if (suffix == null) return 1;
		return switch (suffix) {
			case "к", "k", "тыс", "тысяч", "тысяча", "тысячи" -> 1e3;
			case "ккк", "kkk", "млрд", "b", "bn" -> 1e9;
			default -> suffix.startsWith("миллиард") ? 1e9 : 1e6;
		};
	}

	public static String format(double value) {
		if (value >= 1000) return String.format(Locale.ROOT, "%,.0f", value).replace(',', ' ');
		String s = String.format(Locale.ROOT, value >= 10 ? "%.1f" : "%.2f", value);
		return s.contains(".") ? s.replaceAll("\\.?0+$", "") : s;
	}

	/** An amount with its currency as {@link #written} has it. */
	public static String format(double value, String written) {
		if (written.isEmpty()) return format(value);
		return written.equals("$") ? "$" + format(value) : format(value) + " " + written;
	}
}
