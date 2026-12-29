package dev.aether.util;

import dev.aether.mixin.BossHealthOverlayAccessor;
import dev.aether.mixin.GuiAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;

import java.util.regex.Pattern;

/**
 * Whether the player is in a fight, where leaving the server means dying on many of them: somebody was hit, or hit them,
 * a moment ago, or the server itself is counting it down in a boss bar, over the hotbar or at the side.
 */
public final class Combat {
	/** Servers count 10 to 30 seconds from the last blow. */
	private static final long AFTER_BLOW = 30_000;
	/** "PvP: 14", "Режим ПВП ещё 14 сек"; not "/pvp z4", an arena that opens in five minutes, or the score at the side. */
	private static final Pattern MODE = Pattern.compile("(?<![\\p{L}/])(?:pvp|пвп|combat|в бою)(?!\\p{L})(?!.*(?:арен|arena|ивент|event|турнир|tournament|рейтинг|побед|убий|смерт|топ|rating|kills|wins|deaths|rank|top)).{0,24}?(?<!\\d)(?:\\d{1,2}(?!\\d)|\\d{3}\\s*[сs])",
		Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

	private static long blowAt = -AFTER_BLOW;

	private Combat() {
	}

	/** The player struck another one, or was struck by one. */
	public static void blow() {
		blowAt = Util.getMillis();
	}

	public static boolean active() {
		return Util.getMillis() - blowAt < AFTER_BLOW || counted();
	}

	private static boolean counted() {
		var gui = Minecraft.getInstance().gui;
		for (var bar : ((BossHealthOverlayAccessor) gui.getBossOverlay()).aether$events().values()) if (says(bar.getName().getString())) return true;
		var above = ((GuiAccessor) gui).aether$overlayMessage();
		if (above != null && ((GuiAccessor) gui).aether$overlayTime() > 0 && says(above.getString())) return true;
		return Sidebar.lines().stream().anyMatch(Combat::says);
	}

	static boolean says(String text) {
		return MODE.matcher(text).find();
	}
}
