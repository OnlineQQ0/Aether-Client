package dev.aether.modules;

import dev.aether.mixin.BossHealthOverlayAccessor;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.ui.Draw;
import dev.aether.ui.L;
import dev.aether.util.Chime;
import dev.aether.util.Cooldowns;
import dev.aether.util.Notify;
import dev.aether.util.Projection;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Countdowns to server events, read from what the server already shows: boss bars ("Airdrop | opens in 268 sec")
 * and chat announcements. Listed in the HUD, with a reminder shortly before each one starts. A bar that names a place but
 * no time ("Dark Tower | Defeat the dwarves | Coordinates 3192 2112") is an event going on: it is told when it begins,
 * and its clock counts up. The chat knows of the same, there also over several messages in a row.
 */
public class EventTimers extends Module {
	private static final Pattern EVENT_WORD = Pattern.compile("ивент|событи|аирдроп|айрдроп|эирдроп|мистик|маяк|босс|турнир|\\bairdrop|\\bevents?\\b|\\bboss|\\btournament");
	/** Said without a time or a place, these still mean an event; "boss" alone may be the bar of one standing in front of the player. */
	private static final Pattern SURELY = Pattern.compile("ивент|событи|аирдроп|айрдроп|эирдроп|\\bairdrop|\\bevents?\\b");
	/** The time that is given leads to the end of it, unless it says to the beginning of what: "До ивента осталось 5 минут". */
	private static final Pattern ENDS = Pattern.compile("законч|заверш|оконч|конца|исчезн|закро|закрыти|остал|\\bends?\\b|\\bleft\\b|\\bcloses?\\b|remain|over in");
	private static final Pattern BEGINS = Pattern.compile("до\\s+(?:начал|старт|появл|спавн|ивент|событ|аирдроп|айрдроп|эирдроп)|следующ|откры|откро|начн[её]т|появит|until(?! the end)|\\bstarts?\\b|\\bopens?\\b|\\bnext\\b");
	/** It is over; not "закончится через 5 минут". */
	private static final Pattern OVER = Pattern.compile("законч(?:ил|ен)|заверш(?:ил|ен|ён)|оконч(?:ил|ен)|исчез(?!н)|пропал|разграблен|залутан|забрал|собран|захвачен|\\bended\\b|is over|disappeared|despawned|looted|claimed");
	private static final Pattern STARTS = Pattern.compile("через|начн[её]т|старт|откро|появит|in\\s+\\d|starts?|opens?");
	/** The letter may be the Russian one, which looks the same. */
	private static final Pattern COORDS = Pattern.compile("[xх]\\s*[:=]?\\s*(-?\\d{1,8})(?!\\d)[\\s\\S]{0,16}?z\\s*[:=]?\\s*(-?\\d{1,8})(?!\\d)");
	/** "Координаты 3192 2112", with or without the height in the middle; a time after them is no height. */
	private static final Pattern PLACE = Pattern.compile("(?:координат\\p{L}*|корды|coord(?:inate)?s?)[\\s:=\\[(]*(-?\\d{1,8})[\\s,;/]+(-?\\d{1,8})(?!\\d)"
		+ "(?:[\\s,;/]+(-?\\d{1,8})(?![\\d:%]|\\s*(?:сек|мин|час|sec|min|hour|[смчsmh](?!\\p{L}))))?");
	/** "Airdrop | 1200 64 -300": nothing but numbers between two strokes, or at the end of a line about an event. */
	private static final Pattern BARE = Pattern.compile("(?:^|[|¦│•:])\\s*(-?\\d{2,6})[\\s,;]+(-?\\d{1,6})(?:[\\s,;]+(-?\\d{2,6}))?\\s*(?:$|[|¦│•])");
	private static final Pattern AT_THE_END = Pattern.compile("(?<![\\d/])(-?\\d{2,6})[\\s,;]+(-?\\d{1,6})(?:[\\s,;]+(-?\\d{2,6}))?[\\s.!)]*$");
	/** "[3192, 64, 2112]" */
	private static final Pattern IN_BRACKETS = Pattern.compile("[\\[(]\\s*(-?\\d{1,6})[\\s,;]+(-?\\d{1,6})(?:[\\s,;]+(-?\\d{1,6}))?\\s*[\\])]");
	/** What stands between the name and the numbers: "Аирдроп появился на координатах 900 -300" is called "Аирдроп". */
	private static final Pattern TAIL = Pattern.compile("(?iu)(?:[\\s:,.!\\[(-]+(?:откр\\p{L}*|нач[ан]\\p{L}*|старт\\p{L}*|появ\\p{L}*|законч\\p{L}*|заверш\\p{L}*|исчезн\\p{L}*|остал\\p{L}*|конца|до|будет|через|спустя|на|в|по|координат\\p{L}*|корды|coord\\p{L}*|starts?|opens?|ends?|appeared|spawned|has|at|in))*[\\s:,.!\\[(-]*$");
	/** Little pictures and strokes before the first word. */
	private static final Pattern ORNAMENT = Pattern.compile("^[^\\p{L}\\p{N}\\[(«\"]+");
	/** After a name: here begins what that player says. */
	private static final Pattern SAYS = Pattern.compile("[^\\p{L}\\p{N}]{0,4}?[»›➜→➟▶⮞➔|>]");
	/** After a name: the server tells what that player did. */
	private static final Pattern DID = Pattern.compile("\\s+(?:вызвал|призвал|запустил|открыл|наш[её]л|summoned|called|started|opened|found)");
	/** Longest countdown that counts as an event. */
	private static final double MAX_SECONDS = 6 * 3600;

