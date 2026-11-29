package dev.aether.modules;

import dev.aether.friends.Friends;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.ui.L;
import dev.aether.util.Chat;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/** A chat line (and a soft bell) when a friend joins or leaves the server you are on. */
public class FriendAlerts extends Module {
	private final BoolSetting joins = bool("joins", "When a friend joins", true);
	private final BoolSetting leaves = bool("leaves", "When a friend leaves", true);
	private final BoolSetting temp = bool("temp", "Temporary friends too", false);
	private final BoolSetting sound = bool("sound", "Sound", true);

	/** The full player list arrives right after joining; those aren't joins. */
	private long quietUntil;

	public FriendAlerts() {
		super("friend_alerts", "Friend Alerts", "Know when friends come and go", Category.CHAT, "bell");
	}

	public void onConnect() {
		quietUntil = System.currentTimeMillis() + 3000;
	}

	private boolean wanted(String name) {
		return isEnabled() && System.currentTimeMillis() > quietUntil && (Friends.isPermanent(name) || temp.get() && Friends.isTemp(name));
	}

	public void onJoin(String name) {
		if (!joins.get() || !wanted(name)) return;
		dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.FRIENDS, Component.literal(L.tr("aether.friend_alerts.joined", "%s joined", name)).withStyle(ChatFormatting.GREEN));
		if (sound.get()) Chat.ping(SoundEvents.NOTE_BLOCK_BELL.value(), 1.4f);
	}

	public void onLeave(String name) {
		if (!leaves.get() || !wanted(name)) return;
		dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.FRIENDS, Component.literal(L.tr("aether.friend_alerts.left", "%s left", name)).withStyle(ChatFormatting.GRAY));
		if (sound.get()) Chat.ping(SoundEvents.NOTE_BLOCK_BELL.value(), 0.8f);
	}
}
