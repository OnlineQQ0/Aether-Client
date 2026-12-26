package dev.aether.chests;

import dev.aether.ui.Draw;
import dev.aether.ui.L;
import dev.aether.util.ChatEntry;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenCustomHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** One kind of item and all the places it lies in. */
public final class Find {
	private static final long DAY = 24 * 60 * 60 * 1000L;

	/** What the thing is inside of, in its container. */
	private enum Wrap {
		NONE, SHULKER_BOX, BUNDLE
	}

	private static final class Where {
		final Place place;
		final Wrap wrap;
		int count;

		Where(Place place, Wrap wrap) {
			this.place = place;
			this.wrap = wrap;
		}
	}

	/** One of them, without its wear. */
	public final ItemStack stack;
	private final List<Where> places = new ArrayList<>(1);
	private long total;
	/** The total as it stands in the corner of the icon. */
	public String amount;
	/** Everything it can be found by, folded like the query. */
	private String words;

	private Find(ItemStack stack) {
		this.stack = stack;
	}

	/** Everything there is in the places, the biggest totals first. Only reads, so any thread will do. */
	static List<Find> all(List<Place> places) {
		Map<ItemStack, Find> kinds = new Object2ObjectLinkedOpenCustomHashMap<>(Stacks.ALIKE);
		for (Place place : places) for (Place.Pile pile : place.piles) add(kinds, place, pile.stack(), pile.count(), Wrap.NONE, Stacks.DEPTH);
		List<Find> finds = new ArrayList<>(kinds.values());
		for (Find find : finds) {
			find.amount = shortly(find.total);
			find.words = describe(find.stack);
		}
		finds.sort(Comparator.comparingLong((Find find) -> -find.total).thenComparing(find -> find.words));
		return finds;
	}

	private static void add(Map<ItemStack, Find> kinds, Place place, ItemStack stack, int count, Wrap wrap, int depth) {
		Find find = kinds.computeIfAbsent(Stacks.unworn(stack), Find::new);
		find.total += count;
		find.at(place, wrap).count += count;
		if (depth == 0) return;
		// what one sees in the chest is the outermost box
		Wrap within = wrap != Wrap.NONE ? wrap : stack.has(DataComponents.BUNDLE_CONTENTS) ? Wrap.BUNDLE : Wrap.SHULKER_BOX;
		for (ItemStack held : Stacks.inside(stack)) add(kinds, place, held, count * held.getCount(), within, depth - 1);
	}

	/** The places come one after another, so this one is among the last. */
	private Where at(Place place, Wrap wrap) {
		for (int i = places.size() - 1; i >= 0 && places.get(i).place == place; i--) if (places.get(i).wrap == wrap) return places.get(i);
		Where where = new Where(place, wrap);
		places.add(where);
		return where;
	}

	private static String shortly(long total) {
		if (total < 1000) return Long.toString(total);
		if (total < 10_000) return String.format(Locale.ROOT, "%.1fk", total / 100 / 10.0);
		return total < 1_000_000 ? total / 1000 + "k" : String.format(Locale.ROOT, "%.1fM", total / 100_000 / 10.0);
	}

	// ------------------------------------------------------------------ searching

	private static String describe(ItemStack stack) {
		String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
		StringBuilder words = new StringBuilder(stack.getHoverName().getString());
		// one that was renamed is found by what it is, too
		if (stack.has(DataComponents.CUSTOM_NAME)) words.append('\n').append(stack.getItemName().getString());
		words.append('\n').append(id).append('\n').append(id.replace('_', ' '));
		enchantments(stack, DataComponents.ENCHANTMENTS, words);
		enchantments(stack, DataComponents.STORED_ENCHANTMENTS, words);
		return ChatEntry.fold(FormattedText.of(words.toString()));
	}

