package dev.aether.arena;

import dev.aether.arena.ArenaSettings.Style;
import com.google.common.collect.ImmutableMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.component.Consumables;
import net.minecraft.world.item.consume_effects.ApplyStatusEffectsConsumeEffect;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static net.minecraft.world.item.enchantment.Enchantments.BLAST_PROTECTION;
import static net.minecraft.world.item.enchantment.Enchantments.FEATHER_FALLING;
import static net.minecraft.world.item.enchantment.Enchantments.MENDING;
import static net.minecraft.world.item.enchantment.Enchantments.PROTECTION;
import static net.minecraft.world.item.enchantment.Enchantments.SHARPNESS;
import static net.minecraft.world.item.enchantment.Enchantments.UNBREAKING;

/**
 * The same gear for the player and the bots, one set per style, laid out like the MCTiers tier test kits (as PvP
 * Club shows them): Axe for sword and shield, Sword for spam, Vanilla for crystals, Mace, Pot, Netherite OP for
 * nether pot, SMP and UHC; OP as on CIS duel servers: maximum
 * enchantments, stacks of pearls, an inventory full of splash strength and speed, golden apples, no healing, no totems.
 *
 * <p>A kit is 41 inventory slots: 0–8 the hotbar, 9–35 the rest, 36–39 boots to helmet, 40 the off hand. The
 * player's own arrangement of it is a layout: entries of {to slot, from kit slot, count}, so a stack moved,
 * split or merged comes back the same way next round.
 */
final class Kits {
	/** Base attack speed for spam: far above any weapon's penalty, so swings never need to charge, as before 1.9. */
	private static final double SPAM_ATTACK_SPEED = 1024, VANILLA_ATTACK_SPEED = 4;
	private static final int SLOTS = 41, FEET = 36, LEGS = 37, CHEST = 38, HEAD = 39, OFFHAND = Inventory.SLOT_OFFHAND;

	private Kits() {
	}

	/** Gives the kit, in the player's own layout if there is one. */
	static void give(ServerPlayer player, Style style, List<int[]> layout) {
		player.getAttribute(Attributes.ATTACK_SPEED).setBaseValue(style == Style.SPAM ? SPAM_ATTACK_SPEED : VANILLA_ATTACK_SPEED);
		ItemStack[] kit = build(player, style);
		ItemStack[] placed = layout == null || layout.isEmpty() ? kit : arrange(kit, layout);
		Inventory inventory = player.getInventory();
		inventory.clearContent();
		for (int slot = 0; slot < SLOTS; slot++) inventory.setItem(slot, placed[slot]);
		// a shield an axe disabled last round, a wind charge just thrown: all ready again
		var cooldowns = player.getCooldowns();
		for (ItemStack stack : placed) if (!stack.isEmpty()) cooldowns.removeCooldown(cooldowns.getCooldownGroup(stack));
		inventory.setSelectedSlot(0);
		player.inventoryMenu.broadcastChanges();
	}

	/** Reads how the player has laid the kit out: which kit slot each of their stacks came from. */
	static List<int[]> layoutOf(ServerPlayer player, Style style) {
		ItemStack[] kit = build(player, style);
		int[] left = new int[SLOTS];
		for (int slot = 0; slot < SLOTS; slot++) left[slot] = kit[slot].getCount();
		List<int[]> layout = new ArrayList<>();
		Inventory inventory = player.getInventory();
		for (int to = 0; to < SLOTS; to++) {
			ItemStack stack = inventory.getItem(to);
			int need = stack.getCount();
			for (int from = 0; from < SLOTS && need > 0; from++) {
				if (left[from] == 0 || !ItemStack.isSameItemSameComponents(kit[from], stack)) continue;
				int take = Math.min(need, left[from]);
				layout.add(new int[]{to, from, take});
				left[from] -= take;
				need -= take;
			}
		}
		return layout;
	}

