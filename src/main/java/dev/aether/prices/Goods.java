package dev.aether.prices;

import dev.aether.kits.Likeness;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** What kind of thing a stack is on a market, as a short text: whatever has the same one is worth the same. */
public final class Goods {
	private static final int LONGEST_NAME = 64;
	/** "Бур II": servers write enchantments of their own into the lore. */
	private static final Pattern OWN_ENCHANTMENT = Pattern.compile("[^\\p{L}\\d]*\\p{L}[\\p{L} '-]{1,30} [ivx]{1,5}");

	private Goods() {
	}

	/** Null for what has no price of its own: a box or a bundle costs what is in it. */
	public static String of(ItemStack stack) {
		if (stack.isEmpty() || !Likeness.inside(stack).isEmpty()) return null;
		StringBuilder goods = new StringBuilder(brief(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()));
		enchantments(goods, stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY));
		enchantments(goods, stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY));
		ownEnchantments(goods, stack);
		potion(goods, stack);
		var rocket = stack.get(DataComponents.FIREWORKS);
		if (rocket != null) goods.append(";flight=").append(rocket.flightDuration());
		var map = stack.get(DataComponents.MAP_ID);
		if (map != null) goods.append(";map=").append(map.id());
		var omen = stack.get(DataComponents.OMINOUS_BOTTLE_AMPLIFIER);
		if (omen != null) goods.append(";omen=").append(omen.value());
		// a spawner's mob
		var block = stack.get(DataComponents.BLOCK_ENTITY_DATA);
		if (block != null) goods.append(";block=").append(Integer.toHexString(block.copyTagWithoutId().hashCode()));

		String name = Likeness.serverName(stack);
		if (name != null) goods.append(";name=").append(name.length() > LONGEST_NAME ? Integer.toHexString(name.hashCode()) : name);
		else if (stack.is(Items.PLAYER_HEAD)) goods.append(";face=").append(Integer.toHexString(Likeness.face(stack).hashCode()));
		var model = stack.get(DataComponents.ITEM_MODEL);
		if (model != null && !Objects.equals(model, stack.getPrototype().get(DataComponents.ITEM_MODEL))) goods.append(";model=").append(brief(model.toString()));
		var custom = stack.get(DataComponents.CUSTOM_MODEL_DATA);
		if (custom != null) goods.append(";look=").append(Integer.toHexString(custom.toString().hashCode()));
		return goods.toString();
	}

	private static String brief(String id) {
		return id.startsWith("minecraft:") ? id.substring(10) : id;
	}

	private static void enchantments(StringBuilder goods, ItemEnchantments enchantments) {
		if (enchantments.isEmpty()) return;
		// in the same order however the server lists them
		TreeSet<String> names = new TreeSet<>();
		for (Holder<Enchantment> enchantment : enchantments.keySet()) names.add(brief(enchantment.getRegisteredName()) + "=" + enchantments.getLevel(enchantment));
		for (String name : names) goods.append(';').append(name);
	}

	private static void ownEnchantments(StringBuilder goods, ItemStack stack) {
		TreeSet<String> names = new TreeSet<>();
		for (Component line : stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines()) {
			String text = line.getString().stripTrailing();
			if (text.isEmpty() || "IVX".indexOf(text.charAt(text.length() - 1)) < 0) continue;
			text = PriceLine.plain(text);
			if (OWN_ENCHANTMENT.matcher(text).matches()) names.add(text);
		}
		for (String name : names) goods.append(';').append(name);
	}

	private static void potion(StringBuilder goods, ItemStack stack) {
		var potion = stack.get(DataComponents.POTION_CONTENTS);
		if (potion == null) return;
		TreeSet<String> effects = new TreeSet<>();
		for (MobEffectInstance effect : potion.getAllEffects()) {
			effects.add(brief(effect.getEffect().getRegisteredName()) + "=" + (effect.getAmplifier() + 1) + "x" + effect.getDuration() / 20);
		}
		// water, awkward and the like have no effects
		for (String effect : effects.isEmpty() ? List.of(potion.potion().map(Holder::getRegisteredName).map(Goods::brief).orElse("empty")) : effects) goods.append(';').append(effect);
	}

	/** Worn gear is sold for less, and how much less nobody can tell. */
	static boolean worn(ItemStack stack) {
		return stack.isDamageableItem() && stack.getDamageValue() * 10 > stack.getMaxDamage();
	}
}