	private static void enchantments(ItemStack stack, DataComponentType<ItemEnchantments> type, StringBuilder words) {
		for (var enchantment : stack.getOrDefault(type, ItemEnchantments.EMPTY).entrySet()) {
			String id = enchantment.getKey().getRegisteredName();
			words.append('\n').append(Enchantment.getFullname(enchantment.getKey(), enchantment.getIntValue()).getString());
			words.append('\n').append(id.substring(id.indexOf(':') + 1).replace('_', ' ')).append(' ').append(enchantment.getIntValue());
		}
	}

	/** The finds with every word of the query in their name, id or enchantments. */
	public static List<Find> matching(List<Find> finds, String query) {
		if (query.isBlank()) return finds;
		String[] wanted = ChatEntry.fold(FormattedText.of(query.strip())).split("\\s+");
		List<Find> matching = new ArrayList<>();
		for (Find find : finds) if (find.matches(wanted)) matching.add(find);
		return matching;
	}

	private boolean matches(String[] wanted) {
		for (String word : wanted) if (!words.contains(word)) return false;
		return true;
	}

	// ------------------------------------------------------------------ the way there

	/** How many lie in each place of this dimension, the nearest first. */
	List<Map.Entry<Place, Integer>> nearest(String dimension, Vec3 from, int most) {
		Map<Place, Integer> here = new HashMap<>();
		for (Where where : places) if (dimension.equals(where.place.dimension)) here.merge(where.place, where.count, Integer::sum);
		return here.entrySet().stream().sorted(Comparator.comparingDouble(entry -> entry.getKey().middle().distanceToSqr(from))).limit(most).toList();
	}

	/**
	 * Where it lies, a line each: the ender chest, which is at hand anywhere, then this dimension from near to far, then
	 * the others.
	 */
	public List<Component> directions(Level level, Vec3 from, int most) {
		String dimension = Place.dimension(level);
		return places.stream()
				.sorted(Comparator.comparingInt((Where where) -> where.place.kind == ContainerKind.ENDER_CHEST ? 0 : dimension.equals(where.place.dimension) ? 1 : 2)
						.thenComparingDouble(where -> dimension.equals(where.place.dimension) ? where.place.middle().distanceToSqr(from) : -where.count))
				.limit(most).map(where -> direction(where, dimension, from)).toList();
	}

	private static Component direction(Where where, String dimension, Vec3 from) {
		Place place = where.place;
		StringBuilder line = new StringBuilder("×").append(where.count).append(" · ");
		if (place.kind == ContainerKind.ENDER_CHEST) line.append(L.tr("container.enderchest", "Ender Chest"));
		else if (dimension.equals(place.dimension)) line.append(metres((int) Math.round(Math.sqrt(place.middle().distanceToSqr(from)))));
		else {
			BlockPos pos = place.blocks.getFirst();
			line.append(dimensionName(place.dimension)).append(' ').append(pos.getX()).append(' ').append(pos.getY()).append(' ').append(pos.getZ());
		}
		if (where.wrap == Wrap.SHULKER_BOX) line.append(" · ").append(L.tr("aether.chests.in_shulker", "in a shulker box"));
		if (where.wrap == Wrap.BUNDLE) line.append(" · ").append(L.tr("aether.chests.in_bundle", "in a bundle"));
		MutableComponent text = Component.literal(line.toString()).withColor(Draw.LILAC & 0xFFFFFF);
		long days = (System.currentTimeMillis() - place.seen) / DAY;
		if (days > 0) text.append(Component.literal(" · " + L.tr("aether.chests.days", "%s d ago", days)).withStyle(ChatFormatting.GRAY));
		return text;
	}

	static String metres(int metres) {
		return L.tr("aether.chests.metres", "%s m", metres);
	}

	/** The game names its three dimensions only in other places. */
	private static String dimensionName(String dimension) {
		return switch (dimension) {
			case "minecraft:overworld" -> L.tr("flat_world_preset.minecraft.overworld", "Overworld");
			case "minecraft:the_nether" -> L.tr("advancements.nether.root.title", "Nether");
			case "minecraft:the_end" -> L.tr("advancements.end.root.title", "The End");
			default -> dimension.substring(dimension.lastIndexOf('/') + 1).replaceFirst("^.*:", "").replace('_', ' ');
		};
	}
}
