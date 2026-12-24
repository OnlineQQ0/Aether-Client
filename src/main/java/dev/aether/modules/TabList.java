package dev.aether.modules;

import dev.aether.friends.Friends;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.ColorSetting;
import dev.aether.setting.ModeSetting;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/** The player list (Tab): friends marked and on top, your choice of order, ping as a number. */
public class TabList extends Module {
	private final BoolSetting markFriends = bool("mark_friends", "Mark friends", true);
	private final ColorSetting friendColor = color("friend_color", "Friend mark color", 0xFF5FE0B8).visibleWhen(markFriends::get);
	private final BoolSetting friendsFirst = bool("friends_first", "Friends on top", true);
	private final ModeSetting sort = mode("sort", "Order", "Server", "Server", "Name", "Ping");
	private final BoolSetting pingNumbers = bool("ping_numbers", "Ping as a number", true);

	public TabList() {
		super("tab_list", "Player List", "Friends on top and ping in numbers in Tab", Category.CHAT, "users");
		enabledByDefault = true;
	}

	/** The list as this module orders it, after the game's own order. */
	public List<PlayerInfo> order(Collection<PlayerInfo> players, Comparator<PlayerInfo> vanilla) {
		// the list is asked for on every frame it shows; its order changes with the packets, and those come with the ticks
		int tick = mc.gui.getGuiTicks();
		if (tick == orderedTick && ordered != null) return ordered;
		orderedTick = tick;
		return ordered = sorted(players, vanilla);
	}

	private List<PlayerInfo> ordered;
	private int orderedTick = -1;

	private List<PlayerInfo> sorted(Collection<PlayerInfo> players, Comparator<PlayerInfo> vanilla) {
		Comparator<PlayerInfo> order = vanilla;
		if (sort.is("Name")) order = Comparator.comparing(p -> p.getProfile().name(), String::compareToIgnoreCase);
		else if (sort.is("Ping")) order = Comparator.comparingInt(p -> p.getLatency() < 0 ? Integer.MAX_VALUE : p.getLatency());
		if (friendsFirst.get()) order = Comparator.<PlayerInfo>comparingInt(p -> Friends.isFriend(p.getProfile().name()) ? 0 : 1).thenComparing(order);
		return players.stream().sorted(order).limit(80).toList();
	}

	public Component decorate(PlayerInfo player, Component name) {
		var out = Component.empty();
		if (markFriends.get() && Friends.isFriend(player.getProfile().name())) {
			out.append(Component.literal("★ ").withColor(friendColor.get() & 0xFFFFFF));
		}
		out.append(name);
		// room for the number: the game only leaves enough for its small icon
		if (pingNumbers.get()) out.append(Component.literal("   "));
		return out;
	}

	public boolean numbersOn() {
		return isEnabled() && pingNumbers.get();
	}

	public static int pingColor(int ms) {
		return ms < 0 ? 0xFF8A8F9C : ms < 80 ? 0xFF5FE0B8 : ms < 160 ? 0xFFFFD34D : ms < 300 ? 0xFFFFB020 : 0xFFFF4D5E;
	}
}
