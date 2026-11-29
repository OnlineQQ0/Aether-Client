package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.ModeSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.util.Notify;

import java.util.EnumMap;
import java.util.Map;

/** Where the client's messages show: at the edge of the screen (moved in the HUD editor), in the chat, both or nowhere. */
public class Notifications extends Module {
	private final Map<Notify.Kind, ModeSetting> where = new EnumMap<>(Notify.Kind.class);
	private final NumberSetting seconds = number("seconds", "Shown for", 5, 2, 15, 1, "s");

	public Notifications() {
		super("notifications", "Notifications", "Client messages at the edge of the screen", Category.HUD, "bell");
		enabledByDefault = true;
		String[] names = {"Friends", "Totems", "Events", "Screenshots and replays", "Server", "Client"};
		for (Notify.Kind kind : Notify.Kind.values()) where.put(kind, mode(kind.id, names[kind.ordinal()], "Side", "Side", "Chat", "Both", "Off"));
	}

	public String where(Notify.Kind kind) {
		return where.get(kind).get();
	}

	public int seconds() {
		return seconds.intValue();
	}
}
