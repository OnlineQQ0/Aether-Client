package dev.aether.arena;

import dev.aether.arena.ArenaSettings.Style;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;

import static net.minecraft.world.item.enchantment.Enchantments.BLAST_PROTECTION;
import static net.minecraft.world.item.enchantment.Enchantments.FEATHER_FALLING;
import static net.minecraft.world.item.enchantment.Enchantments.MENDING;
import static net.minecraft.world.item.enchantment.Enchantments.PROTECTION;
import static net.minecraft.world.item.enchantment.Enchantments.SHARPNESS;
import static net.minecraft.world.item.enchantment.Enchantments.UNBREAKING;

/**
 * The same gear for the player and the bots, one set per style, laid out like the kits of tier tests: Axe for
 * sword and shield, Sword for spam, Crystal, Mace and Diamond Pot as there, and the Netherite OP kit of
 * servers, with splash potions and pearls.
 */
final class Kits {
	/** Base attack speed for spam: far above any weapon's penalty, so swings never need to charge, as before 1.9. */
	private static final double SPAM_ATTACK_SPEED = 1024, VANILLA_ATTACK_SPEED = 4;

	private Kits() {
	}

	static void give(ServerPlayer player, Style style) {
		Inventory inventory = player.getInventory();
		inventory.clearContent();
		player.getAttribute(Attributes.ATTACK_SPEED).setBaseValue(style == Style.SPAM ? SPAM_ATTACK_SPEED : VANILLA_ATTACK_SPEED);
		Gear gear = new Gear(player.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT));
		switch (style) {
			case SWORD -> {
				armor(player, new ItemStack(Items.DIAMOND_HELMET), new ItemStack(Items.DIAMOND_CHESTPLATE), new ItemStack(Items.DIAMOND_LEGGINGS), new ItemStack(Items.DIAMOND_BOOTS));
				inventory.setItem(0, new ItemStack(Items.DIAMOND_SWORD));
				inventory.setItem(1, new ItemStack(Items.DIAMOND_AXE));
				inventory.setItem(2, new ItemStack(Items.BOW));
				inventory.setItem(3, new ItemStack(Items.CROSSBOW));
				inventory.setItem(8, new ItemStack(Items.ARROW, 6));
				player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
			}
			case SPAM -> {
				armor(player, gear.item(Items.DIAMOND_HELMET, PROTECTION, 4, UNBREAKING, 3), gear.item(Items.DIAMOND_CHESTPLATE, PROTECTION, 4, UNBREAKING, 3),
						gear.item(Items.DIAMOND_LEGGINGS, PROTECTION, 3, UNBREAKING, 3), gear.item(Items.DIAMOND_BOOTS, PROTECTION, 3, UNBREAKING, 3));
				inventory.setItem(0, gear.item(Items.DIAMOND_SWORD, UNBREAKING, 3));
			}
			case CRYSTAL -> {
				armor(player, gear.item(Items.NETHERITE_HELMET, PROTECTION, 4, MENDING, 1, UNBREAKING, 3), gear.item(Items.NETHERITE_CHESTPLATE, PROTECTION, 4, MENDING, 1, UNBREAKING, 3),
						gear.item(Items.NETHERITE_LEGGINGS, BLAST_PROTECTION, 4, MENDING, 1, UNBREAKING, 3),
						gear.item(Items.NETHERITE_BOOTS, BLAST_PROTECTION, 4, FEATHER_FALLING, 4, MENDING, 1, UNBREAKING, 3));
				inventory.setItem(0, gear.item(Items.NETHERITE_SWORD, SHARPNESS, 5, Enchantments.KNOCKBACK, 1, Enchantments.SWEEPING_EDGE, 3, MENDING, 1, UNBREAKING, 3));
				inventory.setItem(1, new ItemStack(Items.RESPAWN_ANCHOR, 64));
				inventory.setItem(2, new ItemStack(Items.GLOWSTONE, 64));
				inventory.setItem(3, new ItemStack(Items.END_CRYSTAL, 64));
				inventory.setItem(4, new ItemStack(Items.OBSIDIAN, 64));
				inventory.setItem(5, new ItemStack(Items.ENDER_PEARL, 16));
				inventory.setItem(6, new ItemStack(Items.GOLDEN_APPLE, 64));
				inventory.setItem(7, new ItemStack(Items.TOTEM_OF_UNDYING));
				inventory.setItem(8, gear.item(Items.SHIELD, MENDING, 1, UNBREAKING, 3));
				inventory.setItem(9, gear.item(Items.NETHERITE_AXE, SHARPNESS, 5, Enchantments.EFFICIENCY, 5, Enchantments.SILK_TOUCH, 1, MENDING, 1, UNBREAKING, 3));
				inventory.setItem(10, gear.item(Items.NETHERITE_PICKAXE, Enchantments.EFFICIENCY, 5, Enchantments.SILK_TOUCH, 1, MENDING, 1, UNBREAKING, 3));
				inventory.setItem(11, gear.item(Items.CROSSBOW, Enchantments.MULTISHOT, 1, Enchantments.QUICK_CHARGE, 3, MENDING, 1, UNBREAKING, 3));
				inventory.setItem(12, potion(Items.TIPPED_ARROW, Potions.SLOW_FALLING, 64));
				inventory.setItem(13, gear.item(Items.ELYTRA, MENDING, 1, UNBREAKING, 3));
				inventory.setItem(14, new ItemStack(Items.FIREWORK_ROCKET, 64));
				inventory.setItem(15, gear.item(Items.MACE, Enchantments.DENSITY, 5, Enchantments.WIND_BURST, 3, MENDING, 1, UNBREAKING, 3));
				inventory.setItem(16, new ItemStack(Items.EXPERIENCE_BOTTLE, 64));
				inventory.setItem(17, new ItemStack(Items.EXPERIENCE_BOTTLE, 64));
				inventory.setItem(18, new ItemStack(Items.ENDER_PEARL, 16));
				inventory.setItem(19, new ItemStack(Items.ENDER_PEARL, 16));
				inventory.setItem(20, new ItemStack(Items.END_CRYSTAL, 64));
				inventory.setItem(21, new ItemStack(Items.OBSIDIAN, 64));
				for (int slot = 22; slot < 36; slot++) inventory.setItem(slot, new ItemStack(Items.TOTEM_OF_UNDYING));
				player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
			}
			case MACE -> {
				armor(player, gear.item(Items.NETHERITE_HELMET, PROTECTION, 4), gear.item(Items.NETHERITE_CHESTPLATE, PROTECTION, 4),
						gear.item(Items.NETHERITE_LEGGINGS, PROTECTION, 4), gear.item(Items.NETHERITE_BOOTS, PROTECTION, 4, FEATHER_FALLING, 4));
				inventory.setItem(0, gear.item(Items.NETHERITE_SWORD, SHARPNESS, 5, UNBREAKING, 3));
				inventory.setItem(1, gear.item(Items.NETHERITE_AXE, SHARPNESS, 5, UNBREAKING, 3));
				inventory.setItem(2, new ItemStack(Items.ENDER_PEARL, 16));
				inventory.setItem(3, new ItemStack(Items.GOLDEN_APPLE, 64));
				inventory.setItem(4, new ItemStack(Items.WIND_CHARGE, 64));
				inventory.setItem(5, new ItemStack(Items.ELYTRA));
				inventory.setItem(6, gear.item(Items.MACE, Enchantments.BREACH, 4, UNBREAKING, 3));
				inventory.setItem(7, gear.item(Items.MACE, Enchantments.WIND_BURST, 1, Enchantments.DENSITY, 5, UNBREAKING, 3));
				inventory.setItem(8, gear.item(Items.SHIELD, MENDING, 1, UNBREAKING, 3));
				inventory.setItem(9, new ItemStack(Items.WIND_CHARGE, 64));
				for (int slot = 10; slot < 17; slot++) inventory.setItem(slot, potion(Items.SPLASH_POTION, Potions.STRONG_STRENGTH, 1));
				inventory.setItem(17, new ItemStack(Items.GOLDEN_APPLE, 64));
				inventory.setItem(18, new ItemStack(Items.ENDER_PEARL, 16));
				for (int slot = 19; slot < 26; slot++) inventory.setItem(slot, potion(Items.SPLASH_POTION, Potions.STRONG_SWIFTNESS, 1));
				inventory.setItem(26, new ItemStack(Items.TOTEM_OF_UNDYING));
				player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
			}
			case POTION -> {
				armor(player, gear.item(Items.DIAMOND_HELMET, PROTECTION, 4, UNBREAKING, 3), gear.item(Items.DIAMOND_CHESTPLATE, PROTECTION, 4, UNBREAKING, 3),
						gear.item(Items.DIAMOND_LEGGINGS, PROTECTION, 4, UNBREAKING, 3), gear.item(Items.DIAMOND_BOOTS, PROTECTION, 4, UNBREAKING, 3));
				inventory.setItem(0, gear.item(Items.DIAMOND_SWORD, SHARPNESS, 5, Enchantments.SWEEPING_EDGE, 3, UNBREAKING, 3));
				for (int slot = 1; slot < 27; slot++) inventory.setItem(slot, potion(Items.SPLASH_POTION, Potions.STRONG_HEALING, 1));
				for (int slot = 27; slot < 30; slot++) inventory.setItem(slot, potion(Items.SPLASH_POTION, Potions.STRONG_SWIFTNESS, 1));
				for (int slot = 30; slot < 33; slot++) inventory.setItem(slot, potion(Items.SPLASH_POTION, Potions.STRONG_STRENGTH, 1));
				for (int slot = 33; slot < 36; slot++) inventory.setItem(slot, potion(Items.SPLASH_POTION, Potions.LONG_REGENERATION, 1));
				player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.COOKED_BEEF, 5));
			}
			case OP -> {
				armor(player, gear.item(Items.NETHERITE_HELMET, PROTECTION, 4, MENDING, 1, UNBREAKING, 3), gear.item(Items.NETHERITE_CHESTPLATE, PROTECTION, 4, MENDING, 1, UNBREAKING, 3),
						gear.item(Items.NETHERITE_LEGGINGS, PROTECTION, 4, MENDING, 1, UNBREAKING, 3), gear.item(Items.NETHERITE_BOOTS, PROTECTION, 4, MENDING, 1, UNBREAKING, 3));
				inventory.setItem(0, gear.item(Items.NETHERITE_SWORD, SHARPNESS, 5, Enchantments.SWEEPING_EDGE, 3, UNBREAKING, 3));
				for (int slot = 1; slot < 5; slot++) inventory.setItem(slot, potion(Items.SPLASH_POTION, Potions.STRONG_HEALING, 1));
				inventory.setItem(5, new ItemStack(Items.ENDER_PEARL, 16));
				inventory.setItem(6, potion(Items.SPLASH_POTION, Potions.STRONG_STRENGTH, 1));
				inventory.setItem(7, potion(Items.SPLASH_POTION, Potions.STRONG_SWIFTNESS, 1));
				inventory.setItem(8, new ItemStack(Items.TOTEM_OF_UNDYING));
				for (int slot = 9; slot < 24; slot++) inventory.setItem(slot, potion(Items.SPLASH_POTION, Potions.STRONG_HEALING, 1));
				inventory.setItem(24, new ItemStack(Items.ENDER_PEARL, 16));
				inventory.setItem(25, new ItemStack(Items.EXPERIENCE_BOTTLE, 64));
				inventory.setItem(26, new ItemStack(Items.GOLDEN_APPLE, 64));
				for (int slot = 27; slot < 31; slot++) inventory.setItem(slot, potion(Items.SPLASH_POTION, Potions.STRONG_STRENGTH, 1));
				for (int slot = 31; slot < 35; slot++) inventory.setItem(slot, potion(Items.SPLASH_POTION, Potions.STRONG_SWIFTNESS, 1));
				inventory.setItem(35, new ItemStack(Items.TOTEM_OF_UNDYING));
				player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
			}
		}
		// a shield an axe disabled last round, a wind charge just thrown: all ready again
		var cooldowns = player.getCooldowns();
		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (!stack.isEmpty()) cooldowns.removeCooldown(cooldowns.getCooldownGroup(stack));
		}
		inventory.setSelectedSlot(0);
		player.inventoryMenu.broadcastChanges();
	}

	private static void armor(ServerPlayer player, ItemStack head, ItemStack chest, ItemStack legs, ItemStack feet) {
		player.setItemSlot(EquipmentSlot.HEAD, head);
		player.setItemSlot(EquipmentSlot.CHEST, chest);
		player.setItemSlot(EquipmentSlot.LEGS, legs);
		player.setItemSlot(EquipmentSlot.FEET, feet);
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
