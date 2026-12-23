package dev.aether.util;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Reads why a server ended the connection: whether it is a ban, which coming back can only make worse. The word "ban"
 * settles it, whatever else the text says ("appeal through our bot"). "Blocked" is weaker: antibots say it about a too
 * eager reconnect and mean "wait".
 */
public final class BanNotice {
	/** Colour codes left in plain text stick to the words: "§cBanned". */
	private static final Pattern COLOUR = Pattern.compile("§.");
	private static final Pattern BANNED = Pattern.compile("забан|\\bбан\\b|бан(?:а|ом)?\\s+(?:до|навсегда|по причине)|причин\\S* бана|(?<!un)banned\\b|\\b(?:temp|perma?|ip)?-?ban\\b|blacklist|ч[её]рн\\S* спис", Pattern.UNICODE_CHARACTER_CLASS);
	/** The one kind of "ban" that passes by itself: for connecting too often. */
	private static final Pattern RECONNECTED_TOO_FAST = Pattern.compile("слишком (?:част|быстр|много)\\S*(?: \\S+){0,2} \\S*(?:заход|захож|вход|подключ|соедин)|(?:connect|reconnect|join|logg)ing too (?:fast|quickly|often)|too many (?:\\S+ )?(?:connection|join|login|attempt)", Pattern.UNICODE_CHARACTER_CLASS);
	private static final Pattern BLOCKED = Pattern.compile("заблокир|блокировк|\\bblocked\\b|\\bsuspended\\b", Pattern.UNICODE_CHARACTER_CLASS);
	private static final Pattern JUST_WAIT = Pattern.compile("подожд|слишком (?:част|быстр|много)|повторите|попробуйте (?:позже|снова|ещё)|анти-?\\s?бот|бот-?\\s?атак|атак\\S* бот|проверк\\S* на бот|похож\\S* на бот|подозр\\S*(?: \\S+){0,3} бот|вы бот|защит\\S* от бот|\\bwait\\b|too fast|too many|try again|anti-?\\s?bot", Pattern.UNICODE_CHARACTER_CLASS);

	private BanNotice() {}

	public static boolean isBan(String reason) {
		String text = COLOUR.matcher(reason).replaceAll("").toLowerCase(Locale.ROOT);
		if (BANNED.matcher(text).find()) return !RECONNECTED_TOO_FAST.matcher(text).find();
		return BLOCKED.matcher(text).find() && !JUST_WAIT.matcher(text).find();
	}
}
