package dev.aether.modules;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.NumberSetting;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ShieldItem;

/**
 * How things sit in your hands on your own screen: where, how large, how fast the swing plays, a lower shield and
 * no bobbing. Only what you see changes; other players and the server see the game as usual.
 */
public class ViewModel extends Module {
	private final NumberSetting mainX = number("main_x", "Main hand: sideways", 0, -1, 1, 0.02, "");
	private final NumberSetting mainY = number("main_y", "Main hand: height", 0, -1, 1, 0.02, "");
	private final NumberSetting mainZ = number("main_z", "Main hand: depth", 0, -1, 1, 0.02, "");
	private final NumberSetting mainScale = number("main_scale", "Main hand: size", 100, 40, 160, 5, "%");
	private final NumberSetting offX = number("off_x", "Other hand: sideways", 0, -1, 1, 0.02, "");
	private final NumberSetting offY = number("off_y", "Other hand: height", 0, -1, 1, 0.02, "");
	private final NumberSetting offZ = number("off_z", "Other hand: depth", 0, -1, 1, 0.02, "");
	private final NumberSetting offScale = number("off_scale", "Other hand: size", 100, 40, 160, 5, "%");
	private final NumberSetting swordScale = number("sword_scale", "Swords: size", 100, 40, 160, 5, "%");
	private final NumberSetting toolScale = number("tool_scale", "Tools: size", 100, 40, 160, 5, "%");
	private final NumberSetting swing = number("swing", "Swing speed", 100, 40, 250, 10, "%");
	private final BoolSetting lowShield = bool("low_shield", "Lower shield", true);
	private final BoolSetting noBob = bool("no_bob", "Hands don't bob while walking", false);

	public ViewModel() {
		super("view_model", "View Model", "Size, place and swing of what you hold", Category.RENDER, "move");
	}

	/** Moves and scales one hand; called with the hand's pose just opened. */
	public void apply(PoseStack pose, Player player, InteractionHand hand, ItemStack stack) {
		if (!isEnabled()) return;
		boolean main = hand == InteractionHand.MAIN_HAND;
		// "sideways" means away from the middle of the screen for both hands
		float side = (main ? 1 : -1) * (player.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT ? 1 : -1);
		pose.translate(side * (main ? mainX : offX).get().floatValue() * 0.5f, (main ? mainY : offY).get().floatValue() * 0.5f, (main ? mainZ : offZ).get().floatValue() * 0.5f);
		// a resource pack's sword or axe can be drawn much larger or smaller than the rest, so those have a size of their own
		float scale = (main ? mainScale : offScale).get().floatValue() / 100f * kindScale(stack);
		if (scale != 1) pose.scale(scale, scale, scale);
		if (lowShield.get() && stack.getItem() instanceof ShieldItem) pose.translate(0, player.isUsingItem() && player.getUsedItemHand() == hand ? -0.22f : -0.12f, 0);
	}

	private float kindScale(ItemStack stack) {
		if (stack.is(ItemTags.SWORDS)) return swordScale.get().floatValue() / 100f;
		boolean tool = stack.is(ItemTags.AXES) || stack.is(ItemTags.PICKAXES) || stack.is(ItemTags.SHOVELS) || stack.is(ItemTags.HOES)
				|| stack.is(Items.MACE) || stack.is(Items.TRIDENT);
		return tool ? toolScale.get().floatValue() / 100f : 1;
	}

	/** How many ticks your own swing takes after this change. */
	public int swingTicks(int ticks) {
		if (!isEnabled()) return ticks;
		return Math.max(1, Math.round(ticks * 100f / swing.get().floatValue()));
	}

	public boolean handsStill() {
		return isEnabled() && noBob.get();
	}
}
