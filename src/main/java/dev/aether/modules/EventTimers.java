package dev.aether.modules;

import dev.aether.mixin.BossHealthOverlayAccessor;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.ui.L;
import dev.aether.util.Chat;
import dev.aether.util.Cooldowns;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Countdowns to server events, read from what the server already shows: boss bars ("Airdrop | opens in 268 sec")
 * and chat announcements. Listed in the HUD, with a reminder shortly before each one starts.
 */
public class EventTimers extends Module {
	private static final Pattern EVENT_WORD = Pattern.compile("ивент|событи|аирдроп|айрдроп|эирдроп|мистик|маяк|босс|турнир|airdrop|event|boss|tournament");
	private static final Pattern STARTS = Pattern.compile("через|начн[её]т|старт|откро|появит|in\\s+\\d|starts?|opens?");
	private static final Pattern COORDS = Pattern.compile("x\\s*[:=]?\\s*(-?\\d+).{0,12}?z\\s*[:=]?\\s*(-?\\d+)");
	private static final Pattern TAIL = Pattern.compile("(?iu)[\\s:,.-]*(откроется|открытие|начнется|начнётся|начало|старт|появится|будет|через|starts?|opens?|in|спустя)?[\\s:,.-]*(через|in)?[\\s:,.-]*$");
	/** Longest countdown that counts as an event. */
	private static final double MAX_SECONDS = 6 * 3600;

	private final BoolSetting bossBars = bool("boss_bars", "Read boss bars", true);
	private final BoolSetting chat = bool("chat", "Read chat announcements", true);
	private final BoolSetting remind = bool("remind", "Remind before the start", true);
	private final NumberSetting remindAt = number("remind_at", "Remind this long before", 60, 5, 600, 5, "s").visibleWhen(remind::get);
	private final BoolSetting sound = bool("sound", "Reminder sound", true).visibleWhen(remind::get);

	private static final class Event {
		String name, coords, lastText;
		long end;
		boolean fromBar, reminded;
	}

	private final Map<String, Event> events = new LinkedHashMap<>();
	/** What each boss bar said when it was last read, and the event it belongs to (null: it names none). */
	private record Read(Component name, String key) {
	}

	private final Map<UUID, Read> bars = new HashMap<>();
	private static final Pattern DIGIT = Pattern.compile("\\d"), HEAD_END = Pattern.compile("[|¦│•\\n]"), NOT_WORD = Pattern.compile("[^\\p{L}\\p{N}]");

	public EventTimers() {
		super("event_timers", "Event Timers", "Countdowns to airdrops and server events", Category.HUD, "clock");
		enabledByDefault = true;
	}

	public void reset() {
		events.clear();
	}

	@Override
	public void onDisable() {
		events.clear();
	}

	/** What comes before the time in a line is the event's name: "Mythic Airdrop | opens in 268 sec" gives "Mythic Airdrop". */
	private static String nameOf(String text) {
		String head = HEAD_END.split(text, 2)[0];
		Matcher time = DIGIT.matcher(head);
		if (time.find()) head = head.substring(0, time.start());
		String name = TAIL.matcher(head).replaceFirst("").trim();
		return name.length() > 26 ? name.substring(0, 25) + "…" : name;
	}

	/** Reads one line; returns the key of the event it updated, or null. */
	private String read(String text, boolean fromBar) {
		double seconds = Cooldowns.parseTime(text.toLowerCase(Locale.ROOT));
		if (seconds <= 0 || seconds > MAX_SECONDS) return null;
		String name = nameOf(text);
		if (name.isEmpty()) name = L.tr("aether.event_timers.event", "Event");
		String key = NOT_WORD.matcher(name.toLowerCase(Locale.ROOT)).replaceAll("");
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
		} else if (Math.abs(e.end - end) > 1500) {
			// whole-second text would make the timer jitter; only follow real changes
			e.end = end;
			if (seconds > remindAt.get()) e.reminded = false;
		}
		e.fromBar |= fromBar;
		e.lastText = text;
		Matcher c = COORDS.matcher(text.toLowerCase(Locale.ROOT));
		if (c.find()) e.coords = c.group(1) + " " + c.group(2);
		return key;
	}

	/** A chat or action bar line from the server. */
	public void onMessage(String text) {
		if (!isEnabled() || !chat.get() || text.startsWith("[Aether]")) return;
		String lower = text.toLowerCase(Locale.ROOT);
		if (EVENT_WORD.matcher(lower).find() && STARTS.matcher(lower).find() && !fromPlayer(lower)) read(text, false);
	}

	/** Players talking about an event aren't an announcement; their lines carry a name from the player list. */
	private boolean fromPlayer(String lower) {
		if (mc.getConnection() == null) return false;
		for (var info : mc.getConnection().getListedOnlinePlayers()) {
			if (lower.contains(info.getProfile().name().toLowerCase(Locale.ROOT))) return true;
		}
		return false;
	}

	@Override
	public void onTick() {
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
			// a bar going away means it's over; others run out, staying a moment at zero
			if (e.fromBar && !seen.contains(entry.getKey()) || now - e.end > 3000) {
				it.remove();
				continue;
			}
			if (remind.get() && !e.reminded && e.end - now <= remindAt.get() * 1000) {
				e.reminded = true;
				String where = e.coords == null ? "" : " (" + e.coords + ")";
				dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.EVENTS, Component.literal(L.tr("aether.event_timers.soon", "%s starts in %s", e.name, format(e.end - now)) + where).withStyle(ChatFormatting.GOLD));
				if (sound.get()) Chat.ping(SoundEvents.NOTE_BLOCK_PLING.value(), 1.2f);
			}
		}
	}

	private static String format(long ms) {
		long s = Math.max(0, (ms + 999) / 1000);
		if (s >= 3600) return String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
		return String.format("%d:%02d", s / 60, s % 60);
	}

	/** One line per event for the HUD: name, time left, coordinates if the server gave them. */
	public List<String[]> lines() {
		List<String[]> out = new ArrayList<>();
		if (!isEnabled()) return out;
		long now = System.currentTimeMillis();
		for (Event e : events.values()) {
			String text = e.name + "  " + format(e.end - now) + (e.coords == null ? "" : "  " + e.coords);
			out.add(new String[]{text, e.end - now <= remindAt.get() * 1000 ? "soon" : ""});
		}
		return out;
	}
}