	private final BoolSetting bossBars = bool("boss_bars", "Read boss bars", true);
	private final BoolSetting chat = bool("chat", "Read chat announcements", true);
	private final BoolSetting remind = bool("remind", "Remind before the start", true);
	private final NumberSetting remindAt = number("remind_at", "Remind this long before", 60, 5, 600, 5, "s").visibleWhen(remind::get);
	private final BoolSetting sound = bool("sound", "Reminder sound", true).visibleWhen(remind::get);
	private final BoolSetting mark = bool("mark", "Mark the place", true);

	private static final class Event {
		String name, coords, lastText;
		long end;
		/** Going on since then; 0 for one that is still to come. */
		long since;
		/** One going on whose end is known. */
		boolean ends;
		/** Told in the chat only, so nobody will say when it is over: forgotten then, or once the player has been there. */
		long forgetAt;
		/** It was going on already when the player came. */
		boolean late;
		boolean fromBar, reminded;
	}

	private final Map<String, Event> events = new LinkedHashMap<>();
	/** What each boss bar said when it was last read, and the event it belongs to (null: it names none). */
	private record Read(Component name, String key) {
	}

	private final Map<UUID, Read> bars = new HashMap<>();
	/** An event told already: moving between the server's worlds takes its bar away and brings it back. */
	private record Going(long since, boolean late, long lastSeen, String coords) {
	}

	private final Map<String, Going> going = new HashMap<>();
	private static final long SAME_EVENT = 10 * 60_000, ARRIVING = 8_000, CHAT_EVENT = 10 * 60_000;
	private Object level;
	private long levelAt;
	/** The server's last word in the chat about an event; the next line may only add the place or the time to it. */
	private String announced;
	private long announcedAt;
	private static final long ONE_ANNOUNCEMENT = 1_000;

	/** An event's place in the world one is in now, with what stands over it. */
	private record Mark(double x, double z, String text) {
	}

	private List<Mark> marks = List.of();
	private static final float LABEL = 0.8f;
	private static final int LABEL_HEIGHT = 12, EDGE = 6;
	/** Closer than this one is there. */
	private static final double THERE = 12;
	private final float[] at = new float[3];
	private static final Pattern DIGIT = Pattern.compile("\\d"), HEAD_END = Pattern.compile("[|¦│•\\n]"), NOT_WORD = Pattern.compile("[^\\p{L}\\p{N}]");