	/** Puts the kit where the layout says; anything the layout doesn't place (a kit changed since) goes where it was or to a free slot. */
	private static ItemStack[] arrange(ItemStack[] kit, List<int[]> layout) {
		ItemStack[] placed = new ItemStack[SLOTS];
		Arrays.fill(placed, ItemStack.EMPTY);
		int[] left = new int[SLOTS];
		for (int slot = 0; slot < SLOTS; slot++) left[slot] = kit[slot].getCount();
		for (int[] entry : layout) {
			int to = entry[0], from = entry[1];
			if (to < 0 || to >= SLOTS || from < 0 || from >= SLOTS || left[from] == 0) continue;
			int take = Math.min(entry[2], left[from]);
			if (placed[to].isEmpty()) placed[to] = kit[from].copyWithCount(take);
			else if (ItemStack.isSameItemSameComponents(placed[to], kit[from])) placed[to].grow(take);
			else continue;
			left[from] -= take;
		}
		for (int from = 0; from < SLOTS; from++) {
			if (left[from] == 0) continue;
			int to = placed[from].isEmpty() ? from : freeSlot(placed);
			if (to >= 0) placed[to] = kit[from].copyWithCount(left[from]);
		}
		return placed;
	}

	private static int freeSlot(ItemStack[] placed) {
		for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) if (placed[slot].isEmpty()) return slot;
		return -1;
	}

	private static ItemStack[] build(ServerPlayer player, Style style) {
		ItemStack[] kit = new ItemStack[SLOTS];
		Arrays.fill(kit, ItemStack.EMPTY);
		Gear gear = new Gear(player.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT));
		switch (style) {
			case SWORD -> {
				armor(kit, new ItemStack(Items.DIAMOND_HELMET), new ItemStack(Items.DIAMOND_CHESTPLATE), new ItemStack(Items.DIAMOND_LEGGINGS), new ItemStack(Items.DIAMOND_BOOTS));
				kit[0] = new ItemStack(Items.DIAMOND_SWORD);
				kit[1] = new ItemStack(Items.DIAMOND_AXE);
				kit[2] = new ItemStack(Items.BOW);
				kit[3] = loadedCrossbow(new ItemStack(Items.CROSSBOW));
				kit[8] = new ItemStack(Items.ARROW, 5);
				kit[OFFHAND] = new ItemStack(Items.SHIELD);
			}
			case SPAM -> {
				armor(kit, gear.item(Items.DIAMOND_HELMET, PROTECTION, 4, UNBREAKING, 3), gear.item(Items.DIAMOND_CHESTPLATE, PROTECTION, 4, UNBREAKING, 3),
						gear.item(Items.DIAMOND_LEGGINGS, PROTECTION, 3, UNBREAKING, 3), gear.item(Items.DIAMOND_BOOTS, PROTECTION, 3, UNBREAKING, 3));
				kit[0] = gear.item(Items.DIAMOND_SWORD, UNBREAKING, 3);
			}
			case CRYSTAL -> {
				armor(kit, gear.item(Items.NETHERITE_HELMET, PROTECTION, 4, MENDING, 1, UNBREAKING, 3), gear.item(Items.NETHERITE_CHESTPLATE, PROTECTION, 4, MENDING, 1, UNBREAKING, 3),
						gear.item(Items.NETHERITE_LEGGINGS, BLAST_PROTECTION, 4, MENDING, 1, UNBREAKING, 3),
						gear.item(Items.NETHERITE_BOOTS, BLAST_PROTECTION, 4, FEATHER_FALLING, 4, MENDING, 1, UNBREAKING, 3));
				kit[0] = gear.item(Items.NETHERITE_SWORD, SHARPNESS, 5, Enchantments.KNOCKBACK, 1, Enchantments.SWEEPING_EDGE, 3, MENDING, 1, UNBREAKING, 3);
				kit[1] = new ItemStack(Items.ENDER_PEARL, 16);
				kit[2] = new ItemStack(Items.GOLDEN_APPLE, 64);
				kit[3] = new ItemStack(Items.OBSIDIAN, 64);
				kit[4] = new ItemStack(Items.END_CRYSTAL, 64);
				kit[5] = new ItemStack(Items.RESPAWN_ANCHOR, 64);
				kit[6] = new ItemStack(Items.GLOWSTONE, 64);
				kit[7] = gear.item(Items.CROSSBOW, Enchantments.MULTISHOT, 1, Enchantments.QUICK_CHARGE, 3, MENDING, 1, UNBREAKING, 3);
				kit[8] = new ItemStack(Items.TOTEM_OF_UNDYING);
				for (int row = 9; row < 36; row += 9) {
					kit[row] = new ItemStack(Items.ENDER_PEARL, 16);
					kit[row + 1] = new ItemStack(Items.ENDER_PEARL, 16);
				}
				for (int slot = 11; slot < 17; slot++) kit[slot] = new ItemStack(Items.TOTEM_OF_UNDYING);
				for (int slot = 20; slot < 26; slot++) kit[slot] = new ItemStack(Items.TOTEM_OF_UNDYING);
				kit[17] = gear.item(Items.NETHERITE_AXE, SHARPNESS, 5, Enchantments.EFFICIENCY, 5, MENDING, 1, UNBREAKING, 3);
				kit[26] = gear.item(Items.NETHERITE_PICKAXE, Enchantments.EFFICIENCY, 5, MENDING, 1, UNBREAKING, 3);
				kit[29] = new ItemStack(Items.GOLDEN_APPLE, 64);
				kit[30] = new ItemStack(Items.OBSIDIAN, 64);
				kit[31] = new ItemStack(Items.END_CRYSTAL, 64);
				kit[32] = new ItemStack(Items.EXPERIENCE_BOTTLE, 64);
				kit[33] = new ItemStack(Items.EXPERIENCE_BOTTLE, 64);
				kit[34] = potion(Items.TIPPED_ARROW, Potions.SLOW_FALLING, 64);
				kit[35] = gear.item(Items.SHIELD, MENDING, 1, UNBREAKING, 3);
				kit[OFFHAND] = new ItemStack(Items.TOTEM_OF_UNDYING);
			}
			case MACE -> {
				armor(kit, gear.item(Items.NETHERITE_HELMET, PROTECTION, 4), gear.item(Items.NETHERITE_CHESTPLATE, PROTECTION, 4),
						gear.item(Items.NETHERITE_LEGGINGS, PROTECTION, 4), gear.item(Items.NETHERITE_BOOTS, PROTECTION, 4, FEATHER_FALLING, 4));
				kit[0] = gear.item(Items.NETHERITE_SWORD, SHARPNESS, 5, UNBREAKING, 3);
				kit[1] = gear.item(Items.NETHERITE_AXE, SHARPNESS, 5, UNBREAKING, 3);
				kit[2] = new ItemStack(Items.ENDER_PEARL, 16);
				kit[3] = new ItemStack(Items.GOLDEN_APPLE, 64);
				kit[4] = new ItemStack(Items.ELYTRA);
				kit[5] = new ItemStack(Items.WIND_CHARGE, 64);
				kit[6] = gear.item(Items.MACE, Enchantments.BREACH, 4, UNBREAKING, 3);
				kit[7] = gear.item(Items.MACE, Enchantments.WIND_BURST, 1, Enchantments.DENSITY, 5, UNBREAKING, 3);
				kit[8] = gear.item(Items.SHIELD, MENDING, 1, UNBREAKING, 3);
				for (int row = 9; row < 36; row += 9) kit[row] = new ItemStack(Items.ENDER_PEARL, 16);
				for (int slot = 10; slot < 17; slot++) kit[slot] = potion(Items.SPLASH_POTION, Potions.STRONG_STRENGTH, 1);
				kit[17] = new ItemStack(Items.GOLDEN_APPLE, 64);
				for (int slot = 19; slot < 26; slot++) kit[slot] = potion(Items.SPLASH_POTION, Potions.STRONG_SWIFTNESS, 1);
				kit[26] = potionShulker();
				for (int slot = 28; slot < 31; slot++) kit[slot] = potion(Items.SPLASH_POTION, Potions.STRONG_STRENGTH, 1);
				for (int slot = 31; slot < 34; slot++) kit[slot] = potion(Items.SPLASH_POTION, Potions.STRONG_SWIFTNESS, 1);
				kit[34] = new ItemStack(Items.WIND_CHARGE, 64);
				kit[35] = new ItemStack(Items.TOTEM_OF_UNDYING);
				kit[OFFHAND] = new ItemStack(Items.TOTEM_OF_UNDYING);
			}
			case POTION -> {
				armor(kit, gear.item(Items.DIAMOND_HELMET, PROTECTION, 4, UNBREAKING, 3), gear.item(Items.DIAMOND_CHESTPLATE, PROTECTION, 4, UNBREAKING, 3),
						gear.item(Items.DIAMOND_LEGGINGS, PROTECTION, 4, UNBREAKING, 3), gear.item(Items.DIAMOND_BOOTS, PROTECTION, 4, UNBREAKING, 3));
				kit[0] = gear.item(Items.DIAMOND_SWORD, SHARPNESS, 5, Enchantments.SWEEPING_EDGE, 3, UNBREAKING, 3);
				for (int slot = 1; slot < 9; slot++) kit[slot] = potion(Items.SPLASH_POTION, Potions.STRONG_HEALING, 1);
				// each inventory row: six healing, then strength, speed and regeneration
				for (int row = 9; row < 36; row += 9) {
					for (int slot = row; slot < row + 6; slot++) kit[slot] = potion(Items.SPLASH_POTION, Potions.STRONG_HEALING, 1);
					kit[row + 6] = potion(Items.SPLASH_POTION, Potions.STRONG_STRENGTH, 1);
					kit[row + 7] = potion(Items.SPLASH_POTION, Potions.STRONG_SWIFTNESS, 1);
					kit[row + 8] = potion(Items.SPLASH_POTION, Potions.LONG_REGENERATION, 1);
				}
				kit[OFFHAND] = new ItemStack(Items.COOKED_BEEF, 5);
			}
			case OP -> {
				armor(kit, gear.item(Items.NETHERITE_HELMET, PROTECTION, 4, Enchantments.RESPIRATION, 3, Enchantments.AQUA_AFFINITY, 1, MENDING, 1, UNBREAKING, 3),
						gear.item(Items.NETHERITE_CHESTPLATE, PROTECTION, 4, MENDING, 1, UNBREAKING, 3),
						gear.item(Items.NETHERITE_LEGGINGS, PROTECTION, 4, Enchantments.SWIFT_SNEAK, 3, MENDING, 1, UNBREAKING, 3),
						gear.item(Items.NETHERITE_BOOTS, PROTECTION, 4, FEATHER_FALLING, 4, Enchantments.DEPTH_STRIDER, 3, MENDING, 1, UNBREAKING, 3));
				// as on duel servers: apples in the off hand, sword and pearls, every other slot a splash of
				// strength or speed, taking turns
				kit[0] = gear.item(Items.NETHERITE_SWORD, SHARPNESS, 5, Enchantments.SWEEPING_EDGE, 3, MENDING, 1, UNBREAKING, 3);
				kit[1] = new ItemStack(Items.ENDER_PEARL, 16);
				for (int slot = 9; slot < 13; slot++) kit[slot] = new ItemStack(Items.ENDER_PEARL, 16);
				kit[13] = new ItemStack(Items.GOLDEN_APPLE, 64);
				for (int slot = 2; slot < Inventory.INVENTORY_SIZE; slot++) {
					if (!kit[slot].isEmpty()) continue;
					kit[slot] = potion(Items.SPLASH_POTION, slot % 2 == 0 ? Potions.STRONG_STRENGTH : Potions.STRONG_SWIFTNESS, 1);
				}
				kit[OFFHAND] = new ItemStack(Items.GOLDEN_APPLE, 64);
			}
			case NETH_POT -> {
				armor(kit, gear.item(Items.NETHERITE_HELMET, PROTECTION, 4, MENDING, 1, UNBREAKING, 3), gear.item(Items.NETHERITE_CHESTPLATE, PROTECTION, 4, MENDING, 1, UNBREAKING, 3),
						gear.item(Items.NETHERITE_LEGGINGS, PROTECTION, 4, MENDING, 1, UNBREAKING, 3), gear.item(Items.NETHERITE_BOOTS, PROTECTION, 4, MENDING, 1, UNBREAKING, 3));
				kit[0] = gear.item(Items.NETHERITE_SWORD, SHARPNESS, 5, Enchantments.FIRE_ASPECT, 2, MENDING, 1, UNBREAKING, 3);
				for (int slot = 1; slot < 6; slot++) kit[slot] = potion(Items.SPLASH_POTION, Potions.STRONG_HEALING, 1);
				kit[6] = potion(Items.SPLASH_POTION, Potions.STRONG_STRENGTH, 1);
				kit[7] = potion(Items.SPLASH_POTION, Potions.STRONG_SWIFTNESS, 1);
				kit[8] = new ItemStack(Items.TOTEM_OF_UNDYING);
				for (int slot = 9; slot < 14; slot++) kit[slot] = potion(Items.SPLASH_POTION, Potions.STRONG_HEALING, 1);
				for (int slot = 14; slot < 18; slot++) kit[slot] = potion(Items.SPLASH_POTION, Potions.STRONG_STRENGTH, 1);
				for (int slot = 18; slot < 23; slot++) kit[slot] = potion(Items.SPLASH_POTION, Potions.STRONG_HEALING, 1);
				for (int slot = 23; slot < 27; slot++) kit[slot] = potion(Items.SPLASH_POTION, Potions.STRONG_SWIFTNESS, 1);
				for (int slot = 27; slot < 34; slot++) kit[slot] = potion(Items.SPLASH_POTION, Potions.STRONG_HEALING, 1);
				kit[34] = new ItemStack(Items.EXPERIENCE_BOTTLE, 64);
				kit[35] = new ItemStack(Items.TOTEM_OF_UNDYING);
				kit[OFFHAND] = new ItemStack(Items.GOLDEN_APPLE, 64);
			}
			case SMP -> {
				armor(kit, gear.item(Items.NETHERITE_HELMET, PROTECTION, 4, Enchantments.RESPIRATION, 3, Enchantments.AQUA_AFFINITY, 1, MENDING, 1, UNBREAKING, 3),
						gear.item(Items.NETHERITE_CHESTPLATE, PROTECTION, 4, MENDING, 1, UNBREAKING, 3),
						gear.item(Items.NETHERITE_LEGGINGS, PROTECTION, 4, Enchantments.SWIFT_SNEAK, 3, MENDING, 1, UNBREAKING, 3),
						gear.item(Items.NETHERITE_BOOTS, PROTECTION, 4, FEATHER_FALLING, 4, Enchantments.SOUL_SPEED, 3, Enchantments.DEPTH_STRIDER, 3, MENDING, 1, UNBREAKING, 3));
				kit[0] = gear.item(Items.NETHERITE_SWORD, SHARPNESS, 5, Enchantments.SWEEPING_EDGE, 3, Enchantments.FIRE_ASPECT, 2, MENDING, 1, UNBREAKING, 3);
				kit[1] = new ItemStack(Items.GOLDEN_APPLE, 64);
				kit[2] = new ItemStack(Items.ENDER_PEARL, 16);
				kit[3] = gear.item(Items.NETHERITE_AXE, SHARPNESS, 5, Enchantments.EFFICIENCY, 5, MENDING, 1, UNBREAKING, 3);
				kit[4] = new ItemStack(Items.EXPERIENCE_BOTTLE, 64);
				kit[5] = potion(Items.SPLASH_POTION, Potions.STRONG_STRENGTH, 1);
				kit[6] = potion(Items.SPLASH_POTION, Potions.STRONG_SWIFTNESS, 1);
				kit[7] = potion(Items.SPLASH_POTION, Potions.LONG_FIRE_RESISTANCE, 1);
				kit[8] = new ItemStack(Items.TOTEM_OF_UNDYING);
				for (int slot = 9; slot < 18; slot++) kit[slot] = potion(Items.SPLASH_POTION, Potions.STRONG_STRENGTH, 1);
				for (int slot = 18; slot < 27; slot++) kit[slot] = potion(Items.SPLASH_POTION, Potions.STRONG_SWIFTNESS, 1);
				kit[27] = gear.item(Items.NETHERITE_SWORD, SHARPNESS, 5, Enchantments.KNOCKBACK, 1, Enchantments.SWEEPING_EDGE, 3, Enchantments.FIRE_ASPECT, 2, MENDING, 1, UNBREAKING, 3);
				kit[28] = new ItemStack(Items.GOLDEN_APPLE, 64);
				kit[29] = new ItemStack(Items.ENDER_PEARL, 16);
				kit[30] = potion(Items.SPLASH_POTION, Potions.STRONG_STRENGTH, 1);
				kit[31] = potion(Items.SPLASH_POTION, Potions.STRONG_STRENGTH, 1);
				kit[32] = potion(Items.SPLASH_POTION, Potions.STRONG_SWIFTNESS, 1);
				kit[33] = potion(Items.SPLASH_POTION, Potions.STRONG_SWIFTNESS, 1);
				kit[34] = potion(Items.SPLASH_POTION, Potions.LONG_FIRE_RESISTANCE, 1);
				kit[35] = potion(Items.SPLASH_POTION, Potions.LONG_FIRE_RESISTANCE, 1);
				kit[OFFHAND] = gear.item(Items.SHIELD, MENDING, 1, UNBREAKING, 3);
			}
			case UHC -> {
				armor(kit, gear.item(Items.DIAMOND_HELMET, PROTECTION, 3), gear.item(Items.DIAMOND_CHESTPLATE, PROTECTION, 2),
						gear.item(Items.DIAMOND_LEGGINGS, PROTECTION, 2), gear.item(Items.DIAMOND_BOOTS, PROTECTION, 3));
				kit[0] = gear.item(Items.DIAMOND_SWORD, SHARPNESS, 3);
				kit[1] = gear.item(Items.DIAMOND_AXE, Enchantments.EFFICIENCY, 3);
				kit[2] = goldenHeads(2);
				kit[3] = new ItemStack(Items.GOLDEN_APPLE, 8);
				kit[4] = new ItemStack(Items.WATER_BUCKET);
				kit[5] = new ItemStack(Items.LAVA_BUCKET);
				kit[6] = loadedCrossbow(gear.item(Items.CROSSBOW, Enchantments.PIERCING, 1));
				kit[7] = new ItemStack(Items.OAK_PLANKS, 64);
				kit[8] = new ItemStack(Items.COBWEB, 8);
				for (int slot = 12; slot < 15; slot++) kit[slot] = new ItemStack(Items.WATER_BUCKET);
				kit[17] = new ItemStack(Items.ARROW, 10);
				kit[22] = new ItemStack(Items.LAVA_BUCKET);
				kit[26] = gear.item(Items.BOW, Enchantments.POWER, 1);
				kit[31] = gear.item(Items.DIAMOND_PICKAXE, Enchantments.EFFICIENCY, 3);
				kit[35] = new ItemStack(Items.OAK_PLANKS, 64);
				kit[OFFHAND] = new ItemStack(Items.SHIELD);
			}
		}
		return kit;
	}

	/** Golden Steve from the public TheSilentPro/heads catalogue (CC0), the face UHC servers give their golden heads. */
	private static final String GOLDEN_HEAD_SKIN = "http://textures.minecraft.net/texture/657f75a33f1cfbffc1374d663cce5b35d2edf9300ff718abf8d6a2a55e2b97e3";

	/**
	 * The UHC golden head: looks like a golden player head, eats like a golden apple that heals for longer. It stays
	 * an apple underneath so that a click on the ground eats it instead of placing a head.
	 */
	private static ItemStack goldenHeads(int count) {
		ItemStack heads = new ItemStack(Items.GOLDEN_APPLE, count);
		heads.set(DataComponents.CUSTOM_NAME, Component.literal("Golden Head").withStyle(ChatFormatting.GOLD));
		heads.set(DataComponents.ITEM_MODEL, Identifier.withDefaultNamespace("player_head"));
		String textures = Base64.getEncoder().encodeToString(("{\"textures\":{\"SKIN\":{\"url\":\"" + GOLDEN_HEAD_SKIN + "\"}}}").getBytes(StandardCharsets.UTF_8));
		PropertyMap properties = new PropertyMap(ImmutableMultimap.of("textures", new Property("textures", textures)));
		heads.set(DataComponents.PROFILE, ResolvableProfile.createResolved(new GameProfile(UUID.nameUUIDFromBytes(GOLDEN_HEAD_SKIN.getBytes(StandardCharsets.UTF_8)), "GoldenHead", properties)));
		heads.set(DataComponents.CONSUMABLE, Consumables.defaultFood()
				.onConsume(new ApplyStatusEffectsConsumeEffect(List.of(new MobEffectInstance(MobEffects.REGENERATION, 180, 1), new MobEffectInstance(MobEffects.ABSORPTION, 2400, 0))))
				.build());
		return heads;
	}

	private static ItemStack loadedCrossbow(ItemStack crossbow) {
		crossbow.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(new ItemStack(Items.ARROW)));
		return crossbow;
	}

	/** The refill box of the mace kit: more strength and speed to splash once the inventory runs out. */
	private static ItemStack potionShulker() {
		List<ItemStack> potions = new ArrayList<>();
		for (int i = 0; i < 13; i++) potions.add(potion(Items.SPLASH_POTION, Potions.STRONG_STRENGTH, 1));
		for (int i = 0; i < 14; i++) potions.add(potion(Items.SPLASH_POTION, Potions.STRONG_SWIFTNESS, 1));
		ItemStack box = new ItemStack(Items.SHULKER_BOX);
		box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(potions));
		return box;
	}

	private static void armor(ItemStack[] kit, ItemStack head, ItemStack chest, ItemStack legs, ItemStack feet) {
		kit[HEAD] = head;
		kit[CHEST] = chest;
		kit[LEGS] = legs;
		kit[FEET] = feet;
	}

	private static ItemStack potion(Item item, Holder<Potion> potion, int count) {
		return PotionContents.createItemStack(item, potion).copyWithCount(count);
	}

	private record Gear(HolderLookup.RegistryLookup<Enchantment> enchantments) {
		/** An item with enchantments given as pairs: key, level, key, level... */
		@SuppressWarnings("unchecked")
		ItemStack item(Item item, Object... levels) {
			ItemStack stack = new ItemStack(item);
			for (int i = 0; i < levels.length; i += 2) stack.enchant(enchantments.getOrThrow((ResourceKey<Enchantment>) levels[i]), (Integer) levels[i + 1]);
			return stack;
		}
	}
}
