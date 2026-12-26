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
 * @param asked    one can buy it for this; otherwise it is only what a shop pays
 * @param goods    see {@link Goods}; null when this price says nothing about what the thing usually costs
 * @param mark     the same for the same lot, however often it is shown
 * @param signed   the lore names the seller, so another lot of the same price can be told from this one
 */
public record Lot(double total, double unit, boolean asked, String currency, String written, String goods, int mark, boolean signed) {
	private static final Pattern BIDS = Pattern.compile("(?<!\\p{L})(?:ставк|ставок|bid)");
	/** The name, and not the time left when it is in the same line: that one makes a new lot of an old one every second. */
	private static final Pattern SELLER = Pattern.compile("(?:продавец|владелец|seller|owner)[^\\p{L}\\d_]*([^|(•,;]*?)\\s*(?:[|(•,;]|\\d+(?::\\d\\d|\\s?(?:д|ч|м|с|d|h|m|s)(?!\\p{L}))|$)");

	/** Null for a stack without a price. */
	public static Lot of(ItemStack stack) {
		ItemLore lore = stack.get(DataComponents.LORE);
		if (lore == null || lore.lines().isEmpty()) return null;
		List<Component> lines = lore.lines();
		PriceLine paid = null, asked = null;
		for (Component line : lines) {
			PriceLine price = PriceLine.read(line);
			if (price == null) continue;
			if (price.selling()) {
				if (paid == null && price.pieces() == 0) paid = price;
			} else if (asked == null || asked.pieces() != 0 && price.pieces() == 0) asked = price;
		}
		if (asked == null) return paid == null ? null : new Lot(paid.amount(), paid.each(stack), false, paid.currency(), paid.written(), null, 0, false);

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
		double unit = asked.each(stack);
		// a seller's lot that is bought piece by piece stays the same; without a name the amount and the count have to do
		int mark = seller != null ? Double.hashCode(unit) * 31 + seller.hashCode() : stack.getCount() * 31 + Double.hashCode(asked.amount());
		return new Lot(asked.pieces() == 0 ? asked.amount() : 0, unit, true, asked.currency(), asked.written(), goods, mark, seller != null);
	}
}