	public EventTimers() {
		super("event_timers", "Event Timers", "Countdowns to airdrops and server events", Category.HUD, "clock");
		enabledByDefault = true;
	}

	public void reset() {
		events.clear();
		going.clear();
	}

	@Override
	public void onDisable() {
		events.clear();
	}

	/** What comes before the time in a line is the event's name: "Mythic Airdrop | opens in 268 sec" gives "Mythic Airdrop". */
	private static String nameOf(String text) {
		String head = HEAD_END.split(ORNAMENT.matcher(text).replaceFirst(""), 2)[0];
		Matcher time = DIGIT.matcher(head);
		if (time.find()) head = head.substring(0, time.start());
		String name = TAIL.matcher(head).replaceFirst("").trim();
		if (name.isEmpty()) return L.tr("aether.event_timers.event", "Event");
		return name.length() > 26 ? name.substring(0, 25) + "…" : name;
	}

	private static String keyOf(String name) {
		return NOT_WORD.matcher(name.toLowerCase(Locale.ROOT)).replaceAll("");
	}

	private static boolean ending(String lower) {
		return ENDS.matcher(lower).find() && !BEGINS.matcher(lower).find();
	}

	/** Reads one line; returns the key of the event it updated, or null. */
	private String read(String text, boolean fromBar) {
		String lower = text.toLowerCase(Locale.ROOT);
		double seconds = Cooldowns.parseTime(lower);
		if (seconds <= 0 || seconds > MAX_SECONDS) return fromBar && !OVER.matcher(lower).find() ? readGoing(text, 0, true) : null;
		if (ending(lower)) return fromBar || placeIn(lower) != null || events.containsKey(keyOf(nameOf(text))) ? readGoing(text, seconds, fromBar) : null;
		String name = nameOf(text), key = keyOf(name);
		long now = System.currentTimeMillis();
		long end = now + Math.round(seconds * 1000);
		Event e = events.get(key);
		// the same words as before ("in 5 minutes"): the clock keeps running from the last change
		if (e != null && text.equals(e.lastText)) return key;
		if (e == null) {
			e = new Event();
			e.name = name;
			e.end = end;
			// already inside the reminder window: there's nothing to warn about any more
			e.reminded = seconds <= remindAt.get();
			events.put(key, e);
		} else if (Math.abs(e.end - end) > 1500 || e.since != 0) {
			// whole-second text would make the timer jitter; only follow real changes
			e.end = end;
			e.since = 0;
			if (seconds > remindAt.get()) e.reminded = false;
		}
		e.fromBar |= fromBar;
		e.lastText = text;
		String place = placeIn(lower);
		if (place != null) e.coords = place;
		return key;
	}

	private static String placeIn(String lower) {
		for (Pattern written : new Pattern[]{PLACE, IN_BRACKETS, BARE, AT_THE_END}) {
			Matcher named = written.matcher(lower);
			if (written == AT_THE_END && !SURELY.matcher(lower).find()) continue;
			if (named.find()) return named.group(1) + " " + (named.group(3) == null ? named.group(2) : named.group(3));
		}
		Matcher c = COORDS.matcher(lower);
		return c.find() ? c.group(1) + " " + c.group(2) : null;
	}

