package dev.aether.prices;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The prices seen on one server. A kind is {@link Goods} together with the currency: what costs coins and what costs
 * rubies are two markets. Times are in minutes.
 */
final class PriceBook {
	static final int LOTS = 64, KINDS = 3000, CURRENCIES = 16;
	/** Fewer lots than this say nothing about what is usual. */
	static final int ENOUGH = 5;
	private static final int DAY = 24 * 60, KEPT = 14 * DAY;

	/** The lots of a kind, the oldest first. Never changed, only replaced: the thread that saves reads them too. */
	private record Seen(double[] units, int[] minutes, int[] marks, double usual) {
		private static final Seen NONE = new Seen(new double[0], new int[0], new int[0], 0);

		Seen(double[] units, int[] minutes, int[] marks) {
			this(units, minutes, marks, median(units));
		}

		private static double median(double[] units) {
			if (units.length < ENOUGH) return 0;
			double[] sorted = units.clone();
			Arrays.sort(sorted);
			int middle = sorted.length / 2;
			return sorted.length % 2 == 1 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2;
		}

		boolean has(int mark, int since) {
			for (int i = marks.length - 1; i >= 0; i--) if (marks[i] == mark && minutes[i] > since) return true;
			return false;
		}

		Seen with(double unit, int minute, int mark) {
			int from = Math.max(0, units.length - LOTS + 1);
			while (from < units.length && minutes[from] <= minute - KEPT) from++;
			int length = units.length - from;
			double[] moreUnits = Arrays.copyOfRange(units, from, units.length + 1);
			int[] moreMinutes = Arrays.copyOfRange(minutes, from, units.length + 1), moreMarks = Arrays.copyOfRange(marks, from, units.length + 1);
			moreUnits[length] = unit;
			moreMinutes[length] = minute;
			moreMarks[length] = mark;
			return new Seen(moreUnits, moreMinutes, moreMarks);
		}

		/** Both together in the order of their times. */
		Seen with(Seen other) {
			Seen all = NONE;
			for (int mine = 0, theirs = 0; mine < units.length || theirs < other.units.length; ) {
				boolean next = theirs == other.units.length || mine < units.length && minutes[mine] <= other.minutes[theirs];
				Seen from = next ? this : other;
				int at = next ? mine++ : theirs++;
				if (!all.has(from.marks[at], from.minutes[at] - DAY)) all = all.with(from.units[at], from.minutes[at], from.marks[at]);
			}
			return all;
		}
	}

	/** The kind not seen for the longest comes first. */
	private final LinkedHashMap<String, Seen> kinds = new LinkedHashMap<>();
	/** How each currency is written beside a price. */
	private final Map<String, String> currencies = new HashMap<>();

	private static String kind(String goods, String currency) {
		return goods + "|" + currency;
	}

	/** Takes a lot down; false when it is known already. */
	boolean add(Lot lot, int minute) {
		String written = currencies.get(lot.currency());
		if (written == null && currencies.size() >= CURRENCIES) return false;
		// "рубинов" goes with most amounts, "рубина" with few
		if (written == null || written.length() < lot.written().length()) currencies.put(lot.currency(), lot.written());

		String kind = kind(lot.goods(), lot.currency());
		Seen seen = kinds.remove(kind);
		if (seen == null) {
			seen = Seen.NONE;
			if (kinds.size() >= KINDS) kinds.pollFirstEntry();
		}
		boolean known = seen.has(lot.mark(), minute - (lot.signed() ? DAY : 60));
		// three digits after the point are plenty, and a third of a coin doesn't fill the file with threes
		kinds.put(kind, known ? seen : seen.with(Math.round(lot.unit() * 1000) / 1000.0, minute, lot.mark()));
		return !known;
	}

	/** Adds what another book knows; it isn't used any more. */
	void take(PriceBook other) {
		other.currencies.forEach((currency, written) -> {
			if (currencies.size() < CURRENCIES || currencies.containsKey(currency)) currencies.merge(currency, written, (known, more) -> known.length() < more.length() ? more : known);
		});
		other.kinds.forEach((kind, seen) -> {
			if (!currencies.containsKey(kind.substring(kind.lastIndexOf('|') + 1))) return;
			Seen known = kinds.remove(kind);
			if (known == null && kinds.size() >= KINDS) kinds.pollFirstEntry();
			kinds.put(kind, known == null ? seen : known.with(seen));
		});
	}

