package dev.aether.modules;

import dev.aether.config.ConfigManager;
import dev.aether.mixin.AbstractContainerScreenAccessor;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.prices.Goods;
import dev.aether.prices.Lot;
import dev.aether.prices.PriceLine;
import dev.aether.prices.Prices;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.ui.ContainerTooltip;
import dev.aether.ui.Draw;
import dev.aether.ui.ItemCard;
import dev.aether.ui.ItemEditorScreen;
import dev.aether.ui.L;
import dev.aether.ui.Quads;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import org.joml.Matrix3x2f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Extras in item tooltips: what's inside a shulker box, and on auctions and in shops the price per item and the usual one. */
public class ItemTips extends Module {
	private static final int CHEAP = 0xFF7CC9AE, DEAR = 0xFFDDB982;

	private final BoolSetting cards = bool("cards", "Cards", false);
	private final BoolSetting onBody = bool("on_body", "On the body", true).visibleWhen(cards::get);
	private final BoolSetting preview = bool("preview", "Shulker box contents", true);
	private final BoolSetting onlyShift = bool("only_shift", "Only while holding Shift", false).visibleWhen(preview::get);
	private final BoolSetting unitPrice = bool("unit_price", "Price per item", true);
	private final BoolSetting usualPrice = bool("usual_price", "Usual price", true);
	private final NumberSetting fee = number("fee", "Auction fee", 0, 0, 50, 0.5, "%");
	private final BoolSetting summary = bool("summary", "Chest summary and cheapest lots", true);

	private final Prices prices = new Prices();
	private ClientLevel level;

	/** The lines for a stack's tooltip and where they go, for as long as nothing they depend on changes. */
	private record Note(int count, int lines, int revision, int at, List<Component> added) {
		boolean fits(ItemStack stack, List<Component> tooltip, int prices) {
			return count == stack.getCount() && lines == tooltip.size() && revision == prices;
		}
	}

	private static final int KEPT_NOTES = 64;
	private final Map<ItemStack, Note> notes = new IdentityHashMap<>();
	private Screen shown;

	/** The open chest, what lies in its slots, and what is said about it. */
	private AbstractContainerScreen<?> chest;
	private boolean remembered;
	private ItemStack[] seen = new ItemStack[0];
	private int[] seenCounts = new int[0];
	private Lot[] lots = new Lot[0];
	private int pricesSeen;
	private final List<String> rows = new ArrayList<>();
	private int rowsWidth;
	private final List<Slot> cheap = new ArrayList<>();
	/** The panel and the edges, put together once; they go out again on every frame until something moves. */
	private Quads plate;
	private final Matrix3x2f platePose = new Matrix3x2f();
	private int plateScreen, rowsLeft;
	private float plateScale;