	/** A bar without a time, or with the one left: an event that is going on, if it says where, or names itself one. A boss with its health doesn't. */
	private String readGoing(String text, double left, boolean fromBar) {
		String lower = text.toLowerCase(Locale.ROOT), place = placeIn(lower);
		if (place == null && !SURELY.matcher(lower).find()) return null;
		String name = nameOf(text), key = keyOf(name);
		Event e = events.computeIfAbsent(key, k -> new Event());
		long now = System.currentTimeMillis(), end = now + Math.round(left * 1000);
		e.name = name;
		e.fromBar |= fromBar;
		e.forgetAt = left > 0 ? end : now + CHAT_EVENT;
		e.lastText = text;
		if (place != null) e.coords = place;
		e.ends = left > 0;
		// whole seconds would make the clock jitter
		if (e.ends && Math.abs(e.end - end) > 1500) e.end = end;
		if (e.since != 0) return key;
		Going before = going.get(key);
		boolean told = before != null && now - before.lastSeen < SAME_EVENT && Objects.equals(before.coords, e.coords);
		e.since = told ? before.since : now;
		e.late = told ? before.late : now - levelAt < ARRIVING;
		if (!told) tellGoing(e);
		return key;
	}

	private void tellGoing(Event e) {
		String where = e.coords == null ? "" : " (" + e.coords + ")";
		Notify.show(Notify.Kind.EVENTS, Component.literal((e.late ? L.tr("aether.event_timers.going", "%s is on", e.name) : L.tr("aether.event_timers.began", "%s has begun", e.name)) + where)
			.withStyle(ChatFormatting.GOLD), sound.get() ? Chime.EVENT : null);
	}

	/** Nobody will say when an event known from the chat alone is over. */
	private boolean forgotten(Event e, long now) {
		if (e.fromBar) return false;
		double[] place = placeHere(e.coords);
		return now > e.forgetAt || place != null && Math.hypot(place[0] - mc.player.getX(), place[1] - mc.player.getZ()) < THERE;
	}

	/** A chat or action bar line from the server. */
	public void onMessage(String text) {
		if (!isEnabled() || !chat.get() || text.startsWith("[Aether]")) return;
		String line = text.toLowerCase(Locale.ROOT), said = text;
		boolean over = OVER.matcher(line).find();
		if (over && !events.isEmpty() && !fromPlayer(line)) finish(line);
		long now = System.currentTimeMillis();
		if (!EVENT_WORD.matcher(line).find()) {
			if (now - announcedAt > ONE_ANNOUNCEMENT || Cooldowns.parseTime(line) <= 0 && placeIn(line) == null) return;
			said = announced + " | " + text;
		}
		if (fromPlayer(line)) return;
		announced = said;
		announcedAt = now;
		String lower = said.toLowerCase(Locale.ROOT);
		if ((STARTS.matcher(lower).find() || ending(lower)) && read(said, false) != null) return;
		if (!over && SURELY.matcher(lower).find() && placeIn(lower) != null) readGoing(said, 0, false);
	}

	/** The chat says that an event it told of is over; one with a bar of its own ends with that. */
	private void finish(String line) {
		String letters = keyOf(line), place = placeIn(line);
		events.entrySet().removeIf(entry -> !entry.getValue().fromBar && entry.getValue().since != 0
			&& (letters.contains(entry.getKey()) || place != null && place.equals(entry.getValue().coords)));
	}

	/**
	 * Players talk about events as well. Their lines begin with a name from the player list, while the server's own ones
	 * get to one later, if at all: "Аирдроп вызвал Steve", "Игрок Steve вызвал аирдроп".
	 */
	private boolean fromPlayer(String line) {
		if (mc.getConnection() == null) return false;
		int first = line.length(), end = 0;
		for (var info : mc.getConnection().getListedOnlinePlayers()) {
			String name = info.getProfile().name().toLowerCase(Locale.ROOT);
			int at = name.isEmpty() ? -1 : wordAt(line, name);
			if (at < 0 || at >= first) continue;
			first = at;
			end = at + name.length();
		}
		if (first == line.length()) return false;
		String after = line.substring(end);
		if (SAYS.matcher(after).lookingAt()) return true;
		Matcher event = EVENT_WORD.matcher(line);
		if (event.find() && event.start() < first || DID.matcher(after).lookingAt()) return false;
		String before = line.substring(0, first).stripTrailing();
		return !before.endsWith("игрок") && !before.endsWith("игроком") && !before.endsWith("player");
	}

