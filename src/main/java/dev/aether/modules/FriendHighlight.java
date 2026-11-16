package dev.aether.modules;

import dev.aether.friends.Friends;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.ColorSetting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/** Friends stand out: their name tag in the friend color with a star, and an outline seen through walls. */
public class FriendHighlight extends Module {
	private final ColorSetting color = color("color", "Friend color", 0xFF5FE0B8);
	private final BoolSetting nametag = bool("nametag", "Color name tag", true);
	private final BoolSetting star = bool("star", "Star before name", true);
	private final BoolSetting outline = bool("outline", "Outline through walls", true);

	public FriendHighlight() {
		super("friend_highlight", "Friend Highlight", "Spot your friends in a crowd", Category.RENDER, "friends");
	}

	private boolean active(Entity entity) {
		return isEnabled() && Friends.isFriend(entity);
	}

	public boolean glows(Entity entity) {
		return outline.get() && active(entity);
	}

	public int outlineColor() {
		return color.get() & 0xFFFFFF;
	}

	public Component decorate(Player player, Component name) {
		if (!nametag.get() || !active(player)) return name;
		MutableComponent out = Component.empty();
		if (star.get()) out.append(Component.literal("★ "));
		out.append(name.copy().withStyle(s -> s.withColor(TextColor.fromRgb(outlineColor()))));
		return out.withStyle(s -> s.withColor(TextColor.fromRgb(outlineColor())));
	}
}
