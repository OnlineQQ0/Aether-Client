package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.ui.L;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Shows on enemy name tags how long until they can pearl or eat a golden apple again. The client can't see
 * other players' cooldowns, so they're timed from what it does see (a pearl flying from them, an apple eaten)
 * with the lengths set here, which depend on the server.
 */
public class EnemyTimers extends Module {
	private final BoolSetting auto = bool("auto", "Learn cooldowns from the server", true);
	private final NumberSetting pearl = number("pearl", "Pearl cooldown if not learned yet", 15, 0, 60, 0.5, "s");
	private final NumberSetting apple = number("apple", "Apple cooldown if not learned yet", 0, 0, 120, 1, "s");

	private final Map<UUID, Long> pearlAt = new HashMap<>();
	private final Map<UUID, Long> appleAt = new HashMap<>();
	private final Set<Integer> seenPearls = new HashSet<>();
	/** Players eating a golden apple right now: id to ticks spent eating. */
	private final Map<Integer, Integer> eating = new HashMap<>();

	public EnemyTimers() {
		super("enemy_timers", "Enemy Timers", "Pearl and apple cooldowns of enemies", Category.COMBAT, "hourglass");
	}

	public void reset() {
		pearlAt.clear();
		appleAt.clear();
		seenPearls.clear();
		eating.clear();
	}

	@Override
	public void onTick() {
		long now = System.currentTimeMillis();
		Set<Integer> alive = new HashSet<>();
		for (Entity e : mc.level.entitiesForRendering()) {
			if (e instanceof ThrownEnderpearl p) {
				alive.add(p.getId());
				// a pearl we haven't seen before, young enough to have just been thrown
				if (seenPearls.add(p.getId()) && p.tickCount < 10 && p.getOwner() instanceof Player owner && owner != mc.player) {
					pearlAt.put(owner.getUUID(), now);
				}
			}
		}
		seenPearls.retainAll(alive);

		for (Player p : mc.level.players()) {
			if (p == mc.player) continue;
			ItemStack use = p.getUseItem();
			boolean apple = p.isUsingItem() && (use.is(Items.GOLDEN_APPLE) || use.is(Items.ENCHANTED_GOLDEN_APPLE));
			if (apple) {
				eating.merge(p.getId(), 1, Integer::sum);
			} else {
				Integer ticks = eating.remove(p.getId());
				// eating takes 32 ticks; stopping near the end means the apple was eaten
				if (ticks != null && ticks >= 28) appleAt.put(p.getUUID(), now);
			}
		}
	}

	private static float left(Map<UUID, Long> map, UUID id, double seconds) {
		Long at = map.get(id);
		if (at == null || seconds <= 0) return 0;
		return (float) Math.max(0, seconds - (System.currentTimeMillis() - at) / 1000.0);
	}

	public Component decorate(Player player, Component name) {
		if (!isEnabled()) return name;
		// once we've pearled or eaten ourselves, the server has told us its real lengths
		double pearlLen = auto.get() && dev.aether.util.Cooldowns.pearlSeconds() > 0 ? dev.aether.util.Cooldowns.pearlSeconds() : pearl.get();
		double appleLen = auto.get() && dev.aether.util.Cooldowns.appleSeconds() > 0 ? dev.aether.util.Cooldowns.appleSeconds() : apple.get();
		float p = left(pearlAt, player.getUUID(), pearlLen), a = left(appleAt, player.getUUID(), appleLen);
		if (p <= 0 && a <= 0) return name;
		var out = name.copy();
		if (p > 0) out.append(Component.literal(String.format(" [%s %.1f]", L.tr("aether.enemy_timers.pearl", "Pearl"), p)).withStyle(ChatFormatting.LIGHT_PURPLE));
		if (a > 0) out.append(Component.literal(String.format(" [%s %.0f]", L.tr("aether.enemy_timers.apple", "Apple"), a)).withStyle(ChatFormatting.GOLD));
		return out;
	}
}
