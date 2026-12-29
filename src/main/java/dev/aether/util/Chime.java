package dev.aether.util;

import dev.aether.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Util;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/**
 * The client's own short sounds in several sets ({@code branding/make_chimes.py}): a module switched, and one for each kind
 * of message. With the Notifications module off only those sound that another module has a switch for.
 */
public enum Chime {
	ON, OFF, TOTEM_SELF, TOTEM, FRIEND, EVENT, MESSAGE, WARNING, CAPTURE;

	/** Several messages in one moment sound once. */
	private static final long TOGETHER = 120;
	private static final Set<Chime> SWITCHED_ELSEWHERE = EnumSet.of(FRIEND, EVENT, MESSAGE, WARNING);
	private static long lastAt;

	private SoundEvent in(String set) {
		return SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("aether", "chime." + set.toLowerCase(Locale.ROOT) + "." + name().toLowerCase(Locale.ROOT)));
	}

	public void play() {
		var notifications = ModuleManager.NOTIFICATIONS;
		if (notifications == null || !notifications.isEnabled() && !SWITCHED_ELSEWHERE.contains(this)) return;
		String set = notifications.soundsOf(this);
		long now = Util.getMillis();
		if (set.equals("Off") || now - lastAt < TOGETHER) return;
		lastAt = now;
		Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(in(set), 1, notifications.volume()));
	}
}
