package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.ColorSetting;
import dev.aether.setting.ModeSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.setting.StringSetting;
import dev.aether.ui.ChatSearch;
import dev.aether.ui.L;
import dev.aether.util.ChatHistory;
import dev.aether.util.ChatWriter;
import net.minecraft.ChatFormatting;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Chat tweaks: time stamps, repeated lines folded into one "(x3)", click to copy, a longer history kept across servers, search. */
public class ChatPlus extends Module {
	private final BoolSetting timestamps = bool("timestamps", "Time stamps", true);
	private final ModeSetting format = mode("format", "Time format", "HH:mm", "HH:mm", "HH:mm:ss").visibleWhen(timestamps::get);
	private final BoolSetting stack = bool("stack", "Fold repeated messages", true);
	private final BoolSetting copy = bool("copy", "Click a message to copy it", true);
	private final BoolSetting keep = bool("keep", "Keep chat when changing servers", true);
	private final NumberSetting history = number("history", "History", 1000, ChatHistory.VANILLA, 5000, 100, "");

	private final BoolSetting appear = bool("appear", "Appearance", false);
	private final BoolSetting heads = add(new BoolSetting("heads", "Heads", false) {
		@Override
		public void set(Boolean on) {
			boolean changed = !on.equals(value);
			super.set(on);
			if (changed) rewrap();
		}
	});
	private final BoolSetting glass = bool("glass", "Glass", false);

	private final BoolSetting mentions = bool("mentions", "Highlight when someone mentions you", true);
	private final BoolSetting mentionSound = bool("mention_sound", "Sound on a mention", true).visibleWhen(mentions::get);
	private final ColorSetting mentionColor = color("mention_color", "Mention color", 0xFFE3C77C).visibleWhen(mentions::get);
	private final StringSetting aliases = add(new StringSetting("aliases", "Other names, comma separated", "", 100, "name1, name2")).visibleWhen(mentions::get);
	private final BoolSetting hideAds = bool("hide_ads", "Hide ads", true);
	private final StringSetting adWords = add(new StringSetting("ad_words", "Ad words, comma separated", "discord.gg, t.me/, vk.com/, vk.cc/, youtube.com/, youtu.be/", 200, "discord.gg, t.me/")).visibleWhen(hideAds::get);
	private final BoolSetting hideSpam = bool("hide_spam", "Hide flood (the same line 3+ times in 30 s)", true);

	/** Normalized line to when it was last seen and how many times lately. */
	private final Map<String, long[]> seen = new HashMap<>();
	private Pattern mentionPattern;
	private String mentionKey;
	private long lastMentionSound;
	private String lastText;
	private int repeats;
	private PlayerInfo writer;

	public ChatPlus() {
		super("chat_plus", "Chat+", "Time stamps, no spam, copy on click", Category.CHAT, "message-square");
		ChatSearch.register();
	}

	/** The settings are read before the game has a chat; then there is nothing to hand over. */
	@Override
	public void onEnable() {
		if (mc.gui != null) ChatHistory.get().takeOver();
	}

	@Override
	public void onDisable() {
		if (mc.gui != null) ChatHistory.get().handBack();
	}

	/** The text beside a head has less room. The settings are first read before the game has a chat. */
	private void rewrap() {
		if (mc.gui == null) return;
		ChatHistory.get().resized();
		if (isEnabled()) ChatHistory.get().refresh();
	}

	public boolean appears() {
		return appear.get();
	}

	public boolean heads() {
		return heads.get();
	}

	public boolean glass() {
		return glass.get();
	}

	/** Whether any of the three is on. */
	public boolean ownLook() {
		return appear.get() || heads.get() || glass.get();
	}

	/** Who wrote the line that was looked at last, while heads are on; it goes with the message as soon as there is one. */
	public PlayerInfo writer() {
		return writer;
	}

	/** How many messages the chat remembers. */
	public int historySize() {
		return history.intValue();
	}

