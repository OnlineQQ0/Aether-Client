package dev.aether.util;

import dev.aether.friends.Friends;
import dev.aether.mixin.FramerateLimitTrackerAccessor;
import dev.aether.module.ModuleManager;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Writes down who comes near while nobody is at the computer, for the launcher's bot to tell. Only those whose name the
 * game itself would show are told of: nobody invisible, and one who sneaks only in plain view.
 */
public final class Nearby {
	private static final double RADIUS = 48;
	/** More than this many at once is a spawn or a hub, and somebody coming near means nothing there. */
	private static final int CROWD = 5;
	/** Somebody who only stepped out of sight for a while isn't told of again. */
	private static final long FORGET = 5 * 60_000;
	/** A new world fills up first. */
	private static final long SETTLE = 10_000;
	private static final long IDLE = 60_000;

	private static final Map<UUID, Long> seen = new HashMap<>();
	private static ClientLevel world;
	private static long worldSince;
	private static int ticks;

	private Nearby() {
	}

	static void register() {
		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			if (++ticks % 20 == 0) look(mc);
		});
	}

	private static void look(Minecraft mc) {
		LocalPlayer me = mc.player;
		if (me == null || mc.level == null || !Journal.online()) {
			seen.clear();
			world = null;
			return;
		}
		long now = Util.getMillis();
		if (world != mc.level) {
			world = mc.level;
			worldSince = now;
		}
		if (now - worldSince < SETTLE) return;
		seen.values().removeIf(at -> now - at > FORGET);
		List<Player> around = new ArrayList<>();
		for (Player other : mc.level.players()) if (other != me && me.distanceToSqr(other) < RADIUS * RADIUS && shown(mc, me, other)) around.add(other);
		boolean tell = around.size() <= CROWD && away(mc, now);
		for (Player other : around) {
			if (seen.put(other.getUUID(), now) != null || !tell) continue;
			Journal.add("near", "name", other.getGameProfile().name(), "distance", Math.round(me.distanceTo(other)));
		}
	}

	/** A real player, not a friend and not a figure the server put there, and one whose name the game would show. */
	private static boolean shown(Minecraft mc, LocalPlayer me, Player other) {
		var info = mc.getConnection().getPlayerInfo(other.getUUID());
		if (info == null || !mc.getConnection().getListedOnlinePlayers().contains(info) || !Friends.isValidName(other.getGameProfile().name())) return false;
		if (Friends.isFriend(other) || ModuleManager.TRAINING_BOT.isBot(other) || other.isSpectator()) return false;
		return !other.isInvisibleTo(me) && (!other.isDiscrete() || me.hasLineOfSight(other));
	}

	private static boolean away(Minecraft mc, long now) {
		return EcoMode.active() || !mc.isWindowActive() || now - ((FramerateLimitTrackerAccessor) mc.getFramerateLimitTracker()).aether$latestInput() > IDLE;
	}
}
