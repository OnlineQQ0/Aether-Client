package dev.aether.kits;

import dev.aether.ui.L;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffectUtil;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * How well a stack does for one a kit asks for. Wear never counts, nor does anything that only changes the looks (a
 * trim, a dye, a name from an anvil); it only decides between two that are otherwise as good.
 */
public final class Likeness {
	/** Another thing altogether. */
	public static final int OTHER = 0;
	/** The same thing with other enchantments, attributes or the like. */
	public static final int DIFFERENT = 1;
	/** Does the same in every way. */
	public static final int SAME = 2;
	/** Equal in every component except wear. */
	public static final int TWIN = 3;

	private static final Pattern NUMBERS = Pattern.compile("[\\d.,]+");

	private Likeness() {
	}

	public static int of(ItemStack want, ItemStack have) {
		if (want.isEmpty() || have.isEmpty() || want.getItem() != have.getItem()) return OTHER;
		if (twins(want, have)) return TWIN;
		int distance = compare(want, have, null);
		return distance < 0 ? OTHER : distance == 0 ? SAME : DIFFERENT;
	}

	/** How far a stand-in is from what is wanted: a level of an enchantment counts as one. */
	static int distance(ItemStack want, ItemStack have) {
		return Math.max(0, compare(want, have, null));
	}

	/** The least different of several stand-ins, or null when none is even the same thing. */
	public static <T> T closest(ItemStack want, List<T> offered, Function<T, ItemStack> stack) {
		T best = null;
		int bestDistance = Integer.MAX_VALUE;
		for (T offer : offered) {
			if (of(want, stack.apply(offer)) != DIFFERENT) continue;
			int distance = distance(want, stack.apply(offer));
			if (distance >= bestDistance) continue;
			bestDistance = distance;
			best = offer;
		}
		return best;
	}

	/** What a stand-in lacks or has besides, in one short line; the most telling differences come first. */
	public static String difference(ItemStack want, ItemStack have) {
		List<String> words = new ArrayList<>();
		compare(want, have, words::add);
		if (words.size() <= 2) return String.join(", ", words);
		return words.get(0) + ", " + words.get(1) + " +" + (words.size() - 2);
	}

	private static boolean twins(ItemStack a, ItemStack b) {
		if (ItemStack.isSameItemSameComponents(a, b)) return true;
		return (a.isDamageableItem() || a.has(DataComponents.REPAIR_COST) || b.has(DataComponents.REPAIR_COST)) && ItemStack.isSameItemSameComponents(unworn(a), unworn(b));
	}

	private static ItemStack unworn(ItemStack stack) {
		ItemStack fresh = stack.copy();
		fresh.remove(DataComponents.DAMAGE);
		fresh.remove(DataComponents.REPAIR_COST);
		return fresh;
	}

