package dev.aether.prices;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.world.item.ItemStack;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A price as servers write it under a lot: "Цена: 1 250 монет", "Price per item: $1.5k".
 *
 * @param pieces   what the amount buys: 0 for the stack it is written on, 1 for a single item, more when the line says how
 *                 many, {@link #FULL_STACK} for as many as go into a slot
 * @param currency the same for every way of writing it ("монет" and "coins", "руб." and "₽"), empty when nothing is said
 * @param written  the currency as a price is shown with it, empty for plain coins
 * @param selling  the line tells what the item is bought up for, not what it costs
 */
public record PriceLine(double amount, int pieces, String currency, String written, boolean selling) {
	public static final int FULL_STACK = -1;
	private static final int LONGEST = 200;
	private static final double MOST = 1e15;

	private static final Pattern WORD = Pattern.compile("(?<!\\p{L})цен[аеуы]|стоимост|price|costs?(?!\\p{L})");
	private static final Pattern NOT_ASKED = Pattern.compile("(?:средн|стар|прошл|последн|рыночн)\\p{L}*\\s+(?:цен|стоимост)|(?:average|avg\\.?|old|last|market)\\s+price"
			// "Цена: договорная, пишите 24/7"
			+ "|(?:цен|стоимост|price|cost)[^\\d]*(?:договорн|бесплатн|negotiable|free(?!\\p{L}))");
	private static final Pattern SELLING = Pattern.compile("скуп|прода(?:ть|ж)|(?<!\\p{L})sell(?!er)");
	private static final String PIECES = "(?:шт|ед(?!\\p{L})|предмет|item|pcs?(?!\\p{L})|piece)";
	/** "За 16 шт", "Цена (64 шт): ", "Price for x64: "; a stack; one. */
	private static final Pattern PORTION = Pattern.compile("(?:за|per|for|/|(?:цен[аы]|стоимость|price|cost)\\s*\\(?)\\s*[xх×]?(\\d{1,5})(?!\\d)(?:\\s*" + PIECES + "|(?=\\s?\\)?:(?!\\d)))"
			+ "|(?<!\\p{L})(стак|stack)"
			+ "|за\\s*(?:1(?!\\s?[\\d.,])|одну|один|шт|единиц|ед(?!\\p{L}))|/\\s*(?:шт|ед(?!\\p{L})|item|ea(?!\\p{L})|pc)|per\\s+(?:item|piece|unit|one)|(?<!\\p{L})each|apiece");
	private static final Pattern NUMBER = Pattern.compile("(\\d{1,3}(?:[ .,'’_]\\d{3})+(?!\\d)(?:[.,]\\d+)?|\\d+(?:[.,]\\d+)?)"
			+ "(?:\\s*(ккк|кк|к|kkk|kk|k|тысяч[аи]?|тыс|миллиард\\p{L}*|млрд|миллион\\p{L}*|млн|м|bn|b|m)(?!\\p{L}))?");
	private static final String SPAN = "(?:д(?:н(?:ей|я)|ень)?|ч(?:ас(?:а|ов)?)?|мин(?:ут[аыу]?)?|сек(?:унд[аыу]?)?|d(?:ays?)?|h(?:ours?|rs?)?|min(?:ute)?s?|sec(?:ond)?s?)(?!\\p{L})\\.?";
	/** Numbers beside a price that aren't one: how many, a percentage, a date, the time of day, a span of time ("5m" alone is five million). */
	private static final Pattern NO_AMOUNT = Pattern.compile("\\d+\\s?" + PIECES + "|\\d+\\s?\\)?:(?!\\d)|\\d+(?:[.,]\\d+)?\\s?%"
			+ "|\\d{1,2}([./-])\\d{1,2}\\1\\d{2,4}(?!\\d)|\\d{4}-\\d\\d-\\d\\d|\\d{1,2}(?::\\d\\d)+"
			+ "|(?:\\d+\\s?" + SPAN + "|\\d+\\s?[мm](?=\\s?\\d+\\s?[сs](?!\\p{L})))(?:\\s?\\d+\\s?(?:" + SPAN + "|[мсms](?!\\p{L})\\.?))*");
	/** A sign, but not a line, an arrow or a tick beside the price; a word, or two for "игровых монет". */
	private static final Pattern CURRENCY = Pattern.compile("[\\s.]*(?:([\\p{Sc}\\p{Co}[\\p{So}&&[^\\u2500-\\u259f\\u25b2-\\u25c5\\u2713-\\u2718\\u2794-\\u27be]]])"
			+ "|((\\p{L}{1,16}+)(?:\\s(?:монет|coin)\\p{L}*)?)(?!\\p{L}|\\s*:))");
	private static final Pattern ENDING = Pattern.compile("(?:ами|ов|ев|ей|ам|ах|[ыиаяуюоеь]|s)$");
	/** Words that come after a price without being its currency. */
	private static final Set<String> OTHER_WORDS = Set.of("за", "по", "на", "в", "и", "или", "до", "от", "с", "шт", "штук", "штуку", "ед", "x", "х", "всего",
			"осталось", "истекает", "нажмите", "лкм", "пкм", "купить", "per", "each", "apiece", "for", "or", "and", "the", "to", "total", "left", "click", "buy", "ends");

	/** The price in a line, or null when it doesn't name one. */
	public static PriceLine read(String line) {
		return line.length() > LONGEST ? null : in(plain(line));
	}

	/** The same for a line as it is shown: what is struck through is the price from before. */
	public static PriceLine read(Component line) {
		String text = line.getString();
		PriceLine price = read(text);
		if (price == null) return null;
		StringBuilder left = new StringBuilder(text.length());
		line.visit((style, part) -> {
			if (!style.isStrikethrough()) left.append(part);
			return Optional.empty();
		}, Style.EMPTY);
		return left.length() == text.length() ? price : read(left.toString());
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
		Matcher number = NUMBER.matcher(text), other = NO_AMOUNT.matcher(text);
		Matcher portion = PORTION.matcher(text);
		int pieces = 0, from = word.end();
		String currency = "";
		if (portion.find()) {
			pieces = portion.group(1) != null ? Integer.parseInt(portion.group(1)) : portion.group(2) != null ? FULL_STACK : 1;
			// "6400 монет (100 за шт)": the last number before the words is the one they are about; "за шт: 100" has it after them
			int last = -1, before = Math.max(from, portion.start());
			for (int at = from; amount(number, other, at, before); at = number.end()) {
				last = number.start();
				if (currency.isEmpty()) currency = currency(text, last, number.end());
			}
			from = last >= 0 ? last : Math.max(from, portion.end());
		}
		if (!amount(number, other, from, text.length())) return null;
		double amount = amount(number.group(1), number.group(2));
		if (!(amount > 0 && amount < MOST)) return null;
		String beside = currency(text, number.start(), number.end());
		if (!beside.isEmpty()) currency = beside;
		return new PriceLine(amount, pieces, identity(currency), shown(currency), SELLING.matcher(text).find());
	}

	/** Finds the next number that can be an amount of money. */
	private static boolean amount(Matcher number, Matcher other, int from, int to) {
		while (number.region(from, to).find()) {
			if (!other.region(number.start(), to).lookingAt()) return true;
			from = other.end();
		}
		return false;
	}

	/** What one item costs when this is written on the stack. */
	public double each(ItemStack stack) {
		return amount / (pieces == 0 ? stack.getCount() : pieces == FULL_STACK ? stack.getMaxStackSize() : pieces);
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
		if (OTHER_WORDS.contains(after.group(3))) return "";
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
