package dev.aether.modules;

import dev.aether.config.ConfigManager;
import dev.aether.mixin.AbstractContainerScreenAccessor;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.ui.ContainerTooltip;
import dev.aether.ui.Draw;
import dev.aether.ui.L;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.ShulkerBoxBlock;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Extras in item tooltips: what's inside a shulker box, and the price per item on auctions and in shops. */
public class ItemTips extends Module {
	private static final Pattern PRICE_WORD = Pattern.compile("цен[аеуы]|стоимост|price|cost");
	private static final Pattern ALREADY_UNIT = Pattern.compile("за\\s*(1|одну|один|шт|единиц)|/\\s*шт|per item|each");
	private static final Pattern NUMBER = Pattern.compile("(\\d[\\d \\u00a0.,']*\\d|\\d)\\s*(кк|kk|млрд|млн|к|k|м|m|b)?(?![a-zа-яё])");

	private final BoolSetting preview = bool("preview", "Shulker box contents", true);
	private final BoolSetting onlyShift = bool("only_shift", "Only while holding Shift", false).visibleWhen(preview::get);
	private final BoolSetting unitPrice = bool("unit_price", "Price per item", true);
	private final NumberSetting fee = number("fee", "Auction fee", 0, 0, 50, 0.5, "%");
	private final BoolSetting summary = bool("summary", "Chest summary and cheapest lots", true);

	private record Lot(net.minecraft.world.inventory.Slot slot, double price) {
	}

	private List<Lot> lots = List.of();
	private long lastScan;
	private AbstractContainerScreen<?> scanned;
	private ScreenRectangle summaryArea;

