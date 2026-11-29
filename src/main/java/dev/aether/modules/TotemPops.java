package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.ui.L;
import dev.aether.util.Chat;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Map;

/** Counts how many totems each player has popped this session; the count resets when they die or you rejoin. */
public class TotemPops extends Module {
	private final BoolSetting chat = bool("chat", "Message in chat", true);
	private final BoolSetting nametag = bool("nametag", "Count on name tag", true);
	private final BoolSetting self = bool("self", "Count my own pops", false);

	private final Map<String, Integer> pops = new HashMap<>();

	public TotemPops() {
		super("totem_pops", "Totem Pop Counter", "How many totems each enemy has lost", Category.COMBAT, "skull");
	}

	public void reset() {
		pops.clear();
	}

	public void onPop(Player player) {
		if (!isEnabled() || player == mc.player && !self.get()) return;
		String name = player.getName().getString();
		int n = pops.merge(name, 1, Integer::sum);
		if (chat.get()) {
			dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.TOTEMS, Component.literal(L.tr("aether.totem_pops.popped", "%s popped a totem (%d)", name, n)).withStyle(ChatFormatting.GOLD));
		}
	}

	public void onDeath(Player player) {
		String name = player.getName().getString();
		Integer n = pops.remove(name);
		if (isEnabled() && chat.get() && n != null && n > 0) {
			dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.TOTEMS, Component.literal(L.tr("aether.totem_pops.died", "%s died after %d totems", name, n)).withStyle(ChatFormatting.RED));
		}
	}

	public Component decorate(Player player, Component name) {
		if (!isEnabled() || !nametag.get()) return name;
		Integer n = pops.get(player.getName().getString());
		if (n == null) return name;
		MutableComponent out = name.copy();
		return out.append(Component.literal(" -" + n).withStyle(ChatFormatting.GOLD));
	}
}
