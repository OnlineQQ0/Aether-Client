package dev.aether.prices;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A stack with a price in its lore.
 *
 * @param total    the price of the whole stack, or 0 when the lore only names one per item
 * @param unit     what one item costs
 * @param goods    see {@link Goods}; null when this price says nothing about what the thing usually costs
 * @param mark     the same for the same lot, however often it is shown
 * @param signed   the lore names the seller, so another lot of the same price can be told from this one
 */
public record Lot(double total, double unit, String currency, String written, String goods, int mark, boolean signed) {
	private static final Pattern BIDS = Pattern.compile("(?<!\\p{L})(?:ставк|ставок|bid)");
	private static final Pattern SELLER = Pattern.compile("(?:продавец|владелец|seller|owner)[^\\p{L}\\d_]*([^|(•]*)");

	/** Null for a stack without a price. */
	public static Lot of(ItemStack stack) {
		ItemLore lore = stack.get(DataComponents.LORE);
		if (lore == null || lore.lines().isEmpty()) return null;
		List<Component> lines = lore.lines();
		PriceLine whole = null, asked = null;
		for (Component line : lines) {
			PriceLine price = PriceLine.read(line.getString());
			if (price == null) continue;
			if (whole == null && price.pieces() == 0) whole = price;
			if (!price.selling() && (asked == null || asked.pieces() != 0 && price.pieces() == 0)) asked = price;
		}
		if (whole == null && asked == null) return null;
		double total = whole == null ? 0 : whole.amount();
		int count = stack.getCount();
		if (asked == null) return new Lot(total, whole.each(count), whole.currency(), whole.written(), null, 0, false);

		String seller = null;
		boolean bids = false;
		for (int i = 0; i < lines.size() && !bids; i++) {
			String text = PriceLine.plain(lines.get(i).getString());
			bids = BIDS.matcher(text).find();
			if (seller != null) continue;
			Matcher named = SELLER.matcher(text);
			if (!named.find()) continue;
			seller = named.group(1).strip();
			// a heading with the name under it
			if (seller.isEmpty() && i + 1 < lines.size()) seller = PriceLine.plain(lines.get(i + 1).getString()).strip();
		}
		// what is asked at the start of an auction isn't what the thing will cost
		String goods = bids || Goods.worn(stack) ? null : Goods.of(stack);
		int mark = (count * 31 + Double.hashCode(asked.amount())) * 31 + (seller == null ? 0 : seller.hashCode());
		return new Lot(total, asked.each(count), asked.currency(), asked.written(), goods, mark, seller != null);
	}
}