	/** The distance, or -1 for another thing. Words for the differences go to {@code say}, unless it is null. */
	private static int compare(ItemStack want, ItemStack have, Consumer<String> say) {
		if (!sameThing(want, have)) return -1;
		return enchantments(want.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY), have.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY), say)
				+ enchantments(want.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY), have.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY), say)
				+ attributes(want, have, say)
				+ effects(want, have, say)
				+ flight(want, have, say)
				+ contents(want, have, say)
				+ name(want, have, say)
				+ lore(want, have, say);
	}

	/**
	 * Whether it is the same kind of thing at all. For gear the item decides; a potion is its effects, a book its
	 * enchantments, a head its face, and what servers make out of sugar or dye goes by its name and look.
	 */
	private static boolean sameThing(ItemStack want, ItemStack have) {
		if (want.is(Items.PLAYER_HEAD)) {
			String name = serverName(want);
			return name != null || serverName(have) != null ? Objects.equals(name, serverName(have)) : face(want).equals(face(have));
		}
		if (want.has(DataComponents.STORED_ENCHANTMENTS)
				&& !want.get(DataComponents.STORED_ENCHANTMENTS).keySet().equals(have.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY).keySet())) return false;
		if (!Objects.equals(want.get(DataComponents.INSTRUMENT), have.get(DataComponents.INSTRUMENT)) || !Objects.equals(want.get(DataComponents.MAP_ID), have.get(DataComponents.MAP_ID))) return false;
		PotionContents potion = want.get(DataComponents.POTION_CONTENTS), other = have.get(DataComponents.POTION_CONTENTS);
		if (potion != null && other != null) {
			Map<Holder<MobEffect>, MobEffectInstance> effects = effects(potion), others = effects(other);
			if (!effects.keySet().equals(others.keySet()) || effects.isEmpty() && !potion.potion().equals(other.potion())) return false;
		}
		if (want.getMaxStackSize() == 1) return true;
		return Objects.equals(serverName(want), serverName(have)) && Objects.equals(want.get(DataComponents.ITEM_MODEL), have.get(DataComponents.ITEM_MODEL))
				&& Objects.equals(want.get(DataComponents.CUSTOM_MODEL_DATA), have.get(DataComponents.CUSTOM_MODEL_DATA));
	}

	/** A name a server gave: an anvil leaves plain text without any style, and such a name says nothing about the item. */
	public static String serverName(ItemStack stack) {
		Component name = stack.get(DataComponents.CUSTOM_NAME);
		if (name == null || name.getSiblings().isEmpty() && name.getStyle().equals(Style.EMPTY)) return null;
		return name.getString();
	}

	public static String face(ItemStack head) {
		ResolvableProfile profile = head.get(DataComponents.PROFILE);
		if (profile == null) return "";
		for (var texture : profile.partialProfile().properties().get("textures")) return texture.value();
		return profile.name().orElse("");
	}

	private static int enchantments(ItemEnchantments want, ItemEnchantments have, Consumer<String> say) {
		if (want.equals(have)) return 0;
		int distance = 0;
		for (Holder<Enchantment> enchantment : want.keySet()) {
			int wanted = want.getLevel(enchantment), level = have.getLevel(enchantment);
			if (level == wanted) continue;
			distance += level == 0 ? wanted + 1 : Math.abs(wanted - level);
			if (say == null) continue;
			String name = enchantment.value().description().getString();
			say.accept(level == 0 ? without(leveled(enchantment, name, wanted)) : name + " " + roman(wanted) + " → " + roman(level));
		}
		for (Holder<Enchantment> enchantment : have.keySet()) {
			if (want.getLevel(enchantment) > 0) continue;
			distance++;
			if (say != null) say.accept("+" + leveled(enchantment, enchantment.value().description().getString(), have.getLevel(enchantment)));
		}
		return distance;
	}

	private static String without(String what) {
		return L.tr("aether.kits.without", "no %s", what);
	}

	private static String leveled(Holder<Enchantment> enchantment, String name, int level) {
		return level == 1 && enchantment.value().getMaxLevel() == 1 ? name : name + " " + roman(level);
	}

	private static String roman(int level) {
		// the game has words for the first ten only
		return level > 10 ? String.valueOf(level) : Component.translatable("enchantment.level." + level).getString();
	}

	private record Bonus(Holder<Attribute> attribute, AttributeModifier.Operation operation, EquipmentSlotGroup slot) {
	}

	private static Map<Bonus, Double> bonuses(ItemStack stack) {
		Map<Bonus, Double> bonuses = new HashMap<>();
		for (ItemAttributeModifiers.Entry entry : stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).modifiers()) {
			bonuses.merge(new Bonus(entry.attribute(), entry.modifier().operation(), entry.slot()), entry.modifier().amount(), Double::sum);
		}
		return bonuses;
	}

	private static int attributes(ItemStack want, ItemStack have, Consumer<String> say) {
		if (want.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).equals(have.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY))) return 0;
		Map<Bonus, Double> wanted = bonuses(want), actual = bonuses(have);
		int distance = 0;
		for (var entry : wanted.entrySet()) {
			Bonus bonus = entry.getKey();
			Double amount = actual.remove(bonus);
			if (amount != null && Math.abs(amount - entry.getValue()) < 1e-4) continue;
			distance += 2;
			if (say == null) continue;
			String name = Component.translatable(bonus.attribute().value().getDescriptionId()).getString();
			say.accept(amount == null ? without(name + " " + amount(bonus, entry.getValue())) : name + " " + amount(bonus, entry.getValue()) + " → " + amount(bonus, amount));
		}
		for (var entry : actual.entrySet()) {
			distance += 2;
			if (say != null) say.accept("+" + Component.translatable(entry.getKey().attribute().value().getDescriptionId()).getString() + " " + amount(entry.getKey(), entry.getValue()));
		}
		return distance;
	}

	private static String amount(Bonus bonus, double amount) {
		boolean share = bonus.operation() != AttributeModifier.Operation.ADD_VALUE;
		return (amount < 0 ? "" : "+") + ItemAttributeModifiers.ATTRIBUTE_MODIFIER_FORMAT.format(share ? amount * 100 : amount) + (share ? "%" : "");
	}

	private static Map<Holder<MobEffect>, MobEffectInstance> effects(PotionContents potion) {
		Map<Holder<MobEffect>, MobEffectInstance> effects = new HashMap<>();
		for (MobEffectInstance effect : potion.getAllEffects()) effects.put(effect.getEffect(), effect);
		return effects;
	}

	private static int effects(ItemStack want, ItemStack have, Consumer<String> say) {
		PotionContents potion = want.get(DataComponents.POTION_CONTENTS), other = have.get(DataComponents.POTION_CONTENTS);
		if (potion == null || other == null || potion.equals(other)) return 0;
		Map<Holder<MobEffect>, MobEffectInstance> others = effects(other);
		int distance = 0;
		for (MobEffectInstance effect : potion.getAllEffects()) {
			MobEffectInstance actual = others.get(effect.getEffect());
			boolean strength = effect.getAmplifier() != actual.getAmplifier();
			if (!strength && effect.getDuration() == actual.getDuration()) continue;
			distance++;
			if (say == null) continue;
			String name = effect.getEffect().value().getDisplayName().getString();
			say.accept(name + " " + (strength ? roman(effect.getAmplifier() + 1) + " → " + roman(actual.getAmplifier() + 1) : length(effect) + " → " + length(actual)));
		}
		return distance;
	}

	private static String length(MobEffectInstance effect) {
		return MobEffectUtil.formatDuration(effect, 1, 20).getString();
	}

	private static int flight(ItemStack want, ItemStack have, Consumer<String> say) {
		var rocket = want.get(DataComponents.FIREWORKS);
		var other = have.get(DataComponents.FIREWORKS);
		if (rocket == null || other == null || rocket.flightDuration() == other.flightDuration()) return 0;
		if (say != null) say.accept(L.tr("aether.kits.flight", "Flight %s → %s", rocket.flightDuration(), other.flightDuration()));
		return 1;
	}

	/** Boxes and bundles go by the kinds of things inside; how many are left of them doesn't count. */
	private static int contents(ItemStack want, ItemStack have, Consumer<String> say) {
		Set<Item> wanted = inside(want), actual = inside(have);
		if (wanted.equals(actual)) return 0;
		int distance = 0;
		for (Item kind : wanted) if (!actual.contains(kind)) distance += 2;
		for (Item kind : actual) if (!wanted.contains(kind)) distance++;
		if (say != null) say.accept(actual.isEmpty() ? L.tr("aether.kits.empty", "empty") : L.tr("aether.kits.contents", "other contents"));
		return distance;
	}

	/** The kinds of things in a box or a bundle. */
	public static Set<Item> inside(ItemStack stack) {
		ItemContainerContents box = stack.get(DataComponents.CONTAINER);
		BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
		if (box == null && bundle == null) return Set.of();
		Set<Item> kinds = new HashSet<>();
		if (box != null) for (ItemStack item : box.nonEmptyItems()) kinds.add(item.getItem());
		if (bundle != null) for (ItemStack item : bundle.items()) kinds.add(item.getItem());
		return kinds;
	}

	private static int name(ItemStack want, ItemStack have, Consumer<String> say) {
		String name = serverName(want);
		if (name == null || name.equals(serverName(have))) return 0;
		if (say != null) say.accept(without("«" + name.trim() + "»"));
		return 1;
	}

	/**
	 * Servers write their own enchantments into the lore. A line that is gone counts; more lines (a price, a seller) and
	 * other numbers in a line (a count of kills) don't.
	 */
	private static int lore(ItemStack want, ItemStack have, Consumer<String> say) {
		ItemLore lore = want.getOrDefault(DataComponents.LORE, ItemLore.EMPTY), other = have.getOrDefault(DataComponents.LORE, ItemLore.EMPTY);
		if (lore.lines().isEmpty() || lore.equals(other)) return 0;
		List<String> lines = new ArrayList<>();
		for (Component line : other.lines()) lines.add(plain(line));
		int distance = 0;
		for (Component line : lore.lines()) {
			String text = plain(line);
			if (text.isEmpty() || lines.contains(text)) continue;
			distance++;
			if (say != null) say.accept(without("«" + line.getString().trim() + "»"));
		}
		return distance;
	}

	private static String plain(Component line) {
		return NUMBERS.matcher(line.getString()).replaceAll("").trim();
	}
}