	private static int wordAt(String line, String name) {
		for (int at = line.indexOf(name); at >= 0; at = line.indexOf(name, at + 1)) {
			int end = at + name.length();
			if ((at == 0 || !inName(line.charAt(at - 1))) && (end == line.length() || !inName(line.charAt(end)))) return at;
		}
		return -1;
	}

	private static boolean inName(char c) {
		return Character.isLetterOrDigit(c) || c == '_';
	}

	@Override
	public void onTick() {
		if (level != mc.level) {
			level = mc.level;
			levelAt = System.currentTimeMillis();
		}
		placeMarks();
		if (events.isEmpty() && bars.isEmpty() && ((BossHealthOverlayAccessor) mc.gui.getBossOverlay()).aether$events().isEmpty()) return;
		Set<String> seen = new HashSet<>();
		var shown = ((BossHealthOverlayAccessor) mc.gui.getBossOverlay()).aether$events();
		if (bossBars.get()) {
			for (var entry : shown.entrySet()) {
				Component name = entry.getValue().getName();
				Read last = bars.get(entry.getKey());
				// the server puts a new text into the bar when it changes one; the same object says what it said before
				if (last == null || last.name != name || last.key != null && !events.containsKey(last.key)) {
					last = new Read(name, read(name.getString(), true));
					bars.put(entry.getKey(), last);
				}
				if (last.key != null) seen.add(last.key);
			}
		}
		if (bars.size() > shown.size()) bars.keySet().retainAll(shown.keySet());
		long now = System.currentTimeMillis();
		for (var it = events.entrySet().iterator(); it.hasNext(); ) {
			var entry = it.next();
			Event e = entry.getValue();
			if (e.since == 0 && !e.fromBar && e.coords != null && now >= e.end) {
				e.since = now;
				e.forgetAt = now + CHAT_EVENT;
				tellGoing(e);
			}
			// a bar going away means it's over; others run out, staying a moment at zero
			if (e.since != 0 && forgotten(e, now) || e.fromBar && !seen.contains(entry.getKey()) || e.since == 0 && now - e.end > 3000) {
				it.remove();
				continue;
			}
			if (e.since != 0) {
				going.put(entry.getKey(), new Going(e.since, e.late, now, e.coords));
				continue;
			}
			if (remind.get() && !e.reminded && e.end - now <= remindAt.get() * 1000) {
				e.reminded = true;
				String where = e.coords == null ? "" : " (" + e.coords + ")";
				Notify.show(Notify.Kind.EVENTS, Component.literal(L.tr("aether.event_timers.soon", "%s starts in %s", e.name, format(e.end - now)) + where).withStyle(ChatFormatting.GOLD), sound.get() ? Chime.EVENT : null);
			}
		}
	}

	/**
	 * Servers give the coordinates of the overworld. The Nether is eight times smaller, so there the way leads to an eighth
	 * of them; other dimensions have no such place, and null is returned.
	 */
	private double[] placeHere(String coords) {
		if (coords == null || mc.level == null) return null;
		boolean nether = mc.level.dimensionType().coordinateScale() == 8;
		if (!nether && mc.level.dimension() == Level.END) return null;
		int gap = coords.indexOf(' ');
		double scale = nether ? 8 : 1;
		return new double[]{Integer.parseInt(coords.substring(0, gap)) / scale, Integer.parseInt(coords.substring(gap + 1)) / scale};
	}

	/** The coordinates to go to from here, as they are written in the HUD. */
	private String written(String coords) {
		double[] place = placeHere(coords);
		if (place == null || mc.level.dimensionType().coordinateScale() != 8) return coords;
		return L.tr("aether.event_timers.nether", "%d %d in the Nether", Math.round(place[0]), Math.round(place[1]));
	}

