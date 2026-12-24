package dev.aether.util;

import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The local player's item cooldowns with their real lengths. The server sends each cooldown (vanilla or a
 * server's custom item group) with its duration in ticks; ItemCooldowns only exposes a fraction, so the
 * lengths are copied here as they arrive.
 */
public final class Cooldowns {
	/** Cooldown group to {start ms, end ms}. */
	private static final Map<Identifier, long[]> ACTIVE = new LinkedHashMap<>();
	/** The item each cooldown was for, caught when it started (it may be used up by the time it's drawn). */
	private static final Map<Identifier, ItemStack> ICONS = new HashMap<>();

	/** This server's pearl and golden apple cooldowns in ticks, learned from our own; 0 until seen. */
	private static int pearlTicks, appleTicks;

	private Cooldowns() {
	}

	public static void started(Identifier group, int ticks) {
		long now = System.currentTimeMillis();
		ACTIVE.put(group, new long[]{now, now + ticks * 50L});
		ItemStack icon = findItem(group);
		if (!icon.isEmpty()) ICONS.put(group, icon);
		learn(group, ticks);
	}

	/**
	 * The server just told us how long our own cooldown is. If it's for the pearl or apple in our hand (or a
	 * vanilla pearl/apple group), that's this server's length, and enemies have the same.
	 */
	private static void learn(Identifier group, int ticks) {
		Minecraft mc = Minecraft.getInstance();
		if (ticks <= 0 || mc.player == null) return;
		boolean pearl = group.getPath().equals("ender_pearl"), apple = group.getPath().contains("golden_apple");
		for (var hand : net.minecraft.world.InteractionHand.values()) {
			var stack = mc.player.getItemInHand(hand);
			if (stack.isEmpty() || !mc.player.getCooldowns().getCooldownGroup(stack).equals(group)) continue;
			pearl |= stack.is(net.minecraft.world.item.Items.ENDER_PEARL);
			apple |= stack.is(net.minecraft.world.item.Items.GOLDEN_APPLE) || stack.is(net.minecraft.world.item.Items.ENCHANTED_GOLDEN_APPLE);
		}
		if (pearl) pearlTicks = ticks;
		if (apple) appleTicks = ticks;
	}

	/** Learned pearl cooldown in seconds, or -1 if not seen on this server yet. */
	public static double pearlSeconds() {
		return pearlTicks > 0 ? pearlTicks / 20.0 : -1;
	}

	public static double appleSeconds() {
		return appleTicks > 0 ? appleTicks / 20.0 : -1;
	}

	/** New server: forget what was learned on the last one. */
	public static void forgetServer() {
		ACTIVE.clear();
		ICONS.clear();
		ACCEPTED.clear();
		LEARNED.clear();
		PENDING.clear();
		lastUse = null;
		pearlTicks = appleTicks = 0;
	}

	public static void ended(Identifier group) {
		ACTIVE.remove(group);
	}

