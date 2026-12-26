package dev.aether.modules;

import dev.aether.AetherClient;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.ui.L;
import dev.aether.util.DiscordIpc;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Your Discord status says you play Aether Client: in the menu, in single player, or on which server, and for how long.
 * The address can be hidden. It talks only to the Discord app on this computer.
 */
public class DiscordStatus extends Module {
	private final BoolSetting server = bool("server", "Show the server", true);
	private final BoolSetting time = bool("time", "Show time in game", true);

	private final DiscordIpc ipc = new DiscordIpc().log(s -> AetherClient.LOG.info("Discord status: {}", s));
	private ScheduledExecutorService worker;
	private volatile DiscordIpc.Activity wanted;
	private String place = "";
	private int ticks;
	private long since = System.currentTimeMillis() / 1000;

	public DiscordStatus() {
		super("discord_status", "Discord Status", "Shows in Discord that you play Aether Client", Category.CHAT, "message-square");
		enabledByDefault = true;
		// modules tick only in a world; the status has to follow the main menu too
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
			// Discord hears about it every five seconds at most
			if (++ticks % 20 == 0 && isEnabled() && !AetherClient.TRIAL) update();
		});
	}

	@Override
	public void onEnable() {
		if (worker != null) return;
		worker = Executors.newSingleThreadScheduledExecutor(r -> {
			Thread t = new Thread(r, "Aether Discord");
			t.setDaemon(true);
			return t;
		});
		// Discord allows a few changes per twenty seconds: what is wanted is sent at most every five
		worker.scheduleWithFixedDelay(() -> {
			try {
				ipc.show(wanted);
			} catch (Exception e) {
				AetherClient.LOG.debug("Discord status: {}", e.toString());
			}
		}, 1, 5, TimeUnit.SECONDS);
	}

	@Override
	public void onDisable() {
		if (worker == null) return;
		ScheduledExecutorService w = worker;
		worker = null;
		w.execute(() -> {
			ipc.show(null);
			ipc.close();
		});
		w.shutdown();
	}

	private void update() {
		String now;
		if (mc.level == null) now = L.tr("aether.discord.menu", "In the main menu");
		else if (mc.hasSingleplayerServer()) now = L.tr("aether.discord.single", "In single player");
		else {
			var data = mc.getCurrentServer();
			String name = data == null ? "" : !data.name.isBlank() && !data.name.equals(L.tr("selectServer.defaultName", "Minecraft Server")) ? data.name : data.ip;
			now = server.get() && !name.isBlank() ? L.tr("aether.discord.server", "On %s", name) : L.tr("aether.discord.multi", "On a server");
		}
		if (!now.equals(place)) {
			place = now;
			since = System.currentTimeMillis() / 1000;
		}
		wanted = new DiscordIpc.Activity("Aether Client · Minecraft 1.21.11", now, time.get() ? since : 0, "Aether Client");
	}
}