	private void placeMarks() {
		if (!mark.get() || events.isEmpty()) {
			marks = List.of();
			return;
		}
		List<Mark> placed = new ArrayList<>();
		for (Event e : events.values()) {
			double[] place = placeHere(e.coords);
			if (place == null) continue;
			double away = Math.hypot(place[0] - mc.player.getX(), place[1] - mc.player.getZ());
			if (away > THERE) placed.add(new Mark(place[0], place[1], e.name + "  ·  " + L.tr("aether.event_timers.away", "%d m", Math.round(away))));
		}
		marks = placed;
	}

	/** Over the place while it is in view, at the side of the screen one has to turn to otherwise. */
	public void renderHud(GuiGraphics g) {
		if (!isEnabled() || marks.isEmpty() || mc.screen instanceof AbstractContainerScreen<?>) return;
		int text = dev.aether.config.ConfigManager.THEME.text(), row = 0;
		float pixels = Draw.pixelScale;
		for (Mark mark : marks) {
			// how high it stands isn't known: at the height of the eyes, so it lies on the horizon
			double y = Projection.camera().y;
			int width = Math.round(Draw.width(mark.text) * LABEL) + 8;
			boolean inView = Projection.toScreen(mark.x, y, mark.z, g.guiWidth(), g.guiHeight(), at) && at[0] > EDGE && at[0] < g.guiWidth() - EDGE;
			float x = at[0] - width / 2f, top = at[1] - LABEL_HEIGHT - 4;
			boolean right = false;
			if (!inView) {
				double angle = Math.toDegrees(Math.atan2(mark.z - mc.player.getZ(), mark.x - mc.player.getX())) - 90 - mc.player.getYRot();
				right = Mth.wrapDegrees(angle) > 0;
				x = right ? g.guiWidth() - EDGE - width : EDGE;
				top = g.guiHeight() / 2f - 30 - row++ * (LABEL_HEIGHT + 2);
			}
			x = Math.round(Mth.clamp(x, EDGE, g.guiWidth() - EDGE - width) * pixels) / pixels;
			top = Math.round(Mth.clamp(top, EDGE, g.guiHeight() - 60) * pixels) / pixels;
			g.pose().pushMatrix();
			g.pose().translate(x, top);
			Draw.begin(g);
			Draw.menuPanel(g, 0, 0, width, LABEL_HEIGHT);
			// a stroke in the accent at the side the place is on, below the label when it is in view
			if (inView) Draw.round(g, width / 2 - 1, LABEL_HEIGHT + 1, width / 2 + 1, LABEL_HEIGHT + 4, 1, Draw.LILAC);
			else Draw.round(g, right ? width + 1 : -3, 3, right ? width + 3 : -1, LABEL_HEIGHT - 3, 1, Draw.LILAC);
			Draw.end(g);
			Draw.scaled(g, mark.text, 4, 2.5f, LABEL, text, false);
			g.pose().popMatrix();
		}
	}

	private static String format(long ms) {
		long s = Math.max(0, (ms + 999) / 1000);
		if (s >= 3600) return String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
		return String.format("%d:%02d", s / 60, s % 60);
	}

	/** One line per event for the HUD: name, time left or gone, coordinates if the server gave them. */
	public List<String[]> lines() {
		List<String[]> out = new ArrayList<>();
		if (!isEnabled()) return out;
		long now = System.currentTimeMillis();
		for (Event e : events.values()) {
			String clock = "  " + (e.since == 0 ? format(e.end - now) : e.ends ? L.tr("aether.event_timers.left", "%s left", format(e.end - now)) : L.tr("aether.event_timers.for", "on for %s", format(now - e.since)));
			if (e.since != 0 && e.late && !e.ends) clock = "";
			String text = e.name + clock + (e.coords == null ? "" : "  " + written(e.coords));
			out.add(new String[]{text, e.since == 0 && e.end - now <= remindAt.get() * 1000 ? "soon" : ""});
		}
		return out;
	}
}
