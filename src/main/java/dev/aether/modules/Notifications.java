package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.ModeSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.util.Chime;
import dev.aether.util.Notify;

import java.util.EnumMap;
import java.util.Map;

/** Where the client's messages show: at the edge of the screen (moved in the HUD editor), in the chat, both or nowhere. */
public class Notifications extends Module {
	private final Map<Notify.Kind, ModeSetting> where = new EnumMap<>(Notify.Kind.class);
	private final NumberSetting seconds = number("seconds", "Shown for", 5, 2, 15, 1, "s");
	private static final String[] SETS = {"Silk", "Drop", "Glass", "Wood", "Off"};
	private final ModeSetting messageSounds = mode("message_sounds", "Sound of messages", "Silk", SETS);
	private final ModeSetting totemSounds = mode("totem_sounds", "Sound of totems", "Silk", SETS);
	private final ModeSetting switchSounds = mode("switch_sounds", "Sound of a switch", "Silk", SETS);
	private final NumberSetting volume = number("volume", "Volume", 60, 5, 100, 5, "%");
	/** What the sounds were set to, so that a new choice is heard at once. */
	private String heard;

	public Notifications() {
		super("notifications", "Notifications", "Client messages at the edge of the screen", Category.HUD, "bell");
		enabledByDefault = true;
		String[] names = {"Friends", "Totems", "Events", "Screenshots and replays", "Server", "Client"};
		for (Notify.Kind kind : Notify.Kind.values()) where.put(kind, mode(kind.id, names[kind.ordinal()], "Side", "Side", "Chat", "Both", "Off"));
	}

	public String where(Notify.Kind kind) {
		return where.get(kind).get();
	}

	/** 0 to 1. */
	public float volume() {
		return volume.intValue() / 100f;
	}

	/** The set a sound is taken from, or "Off". */
	public String soundsOf(Chime chime) {
		return switch (chime) {
			case ON, OFF -> switchSounds.get();
			case TOTEM, TOTEM_SELF -> totemSounds.get();
			default -> messageSounds.get();
		};
	}

	/** Called while the menu is open: another set, or another volume that was let go, lets itself be heard. */
	public void hearChoice() {
		String now = messageSounds.get() + " " + totemSounds.get() + " " + switchSounds.get();
		String before = heard;
		heard = now;
		if (before == null || before.equals(now)) return;
		String[] was = before.split(" ");
		if (!was[0].equals(messageSounds.get())) Chime.FRIEND.play();
		else if (!was[1].equals(totemSounds.get())) Chime.TOTEM_SELF.play();
		else Chime.ON.play();
	}

	/** The menu was closed: a config loaded meanwhile isn't a choice. */
	public void forgetChoice() {
		heard = null;
	}

	public int seconds() {
		return seconds.intValue();
	}
}