	/** What one of these usually costs, or 0 when too few were seen. */
	double usual(String goods, String currency) {
		Seen seen = kinds.get(kind(goods, currency));
		return seen == null ? 0 : seen.usual;
	}

	/** The currencies a thing has a usual price in, the most common first and no two that are written the same. */
	List<String> currenciesOf(String goods) {
		List<String> found = new ArrayList<>(2);
		for (String currency : currencies.keySet()) if (usual(goods, currency) > 0) found.add(currency);
		if (found.size() > 1) found.sort(Comparator.comparingInt(currency -> -kinds.get(kind(goods, currency)).units.length));
		Set<String> written = new HashSet<>();
		found.removeIf(currency -> !written.add(written(currency)));
		return found;
	}

	String written(String currency) {
		return currencies.getOrDefault(currency, "");
	}

	int size() {
		return kinds.size();
	}

	/** The file's text, made from what is known now whenever it is asked for. */
	Supplier<String> text(int now) {
		Map<String, Seen> kinds = new LinkedHashMap<>(this.kinds);
		Map<String, String> currencies = Map.copyOf(this.currencies);
		return () -> {
			StringWriter text = new StringWriter();
			try (JsonWriter json = new JsonWriter(text)) {
				json.beginObject().name("at").value(now).name("currencies").beginObject();
				for (var currency : currencies.entrySet()) json.name(currency.getKey()).value(currency.getValue());
				json.endObject().name("kinds").beginObject();
				for (var kind : kinds.entrySet()) {
					json.name(kind.getKey()).beginArray();
					Seen seen = kind.getValue();
					for (int i = 0; i < seen.units.length; i++) {
						double unit = seen.units[i];
						if (unit == (long) unit) json.value((long) unit);
						else json.value(unit);
						json.value(now - seen.minutes[i]).value(seen.marks[i]);
					}
					json.endArray();
				}
				json.endObject().endObject();
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
			return text.toString();
		};
	}

	/** Reads what {@link #text} wrote, without the lots that are too old by now. */
	static PriceBook read(String text, int now) throws IOException {
		PriceBook book = new PriceBook();
		JsonReader json = new JsonReader(new StringReader(text));
		int at = now;
		json.beginObject();
		while (json.hasNext()) {
			switch (json.nextName()) {
				// a clock that was ahead would keep its lots for ever
				case "at" -> at = Math.min(now, json.nextInt());
				case "currencies" -> {
					json.beginObject();
					while (json.hasNext()) book.currencies.put(json.nextName(), json.nextString());
					json.endObject();
				}
				case "kinds" -> {
					json.beginObject();
					while (json.hasNext()) {
						String kind = json.nextName();
						Seen seen = seen(json, at, now);
						if (seen.units.length > 0) book.kinds.put(kind, seen);
					}
					json.endObject();
				}
				default -> json.skipValue();
			}
		}
		json.endObject();
		// there is only room for so many
		book.currencies.keySet().removeIf(currency -> book.kinds.keySet().stream().noneMatch(kind -> kind.endsWith("|" + currency)));
		return book;
	}

	private static Seen seen(JsonReader json, int at, int now) throws IOException {
		double[] units = new double[LOTS];
		int[] minutes = new int[LOTS], marks = new int[LOTS];
		int length = 0;
		json.beginArray();
		while (json.hasNext()) {
			double unit = json.nextDouble();
			int minute = at - json.nextInt(), mark = json.nextInt();
			if (minute <= now - KEPT || length == LOTS) continue;
			units[length] = unit;
			minutes[length] = minute;
			marks[length++] = mark;
		}
		json.endArray();
		return length == 0 ? Seen.NONE : new Seen(Arrays.copyOf(units, length), Arrays.copyOf(minutes, length), Arrays.copyOf(marks, length));
	}
}