	/** The pattern for your name and aliases; rebuilt only when they change. */
	private Pattern mentionPattern() {
		String key = mc.getUser().getName() + "," + aliases.get();
		if (key.equals(mentionKey)) return mentionPattern;
		mentionKey = key;
		List<String> names = new ArrayList<>();
		for (String n : key.split(",")) if (!n.isBlank()) names.add(Pattern.quote(n.trim()));
		mentionPattern = Pattern.compile("(?<![\\p{L}\\p{N}_])(?:" + String.join("|", names) + ")(?![\\p{L}\\p{N}_])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
		return mentionPattern;
	}

	/** Your name in a line, not counting "name: ..." at the head of your own messages. */
	public boolean mentionsMe(String text) {
		if (text.startsWith("[Aether]")) return false;
		Matcher m = mentionPattern().matcher(text);
		while (m.find()) {
			String after = text.substring(m.end()).stripLeading();
			if (after.isEmpty() || ":>»→".indexOf(after.charAt(0)) < 0) return true;
		}
		return false;
	}

	/** Whether an incoming line should reach the chat at all. */
	public boolean allows(String text) {
		if (!isEnabled() || mentions.get() && mentionsMe(text)) return true;
		String lower = text.toLowerCase(Locale.ROOT);
		if (hideAds.get()) {
			for (String word : adWords.get().split(",")) {
				String w = word.trim().toLowerCase(Locale.ROOT);
				if (!w.isEmpty() && lower.contains(w)) return false;
			}
		}
		// lines about a cooldown repeat on purpose, with the time left
		if (!hideSpam.get() || dev.aether.util.Cooldowns.parseSeconds(text) > 0) return true;
		long now = System.currentTimeMillis();
		if (seen.size() > 300) seen.values().removeIf(v -> now - v[0] > 30_000);
		long[] entry = seen.computeIfAbsent(lower.replaceAll("\\d+", "").replaceAll("\\s+", " ").trim(), k -> new long[]{now, 0});
		entry[1] = now - entry[0] > 30_000 ? 1 : entry[1] + 1;
		entry[0] = now;
		return entry[1] < 3;
	}

	/** The message with your name picked out, keeping the styles of everything else. */
	private Component highlight(Component message) {
		Pattern pattern = mentionPattern();
		int rgb = mentionColor.get() & 0xFFFFFF;
		MutableComponent out = Component.empty();
		message.visit((style, part) -> {
			Matcher m = pattern.matcher(part);
			int at = 0;
			while (m.find()) {
				if (m.start() > at) out.append(Component.literal(part.substring(at, m.start())).withStyle(style));
				out.append(Component.literal(m.group()).withStyle(style.withColor(rgb).withBold(true)));
				at = m.end();
			}
			if (at < part.length()) out.append(Component.literal(part.substring(at)).withStyle(style));
			return Optional.<Void>empty();
		}, Style.EMPTY);
		return out;
	}

	public boolean keepHistory() {
		return isEnabled() && keep.get();
	}

	/** Looks at a new line: whether it is the same as the one before, and for how many times by now. */
	public void count(Component message) {
		writer = heads.get() ? ChatWriter.of(message) : null;
		if (!stack.get()) return;
		String text = message.getString();
		// our own lines (screenshot buttons and so on) read the same but point at different things
		if (text.startsWith("[Aether]")) {
			lastText = null;
			repeats = 1;
			return;
		}
		repeats = text.equals(lastText) ? repeats + 1 : 1;
		lastText = text;
	}

	/** Whether the counted line takes the place of the one before it. */
	public boolean repeated() {
		return stack.get() && repeats > 1;
	}

	/** The message as it will be shown. It must have been counted first. */
	public Component decorate(Message m) {
		Component message = m.text;
		MutableComponent out = Component.empty();
		String text = message.getString();
		if (mentions.get() && mentionsMe(text)) {
			message = highlight(message);
			long now = System.currentTimeMillis();
			if (mentionSound.get() && now - lastMentionSound > 800) {
				lastMentionSound = now;
				dev.aether.util.Chime.MESSAGE.play();
			}
		}
		if (copy.get()) {
			out.withStyle(s -> s.withClickEvent(new ClickEvent.CopyToClipboard(text))
				.withHoverEvent(new HoverEvent.ShowText(Component.literal(L.tr("aether.chat_plus.copy", "Click to copy")).withStyle(ChatFormatting.GRAY))));
		}
		if (timestamps.get()) out.append(Component.literal("[" + LocalTime.now().format(DateTimeFormatter.ofPattern(format.get())) + "] ").withStyle(ChatFormatting.DARK_GRAY));
		out.append(message);
		if (repeated()) out.append(Component.literal(" (x" + repeats + ")").withStyle(ChatFormatting.GRAY));
		return out;
	}

	/** Wrapper so the mixin can hand over the message without this class depending on it. */
	public record Message(Component text) {
	}
}