	public ItemTips() {
		super("item_tips", "Item Tooltips", "Shulker contents and price per item", Category.PLAYER, "package");
		enabledByDefault = true;
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
			if (client.getCurrentServer() != null && !client.isLocalServer()) prices.enter(client.getCurrentServer().ip, client.level);
		});
		// no event tells of every way out: a connection can also end while a proxy moves the player to another server
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (client.player != null) return;
			prices.leave();
			// an open chest holds on to the whole world, and modules don't tick until the next one
			level = null;
			shown = null;
			ItemCard.forget();
			if (chest != null || !notes.isEmpty()) forget();
		});
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> prices.leave());
		ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(new SimpleSynchronousResourceReloadListener() {
			@Override
			public Identifier getFabricId() {
				return Identifier.fromNamespaceAndPath("aether", "item_card");
			}

			@Override
			public void onResourceManagerReload(ResourceManager manager) {
				ItemCard.forget();
			}
		});
	}

	@Override
	public void onTick() {
		if (mc.level != level) {
			level = mc.level;
			prices.visit(level);
		}
		if (mc.screen != shown) {
			shown = mc.screen;
			forget();
		}
		if (usualPrice.get()) prices.tick();
		if (!usualPrice.get() && !summary.get()) return;
		if (shown instanceof AbstractContainerScreen<?> screen && !(screen instanceof InventoryScreen) && !(screen instanceof CreativeModeInventoryScreen)) look(screen);
	}

	@Override
	public void onDisable() {
		shown = null;
		forget();
	}

	private void forget() {
		notes.clear();
		chest = null;
		seen = new ItemStack[0];
		clearSummary();
		ItemCard.forget();
	}

	private void clearSummary() {
		rows.clear();
		cheap.clear();
		plate = null;
	}

	public boolean showsCards() {
		return isEnabled() && cards.get();
	}

	/** Whether a card of a piece of armour shows it on the player. */
	public boolean showsOnBody() {
		return onBody.get();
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

	/** Adds the price per item under a stack's price line, if it has one, and what such a thing usually costs. */
	public void addPrices(ItemStack stack, List<Component> lines) {
		// the creative search reads every item's tooltip on a thread of its own
		if (!isEnabled() || !mc.isSameThread()) return;
		// the editor changes the very stack it shows
		Note note = mc.screen instanceof ItemEditorScreen ? null : notes.get(stack);
		if (note == null || !note.fits(stack, lines, prices.revision())) {
			note = write(stack, lines);
			if (notes.size() >= KEPT_NOTES) notes.clear();
			notes.put(stack, note);
		}
		lines.addAll(note.at, note.added);
	}

	private Note write(ItemStack stack, List<Component> lines) {
		int at = lines.size();
		List<Component> added = new ArrayList<>();
		for (int i = 0; i < lines.size(); i++) {
			PriceLine price = PriceLine.read(lines.get(i));
			if (price == null) continue;
			at = i + 1;
			if (price.pieces() == 1) continue;
			addUnitPrice(stack, price, added);
			break;
		}
		if (usualPrice.get()) addUsualPrice(stack, added);
		return new Note(stack.getCount(), lines.size(), prices.revision(), at, List.copyOf(added));
	}

	private void addUnitPrice(ItemStack stack, PriceLine price, List<Component> added) {
		double each = price.each(stack);
		if (unitPrice.get() && each != price.amount()) added.add(gray(L.tr("aether.item_tips.unit", "Per item: %s", PriceLine.format(each))));
		double share = 1 - fee.get() / 100;
		if (share == 1) return;
		added.add(gray(L.tr("aether.item_tips.after_fee", "After the fee: %s", PriceLine.format(price.amount() * share))));
		added.add(gray(L.tr("aether.item_tips.break_even", "Profit if resold above: %s", PriceLine.format(price.amount() / share))));
	}

	private void addUsualPrice(ItemStack stack, List<Component> added) {
		if (!prices.ready()) return;
		String goods = Goods.of(stack);
		if (goods == null) return;
		Lot lot = Lot.of(stack);
		if (lot == null) {
			prices.currenciesOf(goods).stream().limit(2).forEach(currency -> added.add(usually(prices.usual(goods, currency), currency, stack.getCount())));
			return;
		}
		double usual = prices.usual(goods, lot.currency());
		if (usual == 0) return;
		MutableComponent line = usually(usual, lot.currency(), stack.getCount());
		double off = lot.unit() / usual - 1;
		if (lot.goods() != null && off < -0.1) {
			line.append(" · ").append(Component.literal(L.tr("aether.item_tips.cheaper", "%s%% cheaper", Math.min(99, Math.round(-off * 100)))).withColor(CHEAP & 0xFFFFFF));
		} else if (lot.goods() != null && off > 0.1) {
			line.append(" · ").append(Component.literal(L.tr("aether.item_tips.dearer", "%s%% pricier", Math.min(999, Math.round(off * 100)))).withColor(DEAR & 0xFFFFFF));
		}
		added.add(line);
	}

	private MutableComponent usually(double unit, String currency, int count) {
		String line = L.tr("aether.item_tips.usually", "Usually %s each", prices.format(unit, currency));
		return gray(count > 1 ? line + " · " + prices.format(unit * count, currency) : line);
	}

	private static MutableComponent gray(String text) {
		return Component.literal(text).withStyle(ChatFormatting.GRAY);
	}

	/** Reads what is new in the chest: the game puts another stack into a slot or changes its count, and nothing else matters here. */
	private void look(AbstractContainerScreen<?> screen) {
		List<Slot> slots = screen.getMenu().slots;
		boolean remember = usualPrice.get() && prices.ready();
		if (screen != chest || slots.size() != seen.length || remember != remembered) {
			chest = screen;
			remembered = remember;
			seen = new ItemStack[slots.size()];
			seenCounts = new int[slots.size()];
			lots = new Lot[slots.size()];
			clearSummary();
		}
		boolean changed = false;
		for (int i = 0; i < seen.length; i++) {
			Slot slot = slots.get(i);
			if (slot.container instanceof Inventory) continue;
			ItemStack stack = slot.getItem();
			if (stack == seen[i] && stack.getCount() == seenCounts[i]) continue;
			seen[i] = stack;
			seenCounts[i] = stack.getCount();
			Lot lot = Lot.of(stack);
			changed |= lot != null || lots[i] != null;
			lots[i] = lot;
			if (lot != null && remember) prices.remember(lot);
		}
		if (!summary.get() || !changed && pricesSeen == prices.revision()) return;
		pricesSeen = prices.revision();
		sumUp(slots);
	}

	/** The totals beside the chest, and which lots get an edge: the cheapest of each item, and those far below the usual price. */
	private void sumUp(List<Slot> slots) {
		clearSummary();
		double sum = 0;
		int items = 0, found = 0;
		Set<Item> summed = new HashSet<>();
		Set<String> currencies = new HashSet<>();
		// coins and rubies can't be compared
		record Kind(Item item, String currency) {
		}
		record Best(int slot, boolean only) {
		}
		Map<Kind, Best> byKind = new HashMap<>();
		for (int i = 0; i < lots.length; i++) {
			Lot lot = lots[i];
			if (lot == null) continue;
			if (remembered && lot.goods() != null && lot.unit() <= prices.usual(lot.goods(), lot.currency()) * 0.8) cheap.add(slots.get(i));
			if (lot.asked()) {
				Kind kind = new Kind(seen[i].getItem(), lot.currency());
				Best best = byKind.get(kind);
				if (best == null) byKind.put(kind, new Best(i, true));
				else byKind.put(kind, new Best(lot.unit() < lots[best.slot].unit() ? i : best.slot, false));
			}
			if (lot.total() == 0) continue;
			found++;
			sum += lot.total();
			items += seenCounts[i];
			summed.add(seen[i].getItem());
			currencies.add(lot.currency());
		}
		for (Best best : byKind.values()) if (!best.only && !cheap.contains(slots.get(best.slot))) cheap.add(slots.get(best.slot));
		if (found == 0) return;

		rows.add(L.tr("aether.item_tips.lots", "Lots: %s", found + " / " + items));
		if (currencies.size() == 1) {
			rows.add(L.tr("aether.item_tips.total", "Total: %s", PriceLine.format(sum)));
			if (summed.size() == 1) rows.add(L.tr("aether.item_tips.average", "Average each: %s", PriceLine.format(sum / items)));
			if (fee.get() > 0) rows.add(L.tr("aether.item_tips.after_fee", "After the fee: %s", PriceLine.format(sum * (1 - fee.get() / 100))));
		}
		rowsWidth = 0;
		for (String row : rows) rowsWidth = Math.max(rowsWidth, Draw.width(row));
	}

	/**
	 * A panel beside the chest with its totals, and an outline on the lots that are worth a look. Called with the slots
	 * drawn and the origin at the window's corner.
	 */
	public void drawSummary(GuiGraphics g, AbstractContainerScreen<?> screen) {
		if (screen != chest || rows.isEmpty() && cheap.isEmpty()) return;
		Draw.pixelScale = (float) mc.getWindow().getGuiScale();
		Draw.fade = 1;
		var window = (AbstractContainerScreenAccessor) screen;
		// the whole pose and not just the corner: other mods move the window while it opens
		if (Draw.usable(plate) && g.pose().equals(platePose, 0) && screen.width == plateScreen && Draw.pixelScale == plateScale) plate.submit(g);
		else {
			platePose.set(g.pose());
			plateScreen = screen.width;
			plateScale = Draw.pixelScale;
			putTogether(g, window.aether$left(), window.aether$width(), screen.width);
		}
		int color = ConfigManager.THEME.text();
		for (int i = 0; i < rows.size(); i++) Draw.text(g, rows.get(i), rowsLeft, 5 + i * 11, color);
	}

	/** Where the panel stands beside this window, on the screen; null when there is none. */
	public ScreenRectangle summaryBeside(AbstractContainerScreen<?> screen) {
		if (screen != chest || rows.isEmpty()) return null;
		var window = (AbstractContainerScreenAccessor) screen;
		int left = window.aether$left();
		return new ScreenRectangle(left + panelLeft(left, window.aether$width(), screen.width), window.aether$top(), rowsWidth + 12, panelHeight());
	}

	/** From the window's left edge. */
	private int panelLeft(int left, int window, int screen) {
		int width = rowsWidth + 12, x = window + 6;
		// no room on the right: the left side of the chest, over its edge when it is narrow there too
		return left + x + width > screen - 2 ? Math.max(2 - left, -6 - width) : x;
	}

	private int panelHeight() {
		return rows.size() * 11 + 8;
	}

	private void putTogether(GuiGraphics g, int left, int window, int screen) {
		int x = panelLeft(left, window, screen);
		rowsLeft = x + 6;
		var t = ConfigManager.THEME;
		plate = Draw.begin(g, 16 + cheap.size() * 8);
		for (Slot slot : cheap) Draw.slotMark(g, slot.x, slot.y, CHEAP, false);
		if (!rows.isEmpty()) Draw.panel(g, x, 0, x + rowsWidth + 12, panelHeight(), 4, Draw.withAlpha(t.bg(), 0xE8), t.border());
		Draw.end(g);
	}
}
