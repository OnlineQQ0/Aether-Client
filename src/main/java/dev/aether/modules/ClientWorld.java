package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.ModeSetting;
import dev.aether.setting.NumberSetting;

/** Time of day and weather only on your screen; the server and other players see the real ones. */
public class ClientWorld extends Module {
	private final ModeSetting time = mode("time", "Time", "Day", "Server", "Day", "Sunset", "Night", "Midnight", "Custom");
	private final NumberSetting hour = number("hour", "Hour", 12, 0, 23.5, 0.5, "h").visibleWhen(() -> time.is("Custom"));
	private final ModeSetting weather = mode("weather", "Weather", "Clear", "Server", "Clear", "Rain", "Thunder");

	public ClientWorld() {
		super("client_world", "Time & Weather", "Your own sky, only for you", Category.RENDER, "cloud");
	}

	/** Day time to show, or -1 for the server's. Keeps the day count so the moon phase stays right. */
	public long dayTime(long server) {
		if (!isEnabled() || time.is("Server")) return -1;
		long t = switch (time.get()) {
			case "Day" -> 6000;
			case "Sunset" -> 12500;
			case "Night" -> 15000;
			case "Midnight" -> 18000;
			default -> Math.floorMod((long) (hour.get() * 1000) - 6000, 24000);
		};
		return Math.floorDiv(server, 24000) * 24000 + t;
	}

	/** Rain level to show, or -1 for the server's. */
	public float rain() {
		if (!isEnabled() || weather.is("Server")) return -1;
		return weather.is("Clear") ? 0 : 1;
	}

	public float thunder() {
		if (!isEnabled() || weather.is("Server")) return -1;
		return weather.is("Thunder") ? 1 : 0;
	}
}