	/** An item of ours (hands first, then the inventory) in this cooldown group, or empty. */
	private static ItemStack findItem(Identifier group) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) return ItemStack.EMPTY;
		var cd = mc.player.getCooldowns();
		for (var hand : InteractionHand.values()) {
			ItemStack s = mc.player.getItemInHand(hand);
			if (!s.isEmpty() && cd.getCooldownGroup(s).equals(group)) return s.copyWithCount(1);
		}
		var inv = mc.player.getInventory();
		for (int i = 0; i < inv.getContainerSize(); i++) {
			ItemStack s = inv.getItem(i);
			if (!s.isEmpty() && cd.getCooldownGroup(s).equals(group)) return s.copyWithCount(1);
		}
		return ItemStack.EMPTY;
	}

	/** The item to show for a cooldown: one in the inventory now, else the one it started with, else empty. */
	public static ItemStack icon(Identifier group) {
		// asked for by everything that draws cooldowns, on every frame: the inventory is looked through once a tick
		Minecraft mc = Minecraft.getInstance();
		int tick = mc.player == null ? -1 : mc.player.tickCount;
		if (tick != shownTick) {
			SHOWN.clear();
			shownTick = tick;
		}
		return SHOWN.computeIfAbsent(group, g -> {
			ItemStack now = g.getNamespace().equals("aether") ? ItemStack.EMPTY : findItem(g);
			return now.isEmpty() ? ICONS.getOrDefault(g, ItemStack.EMPTY) : now;
		});
	}

	private static final Map<Identifier, ItemStack> SHOWN = new HashMap<>();
	private static int shownTick = -1;

	/** How much of a cooldown is left, 1 to 0 (0 if not cooling down). */
	public static float fractionLeft(Identifier group) {
		long[] v = ACTIVE.get(group);
		long now = System.currentTimeMillis();
		if (v == null || v[1] <= now || v[1] <= v[0]) return 0;
		return (v[1] - now) / (float) (v[1] - v[0]);
	}

	// ------------------------------------------------------------------ cooldowns only told in chat

	/*
	 * Some servers never send a real cooldown for their custom items: using one too early just gets a message
	 * like "Подождите 12 сек" in chat or over the hotbar. A message like that right after we used an item gives
	 * the time left; the time since that item's last accepted use plus what's left is the item's full cooldown,
	 * which is then started by itself every time the item is used.
	 */

	private static final Pattern KEYWORDS = Pattern.compile("подожд|кд|кулдаун|перезаряд|задержк|откат|осталось|через|можно будет|не можете|нельзя|ещё|еще|cooldown|wait|again in|ready in|recharg|before using|you can use");
	private static final Pattern TIME = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*(часов|часа|час|ч|hours?|hrs?|h|минут[уы]?|мин|minutes?|mins?|m|секунд[уы]?|сек|с|seconds?|secs?|sec|s)(?![a-zа-яё])");
	private static final Pattern CLOCK = Pattern.compile("(?<![\\d:])(\\d{1,2}):(\\d{2})(?![\\d:])");
	private static final long USE_WINDOW = 1500;

	private record Use(Identifier key, ItemStack stack, long at) {
	}

	private static Use lastUse;
	/** Item key to when it was last used without being refused. */
	private static final Map<Identifier, Long> ACCEPTED = new HashMap<>();
	/** Item key to its learned cooldown in ms. */
	private static final Map<Identifier, Long> LEARNED = new HashMap<>();
	/** Uses waiting to see whether the server refuses them. */
	private static final java.util.List<Use> PENDING = new java.util.ArrayList<>();

	/** A key for an item: its type plus its custom name, since servers' custom items share vanilla types. */
	private static Identifier keyOf(ItemStack stack) {
		String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
		String name = stack.getHoverName().getString();
		return Identifier.fromNamespaceAndPath("aether", "server/" + path + "_" + Integer.toHexString(name.hashCode()));
	}

	/** We just right-clicked with this item. */
	public static void used(ItemStack stack) {
		Minecraft mc = Minecraft.getInstance();
		if (stack.isEmpty() || mc.player == null || !chatEnabled()) return;
		// the server already uses a real cooldown for it
		if (mc.player.getCooldowns().isOnCooldown(stack)) return;
		Use use = new Use(keyOf(stack), stack.copyWithCount(1), System.currentTimeMillis());
		lastUse = use;
		PENDING.removeIf(u -> u.key.equals(use.key));
		PENDING.add(use);
	}

	public static void tick() {
		if (PENDING.isEmpty()) return;
		long now = System.currentTimeMillis();
		Minecraft mc = Minecraft.getInstance();
		for (var it = PENDING.iterator(); it.hasNext(); ) {
			Use use = it.next();
			if (now - use.at < USE_WINDOW) continue;
			it.remove();
			// not refused, and not under a real cooldown: the item went off
			if (mc.player != null && mc.player.getCooldowns().isOnCooldown(use.stack)) continue;
			if (secondsLeft(use.key) > 0) continue;
			ACCEPTED.put(use.key, use.at);
			Long length = LEARNED.get(use.key);
			if (length != null) {
				ACTIVE.put(use.key, new long[]{use.at, use.at + length});
				ICONS.put(use.key, use.stack);
			}
		}
	}

	private static boolean chatEnabled() {
		var hud = dev.aether.module.ModuleManager.ITEM_HUD;
		return hud != null && hud.readsChatCooldowns();
	}

	/** Seconds in a "wait" message, or -1 if it isn't one. */
	public static double parseSeconds(String text) {
		String s = text.toLowerCase(Locale.ROOT);
		if (!KEYWORDS.matcher(s).find()) return -1;
		double total = parseTime(s);
		return total > 0 && total <= 3600 ? total : -1;
	}

	/** The time written in a lowercase line ("1 мин 5 сек", "12s", "04:28") in seconds, 0 if there is none. */
	public static double parseTime(String s) {
		double total = 0;
		Matcher m = TIME.matcher(s);
		while (m.find()) {
			double v = Double.parseDouble(m.group(1).replace(',', '.'));
			String unit = m.group(2);
			if (unit.startsWith("ч") || unit.startsWith("h")) v *= 3600;
			else if (unit.startsWith("мин") || unit.startsWith("m")) v *= 60;
			total += v;
		}
		if (total == 0) {
			Matcher c = CLOCK.matcher(s);
			if (c.find()) total = Integer.parseInt(c.group(1)) * 60 + Integer.parseInt(c.group(2));
		}
		return total;
	}

	/** A chat or action bar message from the server. */
	public static void message(String text) {
		long now = System.currentTimeMillis();
		Use use = lastUse;
		if (use == null || now - use.at > USE_WINDOW || !chatEnabled()) return;
		double secs = parseSeconds(text);
		if (secs <= 0) return;
		long left = Math.round(secs * 1000);
		PENDING.remove(use);
		Long accepted = ACCEPTED.get(use.key);
		long[] cur = ACTIVE.get(use.key);
		long start;
		if (accepted != null && now - accepted < 3_600_000) {
			LEARNED.put(use.key, Math.round((now - accepted + left) / 100.0) * 100);
			start = accepted;
		} else {
			start = cur != null ? cur[0] : now;
		}
		ACTIVE.put(use.key, new long[]{start, now + left});
		ICONS.put(use.key, use.stack);
	}

	/** Groups still cooling down, with ms left. */
	public static Map<Identifier, Long> active() {
		if (ACTIVE.isEmpty()) return Map.of();
		long now = System.currentTimeMillis();
		ACTIVE.entrySet().removeIf(e -> {
			if (e.getValue()[1] > now) return false;
			ICONS.remove(e.getKey());
			return true;
		});
		Map<Identifier, Long> out = new LinkedHashMap<>();
		ACTIVE.forEach((id, v) -> out.put(id, v[1] - now));
		return out;
	}

	/** Seconds left for a group, or -1 if it isn't cooling down. */
	public static float secondsLeft(Identifier group) {
		long[] v = ACTIVE.get(group);
		long now = System.currentTimeMillis();
		return v == null || v[1] <= now ? -1 : (v[1] - now) / 1000f;
	}

	public static void clear() {
		ACTIVE.clear();
	}
}