	public ItemTips() {
		super("item_tips", "Item Tooltips", "Shulker contents and price per item", Category.MISC, "package");
		enabledByDefault = true;
		ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
			if (screen instanceof AbstractContainerScreen<?> container) ScreenEvents.afterRender(screen).register((s, g, mx, my, delta) -> drawSummary(g, container));
		});
	}

	/** Whether containers show the grid instead of the game's few lines of text. */
	public boolean showsPreview() {
		return isEnabled() && preview.get() && (!onlyShift.get() || mc.hasShiftDown());
	}

	public Optional<ContainerTooltip.Data> previewOf(ItemStack stack) {
		if (!showsPreview()) return Optional.empty();
		ItemContainerContents contents = stack.get(DataComponents.CONTAINER);
		if (contents == null || contents.nonEmptyStream().findAny().isEmpty()) return Optional.empty();
		int tint = 0;
		if (stack.getItem() instanceof BlockItem item && item.getBlock() instanceof ShulkerBoxBlock box && box.getColor() != null) {
			tint = box.getColor().getTextureDiffuseColor();
		}
		return Optional.of(new ContainerTooltip.Data(contents.stream().toList(), tint));
	}

	/** Adds the price per item under a stack's price line, if it has one. */
	public void addUnitPrice(ItemStack stack, List<Component> lines) {
		if (!isEnabled()) return;
		for (int i = 0; i < lines.size(); i++) {
			double price = priceIn(lines.get(i).getString());
			if (price <= 0) continue;
			int at = i + 1;
			if (unitPrice.get() && stack.getCount() > 1) {
				lines.add(at++, Component.literal(L.tr("aether.item_tips.unit", "Per item: %s", format(price / stack.getCount()))).withStyle(ChatFormatting.GRAY));
			}
			double share = 1 - fee.get() / 100;
			if (share < 1) {
				lines.add(at++, Component.literal(L.tr("aether.item_tips.after_fee", "After the fee: %s", format(price * share))).withStyle(ChatFormatting.GRAY));
				lines.add(at, Component.literal(L.tr("aether.item_tips.break_even", "Profit if resold above: %s", format(price / share))).withStyle(ChatFormatting.GRAY));
			}
			return;
		}
	}

	/** The price written in a line, or -1 when it isn't a line with a whole-stack price. */
	private static double priceIn(String line) {
		String text = line.toLowerCase(Locale.ROOT);
		if (ALREADY_UNIT.matcher(text).find()) return -1;
		Matcher word = PRICE_WORD.matcher(text);
		if (!word.find()) return -1;
		Matcher number = NUMBER.matcher(text);
		return number.find(word.end()) ? parsePrice(number.group(1), number.group(2)) : -1;
	}

	private static double priceOf(ItemStack stack) {
		ItemLore lore = stack.get(DataComponents.LORE);
		if (lore == null) return -1;
		for (Component line : lore.lines()) {
			double price = priceIn(line.getString());
			if (price > 0) return price;
		}
		return -1;
	}

	/** Priced lots in the open chest; the price lines don't change often, so it's rescanned a few times a second. */
	private List<Lot> scan(AbstractContainerScreen<?> screen) {
		long now = System.currentTimeMillis();
		if (screen == scanned && now - lastScan < 200) return lots;
		scanned = screen;
		lastScan = now;
		List<Lot> found = new ArrayList<>();
		for (var slot : screen.getMenu().slots) {
			if (slot.container instanceof Inventory || !slot.hasItem()) continue;
			double price = priceOf(slot.getItem());
			if (price > 0) found.add(new Lot(slot, price));
		}
		lots = found;
		return found;
	}

	/** Where the panel with the totals stands beside this window; null when there is none. */
	public ScreenRectangle summaryBeside(AbstractContainerScreen<?> screen) {
		return isEnabled() && summary.get() && screen == scanned && !lots.isEmpty() ? summaryArea : null;
	}

	/** A panel beside the chest with its totals, and an outline on the cheapest lot of each kind of item. */
	private void drawSummary(GuiGraphics g, AbstractContainerScreen<?> screen) {
		if (!isEnabled() || !summary.get()) return;
		List<Lot> found = scan(screen);
		if (found.isEmpty()) return;
		Draw.pixelScale = (float) mc.getWindow().getGuiScale();
		Draw.fade = 1;
		var pos = (AbstractContainerScreenAccessor) screen;
		int left = pos.aether$left(), top = pos.aether$top();

		double sum = 0;
		int items = 0;
		Map<net.minecraft.world.item.Item, List<Lot>> byItem = new HashMap<>();
		for (Lot lot : found) {
			sum += lot.price;
			items += lot.slot.getItem().getCount();
			byItem.computeIfAbsent(lot.slot.getItem().getItem(), k -> new ArrayList<>()).add(lot);
		}
		for (List<Lot> same : byItem.values()) {
			if (same.size() < 2) continue;
			Lot best = same.get(0);
			for (Lot lot : same) if (lot.price / lot.slot.getItem().getCount() < best.price / best.slot.getItem().getCount()) best = lot;
			int x = left + best.slot.x, y = top + best.slot.y;
			Draw.outline(g, x - 1, y - 1, x + 17, y + 17, 2, 0xFF5FE0B8);
		}

		List<String> rows = new ArrayList<>();
		rows.add(L.tr("aether.item_tips.lots", "Lots: %s", found.size() + " / " + items));
		rows.add(L.tr("aether.item_tips.total", "Total: %s", format(sum)));
		if (byItem.size() == 1) rows.add(L.tr("aether.item_tips.average", "Average each: %s", format(sum / items)));
		if (fee.get() > 0) rows.add(L.tr("aether.item_tips.after_fee", "After the fee: %s", format(sum * (1 - fee.get() / 100))));
		int width = 0;
		for (String row : rows) width = Math.max(width, Draw.width(row));
		int x1 = left + pos.aether$width() + 6, y1 = top, x2 = x1 + width + 12;
		// no room on the right: the left side of the chest
		if (x2 > screen.width - 2) {
			x1 = left - width - 18;
			x2 = x1 + width + 12;
		}
		summaryArea = new ScreenRectangle(x1, y1, x2 - x1, rows.size() * 11 + 8);
		var t = ConfigManager.THEME;
		Draw.panel(g, x1, y1, x2, y1 + rows.size() * 11 + 8, 4, Draw.withAlpha(t.bg(), 0xE8), t.border());
		for (int i = 0; i < rows.size(); i++) Draw.text(g, rows.get(i), x1 + 6, y1 + 5 + i * 11, t.text());
	}

	/** "1 000 000", "1,000,000", "1.5" with an optional "к"/"кк"/"млн"-like suffix. */
	static double parsePrice(String digits, String suffix) {
		String s = digits.replaceAll("[ \\u00a0']", "");
		int dots = s.length() - s.replace(".", "").length(), commas = s.length() - s.replace(",", "").length();
		if (dots > 0 && commas > 0) {
			// both: the last one is the decimal point
			char decimal = s.lastIndexOf('.') > s.lastIndexOf(',') ? '.' : ',';
			s = s.replace(decimal == '.' ? "," : ".", "").replace(decimal, '.');
		} else if (dots + commas > 1) {
			s = s.replace(".", "").replace(",", "");
		} else if (dots + commas == 1) {
			int at = Math.max(s.indexOf('.'), s.indexOf(','));
			// one separator with three digits after it groups thousands, unless a suffix makes it "1.500к"
			boolean thousands = s.length() - at - 1 == 3 && suffix == null;
			s = thousands ? s.replace(".", "").replace(",", "") : s.replace(',', '.');
		}
		double value;
		try {
			value = Double.parseDouble(s);
		} catch (NumberFormatException e) {
			return -1;
		}
		if (suffix == null) return value;
		return value * switch (suffix) {
			case "к", "k" -> 1e3;
			case "млрд", "b" -> 1e9;
			default -> 1e6;
		};
	}

	static String format(double value) {
		if (value >= 1000) return String.format(Locale.ROOT, "%,.0f", value).replace(',', ' ');
		String s = String.format(Locale.ROOT, value >= 10 ? "%.1f" : "%.2f", value);
		return s.contains(".") ? s.replaceAll("\\.?0+$", "") : s;
	}
}
