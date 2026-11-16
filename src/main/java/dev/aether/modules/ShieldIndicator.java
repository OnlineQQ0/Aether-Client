package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.ui.L;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Name tag marks: an enemy's shield is up, or it was knocked down by an axe and how long until it's back. */
public class ShieldIndicator extends Module {
	private final BoolSetting raised = bool("raised", "Mark a raised shield", true);
	private final NumberSetting disable = number("disable", "Shield disable time", 5, 1, 10, 0.5, "s");

	private final Map<UUID, Long> disabledAt = new HashMap<>();

	public ShieldIndicator() {
		super("shield_indicator", "Shield Indicator", "See raised and broken shields", Category.COMBAT, "shield");
	}

	/** Entity event 30: the server disabled this player's shield. */
	public void onShieldDisabled(Player player) {
		disabledAt.put(player.getUUID(), System.currentTimeMillis());
	}

	public Component decorate(Player player, Component name) {
		if (!isEnabled() || player == mc.player) return name;
		Long at = disabledAt.get(player.getUUID());
		float left = at == null ? 0 : (float) Math.max(0, disable.get() - (System.currentTimeMillis() - at) / 1000.0);
		String shield = L.tr("aether.shield_indicator.shield", "Shield");
		if (left > 0) return name.copy().append(Component.literal(String.format(" [%s %.1f]", shield, left)).withStyle(ChatFormatting.RED));
		if (raised.get() && player.isBlocking()) return name.copy().append(Component.literal(" [" + shield + "]").withStyle(ChatFormatting.AQUA));
		return name;
	}
}
