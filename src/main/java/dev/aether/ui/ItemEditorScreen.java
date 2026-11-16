package dev.aether.ui;

import dev.aether.config.ConfigManager;
import dev.aether.config.Theme;
import dev.aether.util.Chat;
import dev.aether.util.ColorText;
import dev.aether.util.ItemCollection;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.Unit;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.component.Consumables;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import com.mojang.brigadier.StringReader;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.commands.arguments.item.ItemInput;
import net.minecraft.commands.arguments.item.ItemParser;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.server.network.Filterable;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.FireworkExplosion;
import net.minecraft.world.item.component.Fireworks;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.Tool;
import net.minecraft.world.item.component.UseCooldown;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.item.equipment.trim.ArmorTrim;
import net.minecraft.world.item.equipment.trim.TrimMaterial;
import net.minecraft.world.item.equipment.trim.TrimPattern;
import net.minecraft.world.level.block.entity.BannerPattern;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntPredicate;
import java.util.function.Supplier;

/**
 * The Item Editor: everything about the item in your hand, section by section on the left, the section's contents in
 * the middle, and on the right the item as it will look, changing with every edit. Anyone can look and copy the
 * /give command; putting the edited item in your hand needs creative mode, where the game lets a client do that.
 */
public class ItemEditorScreen extends Screen {
	private enum Section {
		GENERAL("tag", "General"), ENCHANTS("sparkles", "Enchantments"), ATTRIBUTES("sliders-horizontal", "Attributes"), POTIONS("hourglass", "Potions & food"),
		LOOK("palette", "Look"), SPECIAL("star", "Special"), BEHAVIOR("zap", "Behaviour"), DATA("layers", "Data"), COLLECTION("folder", "Collection");

		final String icon, title;

		Section(String icon, String title) {
			this.icon = icon;
			this.title = title;
		}
	}

	/** One line of a list to pick from. */
	private record Pick(String name, String id, boolean dim, Runnable choose) {
	}

	private static final float TEXT = 0.86f;
	private static final IntPredicate ANY = c -> c >= 32 && c != 127;
	private static final IntPredicate NUM = c -> c >= '0' && c <= '9' || c == '-' || c == '.' || c == ',';
	private static final IntPredicate ID = c -> c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_' || c == ':' || c == '/' || c == '.' || c == '-';
	private static final IntPredicate HEX = c -> c == '#' || Character.digit(c, 16) >= 0;

	/** The six places an item can be edited in, as slots of the inventory window: hand, other hand, armour. */
	private static final int[] SOURCES = {-1, 45, 5, 6, 7, 8};
	private static final String[] SOURCE_NAMES = {"Hand", "Other hand", "Helmet", "Chestplate", "Leggings", "Boots"};

	private ItemStack original;
	/** The slot of the inventory window the item came from and goes back to. */
	private int slot;
	private final int handSlot;
	private final LivingEntity target;
	private final HitList hits = new HitList();
	private final Widgets w = new Widgets(hits);
	private final Deque<ItemStack> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
	private final Map<String, TextField> fields = new HashMap<>();
	private final Map<String, Consumer<String>> setters = new HashMap<>();
	private final TextField search = new TextField(40, ANY, s -> pickScroll = 0);
	/** Attribute lines shown as "exactly this much" rather than as what is added. */
	private final Set<Identifier> exact = new HashSet<>();
	private final Set<String> originalLines = new HashSet<>();
	private final List<ItemCollection.Saved> saved;
	private String folder = "", folderShown = null, collectionSearch = "", rawAdd = "";
	private String editingRaw;

	private ItemStack work;
	private Section section = Section.GENERAL;
	private String pickerTitle;
	private Supplier<List<Pick>> picker;
	/** The name or description line last typed in: where the colour buttons put their codes. */
	private String lastText = "name";
	private String gradientFrom = "#b36bff", gradientTo = "#5fe0e6";
	private String notice = "";
	private long noticeAt;
	private double scroll, pickScroll;
	private int maxScroll;
	private float scale = 1;
	// where the middle column is being drawn
	private int cx1, cx2, cy;

	public ItemEditorScreen(int slot, LivingEntity target) {
		super(Component.literal("Item editor"));
		this.handSlot = slot;
		this.target = target;
		this.saved = ItemCollection.load(registries());
		take(slot);
	}

	/** Starts editing the item in a slot of the inventory window. */
	private void take(int slot) {
		this.slot = slot;
		ItemStack stack = net.minecraft.client.Minecraft.getInstance().player.inventoryMenu.getSlot(slot).getItem();
		original = stack.copy();
		work = stack.copy();
		undo.clear();
		redo.clear();
		exact.clear();
		originalLines.clear();
		for (Component line : lines(original)) originalLines.add(line.getString());
		unfocus();
	}

	private static Theme t() {
		return ConfigManager.THEME;
	}

	private static HolderLookup.Provider registries() {
		return net.minecraft.client.Minecraft.getInstance().level.registryAccess();
	}

	private static List<Component> lines(ItemStack stack) {
		var mc = net.minecraft.client.Minecraft.getInstance();
		return stack.getTooltipLines(Item.TooltipContext.of(mc.level), mc.player, TooltipFlag.NORMAL);
	}

	private static String number(double v) {
		return ItemAttributeModifiers.ATTRIBUTE_MODIFIER_FORMAT.format(v);
	}

	private static double parse(String s) {
		try {
			return Double.parseDouble(s.trim().replace(',', '.'));
		} catch (NumberFormatException e) {
			return Double.NaN;
		}
	}

	/** {@code #rrggbb} as a number, -1 when it isn't one. */
	private static int color(String s) {
		String h = s.trim().startsWith("#") ? s.trim().substring(1) : s.trim();
		if (h.length() != 6) return -1;
		try {
			return Integer.parseInt(h, 16);
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	private void say(String text) {
		notice = text;
		noticeAt = System.currentTimeMillis();
	}

	// ------------------------------------------------------------------ changes

	private void remember() {
		undo.push(work.copy());
		if (undo.size() > 100) undo.removeLast();
		redo.clear();
	}

	/** A change made by a click: remembered, so it can be taken back. */
	private void edit(Runnable change) {
		remember();
		change.run();
	}

	private void unfocus() {
		search.focused = false;
		for (TextField f : fields.values()) f.focused = false;
	}

	private void stepBack() {
		if (undo.isEmpty()) return;
		unfocus();
		redo.push(work.copy());
		work = undo.pop();
	}

	private void stepForward() {
		if (redo.isEmpty()) return;
		unfocus();
		undo.push(work.copy());
		work = redo.pop();
	}

	private boolean canApply() {
		return minecraft.player != null && minecraft.player.hasInfiniteMaterials();
	}

	private void apply() {
		if (!canApply()) return;
		ItemStack stack = work.copy();
		minecraft.player.inventoryMenu.getSlot(slot).setByPlayer(stack);
		// the same request the creative inventory makes when you put an item in a slot
		minecraft.gameMode.handleCreativeModeItemAdd(stack, slot);
		Chat.info(L.tr("aether.item_editor.applied", "Item changed: %s", stack.getHoverName().getString()));
		onClose();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
		if (t().blur) renderBlurredBackground(g);
		g.fillGradient(0, 0, width, height, 0xAA050510, 0xDD050510);
	}

	// ------------------------------------------------------------------ small parts

	private void caption(GuiGraphics g, String text) {
		Draw.label(g, text, cx1, cy + 2, t().textMuted());
		cy += 13;
	}

	private void note(GuiGraphics g, String text) {
		cy += Draw.wrapped(g, text, cx1, cy, cx2 - cx1, 0.74f, t().textDim()) * 8 + 4;
	}

	/** A text box tied to a value: it shows the value unless you're typing in it, and every keystroke goes to {@code set}. */
	private void box(GuiGraphics g, String id, int x, int y, int width, String current, String hint, IntPredicate allowed, int max, Consumer<String> set) {
		setters.put(id, set);
		TextField f = fields.computeIfAbsent(id, k -> new TextField(max, allowed, s -> setters.get(k).accept(s)));
		if (!f.focused) f.value = current;
		Draw.panel(g, x, y, x + width, y + 18, t().radius, t().card(), f.focused ? t().accent() : t().border());
		f.render(g, x + 5, y + 5, width - 8, hint, t().text(), t().textMuted(), t().accent(), TEXT);
		hits.add(x, y, x + width, y + 18, (mx, my, b) -> {
			remember();
			f.focused = true;
			if (id.equals("name") || id.startsWith("lore")) lastText = id;
		});
	}

	private void chip(GuiGraphics g, int x, int y, int width, String text, Runnable onClick, Runnable onRightClick) {
		boolean hover = hits.hovered(x, y, x + width, y + 18);
		Draw.panel(g, x, y, x + width, y + 18, t().radius, hover ? t().border() : t().card(), t().border());
		Draw.textCenterScaled(g, Draw.ellipsize(text, width - 6, TEXT), x + width / 2f, y + 5.5f, TEXT, t().text());
		hits.add(x, y, x + width, y + 18, (mx, my, b) -> edit(b == 1 && onRightClick != null ? onRightClick : onClick));
	}

	private void iconButton(GuiGraphics g, String icon, int x, int y, boolean danger, Runnable onClick) {
		boolean hover = hits.hovered(x, y + 1, x + 16, y + 17);
		Draw.icon(g, icon, x + 3, y + 4, 10, hover ? (danger ? 0xFFFF7A7A : t().text()) : t().textDim());
		hits.add(x, y + 1, x + 16, y + 17, (mx, my, b) -> onClick.run());
	}

	/** A line with a name on the left and a switch on the right. */
	private void switchRow(GuiGraphics g, String id, String text, boolean on, Runnable flip) {
		Draw.scaled(g, Draw.ellipsize(text, cx2 - cx1 - 36, TEXT), cx1, cy + 5.5f, TEXT, t().text(), false);
		w.toggle(g, cx2 - 24, cy + 3, "ed:" + id, on, () -> edit(flip));
		cy += 22;
	}

	/** A line with a name on the left and a text box on the right. */
	private void boxRow(GuiGraphics g, String id, String text, int boxWidth, String current, String hint, IntPredicate allowed, int max, Consumer<String> set) {
		Draw.scaled(g, Draw.ellipsize(text, cx2 - cx1 - boxWidth - 8, TEXT), cx1, cy + 5.5f, TEXT, t().text(), false);
		box(g, id, cx2 - boxWidth, cy, boxWidth, current, hint, allowed, max, set);
		cy += 22;
	}

	private static <E extends Enum<E>> E cycle(E value, E[] all, int by) {
		return all[Math.floorMod(value.ordinal() + by, all.length)];
	}

	private void open(String title, Supplier<List<Pick>> list) {
		pickerTitle = title;
		picker = list;
		search.value = "";
		search.focused = true;
		pickScroll = 0;
	}

	// ------------------------------------------------------------------ frame

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
		super.render(g, mouseX, mouseY, delta);
		scale = AetherScreen.menuScale(width, height);
		int vw = (int) (width / scale), vh = (int) (height / scale);
		w.beginFrame();
		hits.begin(mouseX / scale, mouseY / scale);
		Draw.pixelScale = (float) minecraft.getWindow().getGuiScale() * scale;
		g.pose().pushMatrix();
		g.pose().scale(scale, scale);

		int pw = Math.min(vw - 16, 700), ph = Math.min(vh - 16, 370);
		int x1 = (vw - pw) / 2, y1 = (vh - ph) / 2, x2 = x1 + pw, y2 = y1 + ph;
		Draw.panel(g, x1, y1, x2, y2, t().radius + 3, t().bg(), t().border());
		Draw.label(g, L.ui("ed.title", "Item editor"), x1 + 16, y1 + 12, t().accent());
		boolean closeHover = hits.hovered(x2 - 24, y1 + 8, x2 - 8, y1 + 24);
		Draw.icon(g, "x", x2 - 22, y1 + 11, 11, closeHover ? t().text() : t().textDim());
		hits.add(x2 - 26, y1 + 6, x2 - 6, y1 + 26, (mx, my, b) -> onClose());
		if (System.currentTimeMillis() - noticeAt < 2500) Draw.textRightScaled(g, notice, x2 - 34, y1 + 12, 0.8f, t().textDim());

		int top = y1 + 30, bottom = y2 - 14;
		boolean preview = pw >= 470;
		int railX2 = x1 + 16 + 104, prevX1 = preview ? x2 - 16 - 160 : x2 - 16;
		drawRail(g, x1 + 12, top, railX2, bottom);
		g.fill(railX2 + 6, top, railX2 + 7, bottom, t().border());
		if (preview) {
			g.fill(prevX1 - 7, top, prevX1 - 6, bottom, t().border());
			drawPreview(g, prevX1, top, x2 - 16, bottom);
		}
		cx1 = railX2 + 16;
		cx2 = prevX1 - (preview ? 16 : 0);
		if (picker != null) drawPicker(g, top, bottom);
		else drawSection(g, top, bottom, preview);
		g.pose().popMatrix();
		hits.end();
	}

	private void drawRail(GuiGraphics g, int x1, int y1, int x2, int y2) {
		int y = y1;
		for (Section s : Section.values()) {
			if (s == Section.COLLECTION) {
				y += 4;
				g.fill(x1 + 4, y, x2 - 4, y + 1, t().border());
				y += 6;
			}
			boolean on = s == section, hover = hits.hovered(x1, y, x2, y + 20);
			if (on) Draw.selection(g, x1, y, x2, y + 20, t().radius, t().card(), 1f);
			else if (hover) Draw.round(g, x1, y, x2, y + 20, t().radius, t().card());
			Draw.icon(g, s.icon, x1 + 7, y + 5, 10, on ? t().text() : t().textDim());
			Draw.scaled(g, Draw.ellipsize(L.ui("ed.section_" + s.name().toLowerCase(Locale.ROOT), s.title), x2 - x1 - 26, TEXT), x1 + 23, y + 6.5f, TEXT, on ? t().text() : t().textDim(), false);
			hits.add(x1, y, x2, y + 20, (mx, my, b) -> {
				unfocus();
				section = s;
				picker = null;
				scroll = 0;
			});
			y += 22;
		}
		// take back, redo
		int by = y2 - 20, half = (x2 - x1 - 4) / 2;
		w.button(g, x1, by, half, 20, L.ui("ed.undo", "Undo"), false, this::stepBack);
		w.button(g, x1 + half + 4, by, x2 - x1 - half - 4, 20, L.ui("ed.redo", "Redo"), false, this::stepForward);
	}

	private void drawPreview(GuiGraphics g, int x1, int y1, int x2, int y2) {
		// which item: the hand, the other hand, or a piece of armour
		int sx = x1 + (x2 - x1 - SOURCES.length * 20 + 2) / 2;
		for (int i = 0; i < SOURCES.length; i++) {
			int id = SOURCES[i] < 0 ? handSlot : SOURCES[i], bx = sx + i * 20;
			ItemStack there = minecraft.player.inventoryMenu.getSlot(id).getItem();
			boolean on = id == slot, hover = hits.hovered(bx, y1, bx + 18, y1 + 18);
			Draw.panel(g, bx, y1, bx + 18, y1 + 18, 3, on ? t().accent(0x50) : hover ? t().border() : t().card(), on ? t().accent() : t().border());
			g.renderItem(on ? work : there, bx + 1, y1 + 1);
			if (hover) g.setTooltipForNextFrame(Draw.font(), Draw.c(L.ui("ed.source_" + i, SOURCE_NAMES[i])), (int) (hits.mouseX * scale), (int) (hits.mouseY * scale));
			if (!there.isEmpty() && !on) hits.add(bx, y1, bx + 18, y1 + 18, (mx, my, b) -> take(id));
		}
		int ty = y1 + 24, tb = y2 - 70;
		Draw.panel(g, x1, ty, x2, tb, t().radius, 0xF0100010, t().border());
		g.enableScissor(x1 + 1, ty + 1, x2 - 1, tb - 1);
		List<Component> lines = lines(work);
		float ls = 0.8f;
		for (int i = 0; i < lines.size(); i++) {
			float ly = ty + 6 + i * 10 * ls;
			if (ly > tb) break;
			// a line the item didn't have before
			if (!originalLines.contains(lines.get(i).getString())) g.fill(x1 + 2, (int) ly - 1, x1 + 4, (int) (ly + 8 * ls), t().accent());
			g.pose().pushMatrix();
			g.pose().translate(x1 + 7, ly);
			g.pose().scale(ls, ls);
			g.drawString(Draw.font(), lines.get(i), 0, 0, 0xFFFFFFFF, true);
			g.pose().popMatrix();
		}
		g.disableScissor();

		int by = y2 - 64;
		w.button(g, x1, by, x2 - x1, 20, L.ui("ed.save", "Save to collection"), false, () -> {
			saved.add(new ItemCollection.Saved(work.copy(), folder.trim()));
			ItemCollection.save(saved, registries());
			say(L.ui("ed.saved", "Saved to the collection"));
		});
		by += 24;
		if (canApply()) {
			w.button(g, x1, by, x2 - x1, 20, L.ui("ed.apply", "Apply"), true, this::apply);
		} else {
			Draw.panel(g, x1, by, x2, by + 20, t().radius, t().card(), t().border());
			Draw.textCenterScaled(g, L.ui("ed.apply", "Apply"), (x1 + x2) / 2f, by + 6.5f, 0.9f, t().textMuted());
			Draw.wrapped(g, L.ui("ed.creative_only", "Changing the item needs creative mode. The /give command can still be copied in Data."), x1, by + 24, x2 - x1, 0.68f, t().textDim());
		}
	}

	private void drawSection(GuiGraphics g, int top, int bottom, boolean preview) {
		Draw.title(g, L.ui("ed.section_" + section.name().toLowerCase(Locale.ROOT), section.title), cx1, top, 1.2f, t().text());
		int y1 = top + 20, y2 = bottom - (preview ? 0 : 24);
		g.enableScissor(cx1 - 2, y1, cx2 + 2, y2);
		hits.clip(cx1 - 2, y1, cx2 + 2, y2);
		cy = y1 - (int) scroll;
		switch (section) {
			case GENERAL -> general(g);
			case ENCHANTS -> enchants(g);
			case ATTRIBUTES -> attributes(g);
			case POTIONS -> potions(g);
			case LOOK -> look(g);
			case SPECIAL -> special(g);
			case BEHAVIOR -> behavior(g);
			case DATA -> data(g);
			case COLLECTION -> collection(g);
		}
		hits.unclip();
		g.disableScissor();
		maxScroll = Math.max(0, cy + (int) scroll - y1 - (y2 - y1) + 6);
		scroll = Mth.clamp(scroll, 0, maxScroll);
		hits.scroll(cx1 - 2, y1, cx2 + 2, y2, a -> scroll = Mth.clamp(scroll - a * 22, 0, maxScroll));
		// with no room for the preview column, its Apply sits under the section
		if (!preview && canApply()) w.button(g, cx2 - 100, bottom - 20, 100, 20, L.ui("ed.apply", "Apply"), true, this::apply);
	}

	private void drawPicker(GuiGraphics g, int top, int bottom) {
		Draw.title(g, pickerTitle, cx1, top, 1.2f, t().text());
		w.button(g, cx2 - 70, top - 4, 70, 18, L.ui("picker.cancel", "Cancel"), false, () -> picker = null);
		int y1 = top + 20;
		Draw.panel(g, cx1, y1, cx2, y1 + 18, t().radius, t().card(), search.focused ? t().accent() : t().border());
		Draw.icon(g, "search", cx1 + 6, y1 + 4, 10, t().textDim());
		search.render(g, cx1 + 20, y1 + 5, cx2 - cx1 - 26, L.ui("ed.search", "Search..."), t().text(), t().textMuted(), t().accent(), TEXT);
		hits.add(cx1, y1, cx2, y1 + 18, (mx, my, b) -> search.focused = true);
		y1 += 24;
		String q = search.value.trim().toLowerCase(Locale.ROOT);
		List<Pick> shown = new ArrayList<>();
		for (Pick p : picker.get()) if (q.isEmpty() || p.name.toLowerCase(Locale.ROOT).contains(q) || p.id.contains(q)) shown.add(p);
		int rowH = 18, max = Math.max(0, shown.size() * rowH - (bottom - y1));
		pickScroll = Mth.clamp(pickScroll, 0, max);
		g.enableScissor(cx1, y1, cx2, bottom);
		hits.clip(cx1, y1, cx2, bottom);
		for (int i = 0; i < shown.size(); i++) {
			Pick p = shown.get(i);
			int y = y1 + i * rowH - (int) pickScroll;
			if (y + rowH < y1 || y > bottom) continue;
			if (hits.hovered(cx1, y, cx2, y + rowH - 1)) Draw.round(g, cx1, y, cx2, y + rowH - 1, t().radius, t().accent(0x28));
			Draw.scaled(g, Draw.ellipsize(p.name, (cx2 - cx1) * 3 / 5, TEXT), cx1 + 6, y + 4.5f, TEXT, p.dim ? t().textDim() : t().text(), false);
			Draw.textRightScaled(g, Draw.ellipsize(p.id, (cx2 - cx1) * 2 / 5 - 10, 0.74f), cx2 - 6, y + 5.5f, 0.74f, t().textMuted());
			hits.add(cx1, y, cx2, y + rowH - 1, (mx, my, b) -> {
				edit(p.choose);
				picker = null;
			});
		}
		hits.unclip();
		g.disableScissor();
		if (shown.isEmpty()) Draw.textCenter(g, L.ui("picker.nothing", "Nothing found"), (cx1 + cx2) / 2, y1 + 20, t().textMuted());
		hits.scroll(cx1, y1, cx2, bottom, a -> pickScroll = Mth.clamp(pickScroll - a * rowH * 2, 0, max));
	}

	// ------------------------------------------------------------------ General

	private List<Component> lore() {
		return new ArrayList<>(work.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines());
	}

	private void setLore(List<Component> lines) {
		if (lines.isEmpty()) work.remove(DataComponents.LORE);
		else work.set(DataComponents.LORE, new ItemLore(lines));
	}

	private void setName(String codes) {
		if (codes.isEmpty()) work.remove(DataComponents.CUSTOM_NAME);
		else work.set(DataComponents.CUSTOM_NAME, ColorText.parse(codes));
	}

	/** Puts a code at the end of the name or description line being written. */
	private void code(String code) {
		TextField f = fields.get(lastText);
		Consumer<String> set = setters.get(lastText);
		if (f == null || set == null) return;
		remember();
		String value = (f.focused ? f.value : f.value) + code;
		f.value = value;
		set.accept(value);
	}

	private void general(GuiGraphics g) {
		Component custom = work.get(DataComponents.CUSTOM_NAME);
		caption(g, L.ui("ed.name", "Name"));
		box(g, "name", cx1, cy, cx2 - cx1, custom == null ? "" : ColorText.toCodes(custom), work.getItemName().getString(), ANY, 200, this::setName);
		cy += 22;

		// colours and styles for the line being written
		int sw = Math.min(12, (cx2 - cx1 - 6 * 16 - 4) / 16);
		for (int i = 0; i < 16; i++) {
			ChatFormatting f = ChatFormatting.getById(i);
			int x = cx1 + i * sw;
			boolean hover = hits.hovered(x, cy, x + sw - 1, cy + 12);
			Draw.round(g, x, cy, x + sw - 1, cy + 12, 3, 0xFF000000 | f.getColor());
			if (hover) Draw.outline(g, x, cy, x + sw - 1, cy + 12, 3, 0xFFFFFFFF);
			hits.add(x, cy, x + sw - 1, cy + 12, (mx, my, b) -> code("&" + f.getChar()));
		}
		String[][] styles = {{"B", "&l"}, {"I", "&o"}, {"U", "&n"}, {"S", "&m"}, {"?", "&k"}, {"R", "&r"}};
		for (int i = 0; i < styles.length; i++) {
			int x = cx2 - (styles.length - i) * 16;
			String[] st = styles[i];
			boolean hover = hits.hovered(x, cy, x + 14, cy + 12);
			Draw.round(g, x, cy, x + 14, cy + 12, 3, hover ? t().border() : t().card());
			Draw.textCenterScaled(g, st[0], x + 7, cy + 2.5f, TEXT, t().text());
			hits.add(x, cy, x + 14, cy + 12, (mx, my, b) -> code(st[1]));
		}
		cy += 18;
		// a gradient across the name
		Draw.scaled(g, L.ui("ed.gradient", "Gradient"), cx1, cy + 5.5f, TEXT, t().text(), false);
		int gx = cx2 - 60 - 4 - 58 - 4 - 58;
		box(g, "grad_a", gx, cy, 58, gradientFrom, "#rrggbb", HEX, 7, s -> gradientFrom = s);
		box(g, "grad_b", gx + 62, cy, 58, gradientTo, "#rrggbb", HEX, 7, s -> gradientTo = s);
		w.button(g, cx2 - 60, cy, 60, 18, L.ui("ed.gradient_apply", "Colour"), false, () -> {
			int a = color(gradientFrom), b = color(gradientTo);
			if (a < 0 || b < 0) {
				say(L.ui("ed.bad_color", "A colour looks like #b36bff"));
				return;
			}
			edit(() -> setName(ColorText.gradient(work.getHoverName().getString(), a, b)));
		});
		cy += 26;

		caption(g, L.ui("ed.lore", "Description"));
		List<Component> lore = lore();
		for (int i = 0; i < lore.size(); i++) {
			int index = i;
			box(g, "lore" + i, cx1, cy, cx2 - cx1 - 54, ColorText.toCodes(lore.get(i)), "", ANY, 200, s -> {
				List<Component> l = lore();
				if (index < l.size()) l.set(index, ColorText.parse(s));
				setLore(l);
			});
			iconButton(g, "chevron-up", cx2 - 52, cy, false, () -> {
				if (index > 0) edit(() -> {
					unfocus();
					List<Component> l = lore();
					l.add(index - 1, l.remove(index));
					setLore(l);
				});
			});
			iconButton(g, "chevron-down", cx2 - 35, cy, false, () -> {
				if (index < lore.size() - 1) edit(() -> {
					unfocus();
					List<Component> l = lore();
					l.add(index + 1, l.remove(index));
					setLore(l);
				});
			});
			iconButton(g, "trash-2", cx2 - 18, cy, true, () -> edit(() -> {
				unfocus();
				List<Component> l = lore();
				l.remove(index);
				setLore(l);
			}));
			cy += 22;
		}
		w.button(g, cx1, cy, 110, 18, L.ui("ed.lore_add", "Add a line"), false, () -> edit(() -> {
			List<Component> l = lore();
			l.add(ColorText.parse("&7"));
			setLore(l);
		}));
		cy += 28;

		caption(g, L.ui("ed.numbers", "Amount and durability"));
		boxRow(g, "count", L.ui("ed.count", "Amount"), 70, String.valueOf(work.getCount()), "1", NUM, 3, s -> {
			double v = parse(s);
			if (Double.isNaN(v)) return;
			int n = Mth.clamp((int) v, 1, 99);
			if (n > work.getMaxStackSize() && !work.has(DataComponents.MAX_DAMAGE)) work.set(DataComponents.MAX_STACK_SIZE, n);
			work.setCount(Math.min(n, work.getMaxStackSize()));
		});
		if (work.has(DataComponents.MAX_DAMAGE)) {
			boxRow(g, "damage", L.ui("ed.damage", "Wear (0 is new)"), 70, String.valueOf(work.getDamageValue()), "0", NUM, 7, s -> {
				double v = parse(s);
				if (!Double.isNaN(v)) work.setDamageValue(Mth.clamp((int) v, 0, work.getMaxDamage()));
			});
			boxRow(g, "max_damage", L.ui("ed.max_damage", "Durability"), 70, String.valueOf(work.getMaxDamage()), "", NUM, 7, s -> {
				double v = parse(s);
				if (!Double.isNaN(v) && v >= 1) work.set(DataComponents.MAX_DAMAGE, (int) v);
			});
		}
		switchRow(g, "unbreakable", L.ui("ed.unbreakable", "Unbreakable"), work.has(DataComponents.UNBREAKABLE), () -> {
			if (work.has(DataComponents.UNBREAKABLE)) work.remove(DataComponents.UNBREAKABLE);
			else work.set(DataComponents.UNBREAKABLE, Unit.INSTANCE);
		});
		Rarity rarity = work.getOrDefault(DataComponents.RARITY, Rarity.COMMON);
		Draw.scaled(g, L.ui("ed.rarity", "Rarity (name colour)"), cx1, cy + 5.5f, TEXT, t().text(), false);
		chip(g, cx2 - 100, cy, 100, L.ui("ed.rarity_" + rarity.getSerializedName(), rarity.getSerializedName()), () -> work.set(DataComponents.RARITY, cycle(rarity, Rarity.values(), 1)), () -> work.set(DataComponents.RARITY, cycle(rarity, Rarity.values(), -1)));
		cy += 22;
		boxRow(g, "item", L.ui("ed.item", "Item"), 150, BuiltInRegistries.ITEM.getKey(work.getItem()).toString().replace("minecraft:", ""), "", ID, 60, s -> {
			Identifier id = Identifier.tryParse(s.trim());
			if (id == null) return;
			BuiltInRegistries.ITEM.getOptional(id).filter(i -> i != Items.AIR).ifPresent(i -> work = work.transmuteCopy(i));
		});
	}

	// ------------------------------------------------------------------ Enchantments

	private DataComponentType<ItemEnchantments> enchantType() {
		return work.is(Items.ENCHANTED_BOOK) ? DataComponents.STORED_ENCHANTMENTS : DataComponents.ENCHANTMENTS;
	}

	private void setEnchant(Holder<Enchantment> e, int level) {
		ItemEnchantments.Mutable m = new ItemEnchantments.Mutable(work.getOrDefault(enchantType(), ItemEnchantments.EMPTY));
		m.set(e, Mth.clamp(level, 0, 255));
		work.set(enchantType(), m.toImmutable());
	}

	private List<Holder.Reference<Enchantment>> allEnchants() {
		return registries().lookupOrThrow(Registries.ENCHANTMENT).listElements().toList();
	}

	private static String enchantName(Holder<Enchantment> e) {
		return e.value().description().getString();
	}

	private void enchants(GuiGraphics g) {
		ItemEnchantments current = work.getOrDefault(enchantType(), ItemEnchantments.EMPTY);
		int third = (cx2 - cx1 - 8) / 3;
		w.button(g, cx1, cy, third, 18, L.ui("ed.add", "Add"), false, () -> open(L.ui("ed.pick_enchant", "Pick an enchantment"), () -> {
			List<Pick> list = new ArrayList<>();
			for (Holder.Reference<Enchantment> e : allEnchants()) {
				boolean fits = work.is(Items.ENCHANTED_BOOK) || e.value().canEnchant(work);
				list.add(new Pick(enchantName(e), e.key().identifier().getPath(), !fits, () -> setEnchant(e, e.value().getMaxLevel())));
			}
			list.sort(java.util.Comparator.comparing((Pick p) -> p.dim).thenComparing(p -> p.name));
			return list;
		}));
		w.button(g, cx1 + third + 4, cy, third, 18, L.ui("ed.ench_max", "All fitting, max"), false, () -> edit(() -> {
			for (Holder.Reference<Enchantment> e : allEnchants()) {
				if (e.is(net.minecraft.tags.EnchantmentTags.CURSE) || !e.value().canEnchant(work)) continue;
				setEnchant(e, e.value().getMaxLevel());
			}
		}));
		w.button(g, cx1 + 2 * (third + 4), cy, cx2 - cx1 - 2 * (third + 4), 18, L.ui("ed.clear", "Remove all"), false, () -> edit(() -> work.set(enchantType(), ItemEnchantments.EMPTY)));
		cy += 26;
		if (current.isEmpty()) {
			note(g, L.ui("ed.ench_none", "No enchantments yet. Any enchantment goes on any item, at any level up to 255."));
			return;
		}
		Draw.label(g, L.ui("ed.col_enchant", "Enchantment"), cx1, cy, t().textMuted());
		Draw.label(g, L.ui("ed.col_level", "Level"), cx2 - 18 - 4 - 50, cy, t().textMuted());
		cy += 12;
		for (Holder<Enchantment> e : current.keySet()) {
			String key = e.unwrapKey().map(k -> k.identifier().getPath()).orElse("x");
			Draw.scaled(g, Draw.ellipsize(enchantName(e), cx2 - cx1 - 90, TEXT), cx1, cy + 5.5f, TEXT, e.is(net.minecraft.tags.EnchantmentTags.CURSE) ? 0xFFFF7A7A : t().text(), false);
			box(g, "ench_" + key, cx2 - 18 - 4 - 50, cy, 50, String.valueOf(current.getLevel(e)), "1", NUM, 3, s -> {
				double v = parse(s);
				if (!Double.isNaN(v) && v >= 1) setEnchant(e, (int) v);
			});
			iconButton(g, "trash-2", cx2 - 18, cy, true, () -> edit(() -> {
				unfocus();
				setEnchant(e, 0);
			}));
			cy += 22;
		}
	}

	// ------------------------------------------------------------------ Attributes

	private List<ItemAttributeModifiers.Entry> modifiers() {
		return new ArrayList<>(work.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).modifiers());
	}

	private void setModifier(int index, ItemAttributeModifiers.Entry entry) {
		List<ItemAttributeModifiers.Entry> list = modifiers();
		if (index >= list.size()) return;
		if (entry == null) list.remove(index);
		else list.set(index, entry);
		work.set(DataComponents.ATTRIBUTE_MODIFIERS, new ItemAttributeModifiers(list));
	}

	/** What a player has of an attribute with nothing worn or held. */
	private double base(Holder<Attribute> attribute) {
		var attributes = minecraft.player.getAttributes();
		return attributes.hasAttribute(attribute) ? attributes.getBaseValue(attribute) : attribute.value().getDefaultValue();
	}

	private static String attributeName(Holder<Attribute> a) {
		return Component.translatable(a.value().getDescriptionId()).getString();
	}

	private static ItemAttributeModifiers.Entry with(ItemAttributeModifiers.Entry e, double amount, AttributeModifier.Operation op, EquipmentSlotGroup slot) {
		return new ItemAttributeModifiers.Entry(e.attribute(), new AttributeModifier(e.modifier().id(), amount, op), slot, e.display());
	}

	private void attributes(GuiGraphics g) {
		List<ItemAttributeModifiers.Entry> list = modifiers();
		w.button(g, cx1, cy, 110, 18, L.ui("ed.add", "Add"), false, () -> open(L.ui("ed.pick_attribute", "Pick an attribute"), () -> {
			List<Pick> picks = new ArrayList<>();
			BuiltInRegistries.ATTRIBUTE.listElements().forEach(a -> picks.add(new Pick(attributeName(a), a.key().identifier().getPath(), false, () -> {
				List<ItemAttributeModifiers.Entry> l = modifiers();
				Identifier id = Identifier.fromNamespaceAndPath("aether", "edit_" + Long.toHexString(System.nanoTime() & 0xFFFFFFFFFFL));
				l.add(new ItemAttributeModifiers.Entry(a, new AttributeModifier(id, 1, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.ANY));
				work.set(DataComponents.ATTRIBUTE_MODIFIERS, new ItemAttributeModifiers(l));
			})));
			picks.sort(java.util.Comparator.comparing(p -> p.name));
			return picks;
		}));
		cy += 26;
		if (list.isEmpty()) {
			note(g, L.ui("ed.attr_none", "This item changes no attributes."));
			return;
		}
		int del = cx2 - 18, slotX = del - 2 - 72, modeX = slotX - 3 - 62, valueX = modeX - 3 - 46;
		Draw.label(g, L.ui("attr.col_attribute", "Attribute"), cx1, cy, t().textMuted());
		Draw.label(g, L.ui("attr.col_amount", "Amount"), valueX, cy, t().textMuted());
		Draw.label(g, L.ui("attr.col_count", "Counted"), modeX, cy, t().textMuted());
		Draw.label(g, L.ui("attr.col_slot", "Worn in"), slotX, cy, t().textMuted());
		cy += 12;
		for (int i = 0; i < list.size(); i++) {
			int index = i;
			ItemAttributeModifiers.Entry e = list.get(i);
			AttributeModifier m = e.modifier();
			AttributeModifier.Operation op = m.operation();
			boolean isExact = op == AttributeModifier.Operation.ADD_VALUE && exact.contains(m.id());
			boolean percent = op != AttributeModifier.Operation.ADD_VALUE;
			double shown = isExact ? m.amount() + base(e.attribute()) : percent ? m.amount() * 100 : m.amount();
			Draw.scaled(g, Draw.ellipsize(attributeName(e.attribute()), valueX - cx1 - 6, TEXT), cx1, cy + 5.5f, TEXT, t().text(), false);
			box(g, "attr_" + m.id(), valueX, cy, 46, number(shown) + (percent ? "%" : ""), "0", c -> NUM.test(c) || c == '%', 12, s -> {
				double v = parse(s.replace("%", ""));
				if (Double.isNaN(v)) return;
				setModifier(index, with(e, isExact ? v - base(e.attribute()) : percent ? v / 100 : v, op, e.slot()));
			});
			// + number, + % of base, + % of total, = exactly
			int mode = isExact ? 3 : op.ordinal();
			String[] names = {L.ui("attr.op_add", "+ value"), L.ui("attr.op_base", "+ % base"), L.ui("attr.op_total", "+ % total"), L.ui("attr.op_exact", "= exactly")};
			Consumer<Integer> setMode = next -> {
				exact.remove(m.id());
				if (next == 3) {
					exact.add(m.id());
					setModifier(index, with(e, m.amount(), AttributeModifier.Operation.ADD_VALUE, e.slot()));
				} else {
					// going between a number and a share keeps what is written in the box
					double amount = (next == 0) == !percent || isExact ? m.amount() : next == 0 ? m.amount() * 100 : m.amount() / 100;
					setModifier(index, with(e, amount, AttributeModifier.Operation.values()[next], e.slot()));
				}
			};
			chip(g, modeX, cy, 62, names[mode], () -> setMode.accept((mode + 1) % 4), () -> setMode.accept((mode + 3) % 4));
			chip(g, slotX, cy, 72, L.ui("attr.slot_" + e.slot().getSerializedName(), e.slot().getSerializedName()),
				() -> setModifier(index, with(e, m.amount(), op, cycle(e.slot(), EquipmentSlotGroup.values(), 1))),
				() -> setModifier(index, with(e, m.amount(), op, cycle(e.slot(), EquipmentSlotGroup.values(), -1))));
			iconButton(g, "trash-2", del, cy, true, () -> edit(() -> {
				unfocus();
				setModifier(index, null);
			}));
			cy += 22;
		}
		cy += 6;
		caption(g, L.ui("ed.attr_total", "In hand, with nothing else on"));
		// each attribute once, with everything this item gives it for the main hand
		Set<Holder<Attribute>> seen = new HashSet<>();
		for (ItemAttributeModifiers.Entry e : list) {
			if (!seen.add(e.attribute())) continue;
			double b = base(e.attribute()), add = 0, mulBase = 0, mulTotal = 1;
			for (ItemAttributeModifiers.Entry o : list) {
				if (!o.attribute().equals(e.attribute()) || !o.slot().test(EquipmentSlot.MAINHAND)) continue;
				switch (o.modifier().operation()) {
					case ADD_VALUE -> add += o.modifier().amount();
					case ADD_MULTIPLIED_BASE -> mulBase += o.modifier().amount();
					case ADD_MULTIPLIED_TOTAL -> mulTotal *= 1 + o.modifier().amount();
				}
			}
			double total = e.attribute().value().sanitizeValue((b + add) * (1 + mulBase) * mulTotal);
			Draw.scaled(g, Draw.ellipsize(attributeName(e.attribute()), cx2 - cx1 - 110, TEXT), cx1, cy + 2, TEXT, t().textDim(), false);
			Draw.textRightScaled(g, number(b) + "  →  " + number(total), cx2, cy + 2, TEXT, t().text());
			cy += 12;
		}
	}

	// ------------------------------------------------------------------ Potions and food

	private PotionContents potion() {
		return work.getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY);
	}

	private void setEffects(List<MobEffectInstance> effects) {
		PotionContents p = potion();
		work.set(DataComponents.POTION_CONTENTS, new PotionContents(p.potion(), p.customColor(), effects, p.customName()));
	}

	private void potions(GuiGraphics g) {
		PotionContents p = potion();
		List<MobEffectInstance> effects = p.customEffects();
		w.button(g, cx1, cy, 110, 18, L.ui("ed.add", "Add"), false, () -> open(L.ui("ed.pick_effect", "Pick an effect"), () -> {
			List<Pick> picks = new ArrayList<>();
			BuiltInRegistries.MOB_EFFECT.listElements().forEach(e -> picks.add(new Pick(e.value().getDisplayName().getString(), e.key().identifier().getPath(), false, () -> {
				List<MobEffectInstance> l = new ArrayList<>(potion().customEffects());
				l.add(new MobEffectInstance(e, 600, 0));
				setEffects(l);
			})));
			picks.sort(java.util.Comparator.comparing(q -> q.name));
			return picks;
		}));
		cy += 26;
		if (effects.isEmpty()) {
			note(g, L.ui("ed.effects_none", "No effects of its own. They work on potions, tipped arrows and anything made edible below."));
		} else {
			int del = cx2 - 18, timeX = del - 4 - 56, levelX = timeX - 4 - 44;
			Draw.label(g, L.ui("ed.col_effect", "Effect"), cx1, cy, t().textMuted());
			Draw.label(g, L.ui("ed.col_level", "Level"), levelX, cy, t().textMuted());
			Draw.label(g, L.ui("ed.col_seconds", "Seconds"), timeX, cy, t().textMuted());
			cy += 12;
			for (int i = 0; i < effects.size(); i++) {
				int index = i;
				MobEffectInstance e = effects.get(i);
				Holder<MobEffect> type = e.getEffect();
				Draw.scaled(g, Draw.ellipsize(type.value().getDisplayName().getString(), levelX - cx1 - 6, TEXT), cx1, cy + 5.5f, TEXT, t().text(), false);
				box(g, "eff_l" + i, levelX, cy, 44, String.valueOf(e.getAmplifier() + 1), "1", NUM, 3, s -> {
					double v = parse(s);
					if (Double.isNaN(v) || v < 1) return;
					List<MobEffectInstance> l = new ArrayList<>(potion().customEffects());
					if (index < l.size()) l.set(index, new MobEffectInstance(type, e.getDuration(), Mth.clamp((int) v - 1, 0, 255)));
					setEffects(l);
				});
				box(g, "eff_t" + i, timeX, cy, 56, e.isInfiniteDuration() ? "-1" : number(e.getDuration() / 20.0), L.ui("ed.forever", "-1 = forever"), NUM, 8, s -> {
					double v = parse(s);
					if (Double.isNaN(v)) return;
					List<MobEffectInstance> l = new ArrayList<>(potion().customEffects());
					if (index < l.size()) l.set(index, new MobEffectInstance(type, v < 0 ? -1 : (int) Math.round(v * 20), e.getAmplifier()));
					setEffects(l);
				});
				iconButton(g, "trash-2", del, cy, true, () -> edit(() -> {
					unfocus();
					List<MobEffectInstance> l = new ArrayList<>(potion().customEffects());
					l.remove(index);
					setEffects(l);
				}));
				cy += 22;
			}
			note(g, L.ui("ed.forever_hint", "-1 seconds makes an effect last forever."));
		}
		boxRow(g, "potion_color", L.ui("ed.potion_color", "Potion colour"), 70, p.customColor().map(c -> String.format("#%06x", c & 0xFFFFFF)).orElse(""), "#rrggbb", HEX, 7, s -> {
			PotionContents now = potion();
			int c = color(s);
			if (s.isBlank()) work.set(DataComponents.POTION_CONTENTS, new PotionContents(now.potion(), Optional.empty(), now.customEffects(), now.customName()));
			else if (c >= 0) work.set(DataComponents.POTION_CONTENTS, new PotionContents(now.potion(), Optional.of(c), now.customEffects(), now.customName()));
		});
		cy += 6;

		caption(g, L.ui("ed.food", "Food"));
		FoodProperties food = work.get(DataComponents.FOOD);
		switchRow(g, "edible", L.ui("ed.edible", "Can be eaten"), food != null, () -> {
			if (work.has(DataComponents.FOOD)) {
				work.remove(DataComponents.FOOD);
			} else {
				work.set(DataComponents.FOOD, new FoodProperties(4, 2.4f, false));
				if (!work.has(DataComponents.CONSUMABLE)) work.set(DataComponents.CONSUMABLE, Consumables.DEFAULT_FOOD);
			}
		});
		if (food != null) {
			boxRow(g, "food_n", L.ui("ed.nutrition", "Hunger restored"), 70, String.valueOf(food.nutrition()), "0", NUM, 3, s -> {
				double v = parse(s);
				FoodProperties f = work.get(DataComponents.FOOD);
				if (!Double.isNaN(v) && f != null) work.set(DataComponents.FOOD, new FoodProperties(Mth.clamp((int) v, 0, 99), f.saturation(), f.canAlwaysEat()));
			});
			boxRow(g, "food_s", L.ui("ed.saturation", "Saturation"), 70, number(food.saturation()), "0", NUM, 6, s -> {
				double v = parse(s);
				FoodProperties f = work.get(DataComponents.FOOD);
				if (!Double.isNaN(v) && f != null) work.set(DataComponents.FOOD, new FoodProperties(f.nutrition(), (float) v, f.canAlwaysEat()));
			});
			switchRow(g, "always_eat", L.ui("ed.always_eat", "Even when not hungry"), food.canAlwaysEat(), () -> {
				FoodProperties f = work.get(DataComponents.FOOD);
				if (f != null) work.set(DataComponents.FOOD, new FoodProperties(f.nutrition(), f.saturation(), !f.canAlwaysEat()));
			});
		}
	}

	// ------------------------------------------------------------------ Look

	private void hiddenRow(GuiGraphics g, String id, String text, DataComponentType<?> type) {
		TooltipDisplay d = work.getOrDefault(DataComponents.TOOLTIP_DISPLAY, TooltipDisplay.DEFAULT);
		boolean hidden = d.hiddenComponents().contains(type);
		switchRow(g, id, text, hidden, () -> work.set(DataComponents.TOOLTIP_DISPLAY, work.getOrDefault(DataComponents.TOOLTIP_DISPLAY, TooltipDisplay.DEFAULT).withHidden(type, !hidden)));
	}

	private void look(GuiGraphics g) {
		DyedItemColor dyed = work.get(DataComponents.DYED_COLOR);
		boxRow(g, "dyed", L.ui("ed.dyed", "Dye colour (leather armour)"), 70, dyed == null ? "" : String.format("#%06x", dyed.rgb() & 0xFFFFFF), "#rrggbb", HEX, 7, s -> {
			int c = color(s);
			if (s.isBlank()) work.remove(DataComponents.DYED_COLOR);
			else if (c >= 0) work.set(DataComponents.DYED_COLOR, new DyedItemColor(c));
		});
		Boolean glint = work.get(DataComponents.ENCHANTMENT_GLINT_OVERRIDE);
		Draw.scaled(g, L.ui("ed.glint", "Enchantment shine"), cx1, cy + 5.5f, TEXT, t().text(), false);
		String glintName = glint == null ? L.ui("ed.glint_auto", "As usual") : glint ? L.ui("ed.glint_on", "Always") : L.ui("ed.glint_off", "Never");
		Runnable next = () -> {
			if (glint == null) work.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
			else if (glint) work.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, false);
			else work.remove(DataComponents.ENCHANTMENT_GLINT_OVERRIDE);
		};
		chip(g, cx2 - 100, cy, 100, glintName, next, next);
		cy += 22;
		Identifier model = work.get(DataComponents.ITEM_MODEL);
		boxRow(g, "model", L.ui("ed.model", "Looks like the item"), 150, model == null ? "" : model.toString().replace("minecraft:", ""), "diamond_sword", ID, 80, s -> {
			Identifier id = Identifier.tryParse(s.trim());
			if (s.isBlank()) work.set(DataComponents.ITEM_MODEL, work.getPrototype().get(DataComponents.ITEM_MODEL));
			else if (id != null) work.set(DataComponents.ITEM_MODEL, id);
		});
		if (work.is(Items.PLAYER_HEAD)) {
			ResolvableProfile profile = work.get(DataComponents.PROFILE);
			boxRow(g, "head", L.ui("ed.head", "Whose head (nickname)"), 150, profile == null ? "" : profile.name().orElse(""), "Notch", c -> ID.test(c) || c >= 'A' && c <= 'Z', 16, s -> {
				if (s.isBlank()) work.remove(DataComponents.PROFILE);
				else work.set(DataComponents.PROFILE, ResolvableProfile.createUnresolved(s.trim()));
			});
		}
		cy += 6;
		caption(g, L.ui("ed.hide", "Hide in the description"));
		TooltipDisplay d = work.getOrDefault(DataComponents.TOOLTIP_DISPLAY, TooltipDisplay.DEFAULT);
		switchRow(g, "hide_all", L.ui("ed.hide_all", "The whole description"), d.hideTooltip(), () -> {
			TooltipDisplay now = work.getOrDefault(DataComponents.TOOLTIP_DISPLAY, TooltipDisplay.DEFAULT);
			work.set(DataComponents.TOOLTIP_DISPLAY, new TooltipDisplay(!now.hideTooltip(), now.hiddenComponents()));
		});
		hiddenRow(g, "hide_ench", L.ui("ed.hide_ench", "Enchantments"), DataComponents.ENCHANTMENTS);
		hiddenRow(g, "hide_attr", L.ui("ed.hide_attr", "Attributes"), DataComponents.ATTRIBUTE_MODIFIERS);
		hiddenRow(g, "hide_unbreakable", L.ui("ed.hide_unbreakable", "Unbreakable"), DataComponents.UNBREAKABLE);
		hiddenRow(g, "hide_potion", L.ui("ed.hide_potion", "Potion effects"), DataComponents.POTION_CONTENTS);
		hiddenRow(g, "hide_dyed", L.ui("ed.hide_dyed", "Dye colour"), DataComponents.DYED_COLOR);
	}

	// ------------------------------------------------------------------ values as text

	/** A value of the item as a /give command writes it. */
	private <T> String raw(DataComponentType<T> type) {
		T value = work.get(type);
		if (value == null) return "";
		String s = new ItemInput(Items.STICK.builtInRegistryHolder(), DataComponentPatch.builder().set(type, value).build()).serialize(registries());
		return s.substring(s.indexOf('=') + 1, s.length() - 1);
	}

	@SuppressWarnings("unchecked")
	private <T> void put(DataComponentType<T> type, Optional<?> value) {
		if (value.isPresent()) work.set(type, (T) value.get());
		else work.remove(type);
	}

	/** Sets a value from its text; false when the text doesn't read as that value. */
	private boolean setRaw(String name, String value) {
		try {
			ItemParser.ItemResult result = new ItemParser(registries()).parse(new StringReader("minecraft:stick[" + name + "=" + value + "]"));
			for (var e : result.components().entrySet()) put(e.getKey(), e.getValue());
			return !result.components().isEmpty();
		} catch (Exception e) {
			return false;
		}
	}

	/** Puts a value back to what a plain item of this kind has. */
	private <T> void restore(DataComponentType<T> type) {
		T plain = work.getPrototype().get(type);
		if (plain == null) work.remove(type);
		else work.set(type, plain);
	}

	/** Block names out of a "can break" or "can place on" value. */
	private String blocks(DataComponentType<?> type) {
		List<String> ids = new ArrayList<>();
		var m = java.util.regex.Pattern.compile("[a-z0-9_]+:[a-z0-9_/]+").matcher(raw(type));
		while (m.find()) if (!ids.contains(m.group().replace("minecraft:", ""))) ids.add(m.group().replace("minecraft:", ""));
		return String.join(", ", ids);
	}

	private void blocksRow(GuiGraphics g, String id, String text, DataComponentType<?> type, String name) {
		boxRow(g, id, text, 190, blocks(type), "stone, dirt", c -> ID.test(c) || c == ',' || c == ' ', 300, s -> {
			List<String> ids = new ArrayList<>();
			for (String part : s.split(",")) if (!part.isBlank()) ids.add('"' + part.trim() + '"');
			if (ids.isEmpty()) work.remove(type);
			else setRaw(name, "{blocks:[" + String.join(",", ids) + "]}");
		});
	}

	// ------------------------------------------------------------------ Special: what only some items have

	private static String colors(IntList list) {
		List<String> out = new ArrayList<>();
		for (int c : list) out.add(String.format("%06x", c & 0xFFFFFF));
		return String.join(", ", out);
	}

	private static IntList colors(String s) {
		IntList out = new IntArrayList();
		for (String part : s.split(",")) {
			int c = color(part);
			if (c >= 0) out.add(c);
		}
		return out;
	}

	/** One burst of a firework: shape, colours, what it fades to, trail and twinkle. */
	private void explosion(GuiGraphics g, String id, FireworkExplosion e, Consumer<FireworkExplosion> set, Runnable remove) {
		Draw.scaled(g, L.ui("ed.fw_shape", "Shape"), cx1, cy + 5.5f, TEXT, t().text(), false);
		chip(g, cx2 - 110 - (remove == null ? 0 : 20), cy, 110, L.ui("ed.fw_" + e.shape().getSerializedName(), e.shape().getSerializedName()),
			() -> set.accept(new FireworkExplosion(cycle(e.shape(), FireworkExplosion.Shape.values(), 1), e.colors(), e.fadeColors(), e.hasTrail(), e.hasTwinkle())),
			() -> set.accept(new FireworkExplosion(cycle(e.shape(), FireworkExplosion.Shape.values(), -1), e.colors(), e.fadeColors(), e.hasTrail(), e.hasTwinkle())));
		if (remove != null) iconButton(g, "trash-2", cx2 - 18, cy, true, () -> edit(remove));
		cy += 22;
		boxRow(g, id + "_c", L.ui("ed.fw_colors", "Colours"), 190, colors(e.colors()), "ff0000, ffffff", c -> HEX.test(c) || c == ',' || c == ' ', 120,
			s -> set.accept(new FireworkExplosion(e.shape(), colors(s), e.fadeColors(), e.hasTrail(), e.hasTwinkle())));
		boxRow(g, id + "_f", L.ui("ed.fw_fade", "Fades to"), 190, colors(e.fadeColors()), "", c -> HEX.test(c) || c == ',' || c == ' ', 120,
			s -> set.accept(new FireworkExplosion(e.shape(), e.colors(), colors(s), e.hasTrail(), e.hasTwinkle())));
		switchRow(g, id + "_t", L.ui("ed.fw_trail", "Trail"), e.hasTrail(), () -> set.accept(new FireworkExplosion(e.shape(), e.colors(), e.fadeColors(), !e.hasTrail(), e.hasTwinkle())));
		switchRow(g, id + "_w", L.ui("ed.fw_twinkle", "Twinkle"), e.hasTwinkle(), () -> set.accept(new FireworkExplosion(e.shape(), e.colors(), e.fadeColors(), e.hasTrail(), !e.hasTwinkle())));
		cy += 4;
	}

	private void setLayers(List<BannerPatternLayers.Layer> layers) {
		work.set(DataComponents.BANNER_PATTERNS, new BannerPatternLayers(layers));
	}

	/** Items held by a shulker box or a bundle, with the player's inventory below to add from. */
	private void contents(GuiGraphics g, List<ItemStack> inside, Consumer<List<ItemStack>> set, int limit) {
		int cols = Math.max(1, (cx2 - cx1) / 20);
		for (int i = 0; i < inside.size(); i++) {
			int index = i;
			slot(g, cx1 + i % cols * 20, cy + i / cols * 20, inside.get(i), null);
			// any click takes it out: the slot's own click is replaced
			hits.add(cx1 + i % cols * 20, cy + i / cols * 20, cx1 + i % cols * 20 + 18, cy + i / cols * 20 + 18, (mx, my, b) -> edit(() -> {
				List<ItemStack> l = new ArrayList<>(inside);
				l.remove(index);
				set.accept(l);
			}));
		}
		cy += Math.max(1, (inside.size() + cols - 1) / cols) * 20 + 4;
		note(g, L.ui("ed.contents_hint", "Click an item inside to take it out. Click one from your inventory below to put a copy in."));
		var inv = minecraft.player.getInventory();
		int shown = 0;
		for (int i = 0; i < 36; i++) {
			ItemStack stack = inv.getItem(i);
			if (stack.isEmpty()) continue;
			int x = cx1 + shown % cols * 20, y = cy + shown / cols * 20;
			slot(g, x, y, stack, null);
			hits.add(x, y, x + 18, y + 18, (mx, my, b) -> {
				if (inside.size() >= limit) return;
				edit(() -> {
					List<ItemStack> l = new ArrayList<>(inside);
					l.add(stack.copy());
					set.accept(l);
				});
			});
			shown++;
		}
		cy += ((shown + cols - 1) / cols) * 20 + 6;
	}

	private void special(GuiGraphics g) {
		boolean any = false;
		if (work.is(ItemTags.TRIMMABLE_ARMOR)) {
			any = true;
			caption(g, L.ui("ed.trim", "Armour trim"));
			ArmorTrim trim = work.get(DataComponents.TRIM);
			var patterns = registries().lookupOrThrow(Registries.TRIM_PATTERN).listElements().toList();
			var materials = registries().lookupOrThrow(Registries.TRIM_MATERIAL).listElements().toList();
			int half = (cx2 - cx1 - 4 - 22) / 2;
			w.button(g, cx1, cy, half, 18, trim == null ? L.ui("ed.trim_pattern", "Pattern") : trim.pattern().value().description().getString(), false, () -> open(L.ui("ed.trim_pattern", "Pattern"), () -> {
				List<Pick> picks = new ArrayList<>();
				for (Holder.Reference<TrimPattern> p : patterns) picks.add(new Pick(p.value().description().getString(), p.key().identifier().getPath(), false, () -> {
					ArmorTrim now = work.get(DataComponents.TRIM);
					if (!materials.isEmpty()) work.set(DataComponents.TRIM, new ArmorTrim(now == null ? materials.get(0) : now.material(), p));
				}));
				return picks;
			}));
			w.button(g, cx1 + half + 4, cy, half, 18, trim == null ? L.ui("ed.trim_material", "Material") : trim.material().value().description().getString(), false, () -> open(L.ui("ed.trim_material", "Material"), () -> {
				List<Pick> picks = new ArrayList<>();
				for (Holder.Reference<TrimMaterial> m : materials) picks.add(new Pick(m.value().description().getString(), m.key().identifier().getPath(), false, () -> {
					ArmorTrim now = work.get(DataComponents.TRIM);
					if (!patterns.isEmpty()) work.set(DataComponents.TRIM, new ArmorTrim(m, now == null ? patterns.get(0) : now.pattern()));
				}));
				return picks;
			}));
			iconButton(g, "trash-2", cx2 - 18, cy, true, () -> edit(() -> work.remove(DataComponents.TRIM)));
			cy += 28;
		}
		if (work.is(Items.FIREWORK_ROCKET)) {
			any = true;
			caption(g, L.ui("ed.firework", "Firework"));
			Fireworks fw = work.getOrDefault(DataComponents.FIREWORKS, new Fireworks(1, List.of()));
			boxRow(g, "fw_flight", L.ui("ed.fw_flight", "Flight time (1 to 3 is usual)"), 70, String.valueOf(fw.flightDuration()), "1", NUM, 3, s -> {
				double v = parse(s);
				Fireworks now = work.getOrDefault(DataComponents.FIREWORKS, new Fireworks(1, List.of()));
				if (!Double.isNaN(v)) work.set(DataComponents.FIREWORKS, new Fireworks(Mth.clamp((int) v, 0, 255), now.explosions()));
			});
			for (int i = 0; i < fw.explosions().size(); i++) {
				int index = i;
				explosion(g, "fw" + i, fw.explosions().get(i), e -> {
					Fireworks now = work.get(DataComponents.FIREWORKS);
					List<FireworkExplosion> l = new ArrayList<>(now.explosions());
					if (index < l.size()) l.set(index, e);
					work.set(DataComponents.FIREWORKS, new Fireworks(now.flightDuration(), l));
				}, () -> {
					unfocus();
					Fireworks now = work.get(DataComponents.FIREWORKS);
					List<FireworkExplosion> l = new ArrayList<>(now.explosions());
					l.remove(index);
					work.set(DataComponents.FIREWORKS, new Fireworks(now.flightDuration(), l));
				});
			}
			w.button(g, cx1, cy, 130, 18, L.ui("ed.fw_add", "Add a burst"), false, () -> edit(() -> {
				Fireworks now = work.getOrDefault(DataComponents.FIREWORKS, new Fireworks(1, List.of()));
				List<FireworkExplosion> l = new ArrayList<>(now.explosions());
				l.add(new FireworkExplosion(FireworkExplosion.Shape.LARGE_BALL, IntList.of(0xb36bff), IntList.of(), false, false));
				work.set(DataComponents.FIREWORKS, new Fireworks(now.flightDuration(), l));
			}));
			cy += 28;
		}
		if (work.is(Items.FIREWORK_STAR)) {
			any = true;
			caption(g, L.ui("ed.firework_star", "Firework star"));
			FireworkExplosion e = work.getOrDefault(DataComponents.FIREWORK_EXPLOSION, FireworkExplosion.DEFAULT);
			explosion(g, "star", e, x -> work.set(DataComponents.FIREWORK_EXPLOSION, x), null);
		}
		if (work.is(ItemTags.BANNERS) || work.is(Items.SHIELD)) {
			any = true;
			caption(g, L.ui("ed.banner", "Patterns"));
			if (work.is(Items.SHIELD)) {
				DyeColor baseColor = work.get(DataComponents.BASE_COLOR);
				Draw.scaled(g, L.ui("ed.shield_color", "Shield colour"), cx1, cy + 5.5f, TEXT, t().text(), false);
				Runnable next = () -> {
					if (baseColor == null) work.set(DataComponents.BASE_COLOR, DyeColor.WHITE);
					else if (baseColor.ordinal() == DyeColor.values().length - 1) work.remove(DataComponents.BASE_COLOR);
					else work.set(DataComponents.BASE_COLOR, cycle(baseColor, DyeColor.values(), 1));
				};
				chip(g, cx2 - 110, cy, 110, baseColor == null ? L.ui("ed.shield_plain", "No banner") : Component.translatable("color.minecraft." + baseColor.getName()).getString(), next, next);
				cy += 22;
			}
			List<BannerPatternLayers.Layer> layers = work.getOrDefault(DataComponents.BANNER_PATTERNS, BannerPatternLayers.EMPTY).layers();
			for (int i = 0; i < layers.size(); i++) {
				int index = i;
				BannerPatternLayers.Layer layer = layers.get(i);
				Draw.scaled(g, Draw.ellipsize(Component.translatable(layer.pattern().value().translationKey() + "." + layer.color().getName()).getString(), cx2 - cx1 - 140, TEXT), cx1, cy + 5.5f, TEXT, t().text(), false);
				chip(g, cx2 - 18 - 4 - 110, cy, 110, Component.translatable("color.minecraft." + layer.color().getName()).getString(), () -> {
					List<BannerPatternLayers.Layer> l = new ArrayList<>(work.get(DataComponents.BANNER_PATTERNS).layers());
					l.set(index, new BannerPatternLayers.Layer(layer.pattern(), cycle(layer.color(), DyeColor.values(), 1)));
					setLayers(l);
				}, () -> {
					List<BannerPatternLayers.Layer> l = new ArrayList<>(work.get(DataComponents.BANNER_PATTERNS).layers());
					l.set(index, new BannerPatternLayers.Layer(layer.pattern(), cycle(layer.color(), DyeColor.values(), -1)));
					setLayers(l);
				});
				iconButton(g, "trash-2", cx2 - 18, cy, true, () -> edit(() -> {
					List<BannerPatternLayers.Layer> l = new ArrayList<>(work.get(DataComponents.BANNER_PATTERNS).layers());
					l.remove(index);
					setLayers(l);
				}));
				cy += 22;
			}
			w.button(g, cx1, cy, 130, 18, L.ui("ed.banner_add", "Add a pattern"), false, () -> open(L.ui("ed.banner_add", "Add a pattern"), () -> {
				List<Pick> picks = new ArrayList<>();
				for (Holder.Reference<BannerPattern> p : registries().lookupOrThrow(Registries.BANNER_PATTERN).listElements().toList()) {
					picks.add(new Pick(Component.translatable(p.value().translationKey() + ".white").getString(), p.key().identifier().getPath(), false, () -> {
						List<BannerPatternLayers.Layer> l = new ArrayList<>(work.getOrDefault(DataComponents.BANNER_PATTERNS, BannerPatternLayers.EMPTY).layers());
						l.add(new BannerPatternLayers.Layer(p, DyeColor.WHITE));
						setLayers(l);
					}));
				}
				return picks;
			}));
			cy += 28;
		}
		if (work.is(Items.WRITTEN_BOOK)) {
			any = true;
			caption(g, L.ui("ed.book", "Book"));
			WrittenBookContent book = work.getOrDefault(DataComponents.WRITTEN_BOOK_CONTENT, WrittenBookContent.EMPTY);
			boxRow(g, "book_title", L.ui("ed.book_title", "Title"), 190, book.title().raw(), "", ANY, 32, s -> {
				WrittenBookContent b = work.getOrDefault(DataComponents.WRITTEN_BOOK_CONTENT, WrittenBookContent.EMPTY);
				work.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(Filterable.passThrough(s), b.author(), b.generation(), b.pages(), b.resolved()));
			});
			boxRow(g, "book_author", L.ui("ed.book_author", "Author"), 190, book.author(), "", ANY, 32, s -> {
				WrittenBookContent b = work.getOrDefault(DataComponents.WRITTEN_BOOK_CONTENT, WrittenBookContent.EMPTY);
				work.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(b.title(), s, b.generation(), b.pages(), b.resolved()));
			});
			for (int i = 0; i < book.pages().size(); i++) {
				int index = i;
				Draw.scaled(g, String.valueOf(i + 1), cx1, cy + 5.5f, TEXT, t().textDim(), false);
				box(g, "book_p" + i, cx1 + 14, cy, cx2 - cx1 - 14 - 20, ColorText.toCodes(book.pages().get(i).raw()), "", ANY, 1000, s -> {
					WrittenBookContent b = work.get(DataComponents.WRITTEN_BOOK_CONTENT);
					List<Filterable<Component>> pages = new ArrayList<>(b.pages());
					if (index < pages.size()) pages.set(index, Filterable.passThrough(ColorText.parse(s)));
					work.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(b.title(), b.author(), b.generation(), pages, b.resolved()));
				});
				iconButton(g, "trash-2", cx2 - 18, cy, true, () -> edit(() -> {
					unfocus();
					WrittenBookContent b = work.get(DataComponents.WRITTEN_BOOK_CONTENT);
					List<Filterable<Component>> pages = new ArrayList<>(b.pages());
					pages.remove(index);
					work.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(b.title(), b.author(), b.generation(), pages, b.resolved()));
				}));
				cy += 22;
			}
			w.button(g, cx1, cy, 130, 18, L.ui("ed.book_add", "Add a page"), false, () -> edit(() -> {
				WrittenBookContent b = work.getOrDefault(DataComponents.WRITTEN_BOOK_CONTENT, WrittenBookContent.EMPTY);
				List<Filterable<Component>> pages = new ArrayList<>(b.pages());
				pages.add(Filterable.passThrough(Component.literal("")));
				work.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(b.title(), b.author(), b.generation(), pages, b.resolved()));
			}));
			cy += 28;
		}
		if (work.is(ItemTags.SHULKER_BOXES) || work.has(DataComponents.CONTAINER)) {
			any = true;
			caption(g, L.ui("ed.container", "What is inside"));
			List<ItemStack> inside = new ArrayList<>();
			work.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY).nonEmptyItemsCopy().forEach(inside::add);
			contents(g, inside, l -> work.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(l)), 27);
		} else if (work.has(DataComponents.BUNDLE_CONTENTS)) {
			any = true;
			caption(g, L.ui("ed.container", "What is inside"));
			List<ItemStack> inside = new ArrayList<>();
			work.getOrDefault(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY).itemsCopy().forEach(inside::add);
			contents(g, inside, l -> work.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(l)), 64);
		}
		if (!any) note(g, L.ui("ed.special_none", "This kind of item has nothing special. Here are armour trims, fireworks, banner and shield patterns, books, and what shulker boxes and bundles hold."));
	}

	// ------------------------------------------------------------------ Behaviour

	private void behavior(GuiGraphics g) {
		Equippable equippable = work.get(DataComponents.EQUIPPABLE);
		EquipmentSlot[] wearable = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.OFFHAND};
		Draw.scaled(g, L.ui("ed.equip", "Can be worn in"), cx1, cy + 5.5f, TEXT, t().text(), false);
		int at = -1;
		for (int i = 0; i < wearable.length; i++) if (equippable != null && equippable.slot() == wearable[i]) at = i;
		int now = at;
		java.util.function.IntConsumer wear = i -> {
			if (i < 0 || i >= wearable.length) restore(DataComponents.EQUIPPABLE);
			else work.set(DataComponents.EQUIPPABLE, Equippable.builder(wearable[i]).build());
		};
		chip(g, cx2 - 110, cy, 110, at < 0 ? (equippable == null ? L.ui("ed.equip_none", "Nowhere") : equippable.slot().getName()) : L.ui("ed.equip_" + wearable[at].getName(), wearable[at].getName()),
			() -> wear.accept(now + 1), () -> wear.accept(now < 0 ? wearable.length - 1 : now - 1));
		cy += 22;
		switchRow(g, "glider", L.ui("ed.glider", "Glides like elytra (when worn)"), work.has(DataComponents.GLIDER), () -> {
			if (work.has(DataComponents.GLIDER)) work.remove(DataComponents.GLIDER);
			else work.set(DataComponents.GLIDER, Unit.INSTANCE);
		});
		switchRow(g, "totem", L.ui("ed.totem", "Saves from death like a totem"), work.has(DataComponents.DEATH_PROTECTION), () -> {
			if (work.has(DataComponents.DEATH_PROTECTION)) work.remove(DataComponents.DEATH_PROTECTION);
			else setRaw("death_protection", "{}");
		});
		String resists = raw(DataComponents.DAMAGE_RESISTANT);
		int resist = resists.contains("is_fire") ? 1 : resists.contains("is_explosion") ? 2 : 0;
		Draw.scaled(g, L.ui("ed.resist", "Isn't destroyed by"), cx1, cy + 5.5f, TEXT, t().text(), false);
		java.util.function.IntConsumer setResist = i -> {
			if (i == 1) setRaw("damage_resistant", "{types:\"#minecraft:is_fire\"}");
			else if (i == 2) setRaw("damage_resistant", "{types:\"#minecraft:is_explosion\"}");
			else work.remove(DataComponents.DAMAGE_RESISTANT);
		};
		chip(g, cx2 - 110, cy, 110, new String[]{L.ui("ed.resist_none", "Nothing"), L.ui("ed.resist_fire", "Fire and lava"), L.ui("ed.resist_blast", "Explosions")}[resist],
			() -> setResist.accept((resist + 1) % 3), () -> setResist.accept((resist + 2) % 3));
		cy += 22;
		UseCooldown cooldown = work.get(DataComponents.USE_COOLDOWN);
		boxRow(g, "cooldown", L.ui("ed.cooldown", "Cooldown after use, seconds"), 70, cooldown == null ? "" : number(cooldown.seconds()), "0", NUM, 6, s -> {
			double v = parse(s);
			if (s.isBlank() || v <= 0) work.remove(DataComponents.USE_COOLDOWN);
			else if (!Double.isNaN(v)) work.set(DataComponents.USE_COOLDOWN, new UseCooldown((float) v, Optional.empty()));
		});
		Tool tool = work.get(DataComponents.TOOL);
		if (tool != null) {
			boxRow(g, "mining", L.ui("ed.mining", "Mining speed for other blocks"), 70, number(tool.defaultMiningSpeed()), "1", NUM, 6, s -> {
				double v = parse(s);
				Tool tl = work.get(DataComponents.TOOL);
				if (!Double.isNaN(v) && tl != null) work.set(DataComponents.TOOL, new Tool(tl.rules(), (float) v, tl.damagePerBlock(), tl.canDestroyBlocksInCreative()));
			});
		}
		Integer repair = work.get(DataComponents.REPAIR_COST);
		boxRow(g, "repair", L.ui("ed.repair", "Anvil cost so far"), 70, repair == null ? "0" : String.valueOf(repair), "0", NUM, 6, s -> {
			double v = parse(s);
			if (!Double.isNaN(v)) work.set(DataComponents.REPAIR_COST, Math.max(0, (int) v));
		});
		String model = raw(DataComponents.CUSTOM_MODEL_DATA);
		var number = java.util.regex.Pattern.compile("floats:\\[([-0-9.]+)").matcher(model);
		boxRow(g, "cmd", L.ui("ed.cmd", "Model number (for resource packs)"), 70, number.find() ? number(parse(number.group(1))) : "", "", NUM, 9, s -> {
			double v = parse(s);
			if (s.isBlank()) work.remove(DataComponents.CUSTOM_MODEL_DATA);
			else if (!Double.isNaN(v)) setRaw("custom_model_data", "{floats:[" + v + "f]}");
		});
		cy += 6;
		caption(g, L.ui("ed.adventure", "In adventure mode"));
		blocksRow(g, "can_break", L.ui("ed.can_break", "Can break"), DataComponents.CAN_BREAK, "can_break");
		blocksRow(g, "can_place", L.ui("ed.can_place", "Can be placed on"), DataComponents.CAN_PLACE_ON, "can_place_on");
		note(g, L.ui("ed.adventure_hint", "Block names separated by commas: stone, oak_log. Empty means no such rule."));
	}

	// ------------------------------------------------------------------ Data

	private void data(GuiGraphics g) {
		int half = (cx2 - cx1 - 4) / 2;
		w.button(g, cx1, cy, half, 18, L.ui("ed.copy_give", "Copy /give command"), false, () -> {
			minecraft.keyboardHandler.setClipboard("/give @s " + ItemCollection.write(work, registries()) + (work.getCount() > 1 ? " " + work.getCount() : ""));
			say(L.ui("ed.copied", "Copied"));
		});
		w.button(g, cx1 + half + 4, cy, cx2 - cx1 - half - 4, 18, L.ui("ed.paste_give", "Paste from clipboard"), false, () -> {
			try {
				ItemStack pasted = ItemCollection.read(minecraft.keyboardHandler.getClipboard(), 1, registries());
				edit(() -> work = pasted);
				say(L.ui("ed.pasted", "Item taken from the clipboard"));
			} catch (Exception e) {
				say(L.ui("ed.paste_failed", "The clipboard doesn't hold an item or a /give command"));
			}
		});
		cy += 22;
		w.button(g, cx1, cy, half, 18, L.ui("ed.revert", "Back to how it was"), false, () -> edit(() -> work = original.copy()));
		cy += 28;

		caption(g, L.ui("ed.raw_add", "Add or change a value by hand"));
		box(g, "raw_add", cx1, cy, cx2 - cx1 - 84, rawAdd, "unbreakable={}", ANY, 4000, s -> rawAdd = s);
		w.button(g, cx2 - 80, cy, 80, 18, L.ui("ed.raw_set", "Set"), false, () -> {
			int eq = rawAdd.indexOf('=');
			ItemStack was = work.copy();
			if (eq > 0 && setRaw(rawAdd.substring(0, eq).trim(), rawAdd.substring(eq + 1).trim())) {
				undo.push(was);
				redo.clear();
				rawAdd = "";
				unfocus();
				say(L.ui("ed.raw_done", "Set"));
			} else {
				say(L.ui("ed.raw_failed", "Written like in /give: name=value, for example max_stack_size=16"));
			}
		});
		cy += 28;

		caption(g, L.ui("ed.components", "What this item differs in from a plain one"));
		Map<DataComponentType<?>, Optional<?>> before = new HashMap<>();
		for (var e : original.getComponentsPatch().entrySet()) before.put(e.getKey(), e.getValue());
		var entries = work.getComponentsPatch().entrySet();
		if (entries.isEmpty()) note(g, L.ui("ed.components_none", "Nothing: it is a plain item."));
		for (var e : entries) {
			Identifier id = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(e.getKey());
			String name = id == null ? "?" : id.getPath();
			boolean changed = !before.containsKey(e.getKey()) || !before.get(e.getKey()).equals(e.getValue());
			Draw.scaled(g, name, cx1, cy + 5.5f, TEXT, changed ? t().accent() : t().text(), false);
			iconButton(g, "sliders-horizontal", cx2 - 36, cy, false, () -> {
				unfocus();
				editingRaw = name.equals(editingRaw) ? null : name;
			});
			DataComponentType<?> type = e.getKey();
			iconButton(g, "trash-2", cx2 - 18, cy, true, () -> edit(() -> restore(type)));
			cy += 18;
			if (name.equals(editingRaw) && e.getValue().isPresent()) {
				// the value as a /give command writes it; what is typed is taken as soon as it reads as a value
				box(g, "raw_" + name, cx1, cy, cx2 - cx1, raw(type), "", ANY, 4000, s -> setRaw(name, s));
				cy += 24;
			} else {
				String value = e.getValue().map(Object::toString).orElse(L.ui("ed.component_removed", "removed"));
				cy += Draw.wrapped(g, value.length() > 400 ? value.substring(0, 400) + "…" : value, cx1 + 6, cy, cx2 - cx1 - 6, 0.72f, t().textDim()) * 8 + 6;
			}
		}
		for (DataComponentType<?> type : before.keySet()) {
			if (work.getComponentsPatch().get(type) != null) continue;
			Identifier id = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(type);
			Draw.scaled(g, (id == null ? "?" : id.getPath()) + "  ·  " + L.ui("ed.component_gone", "no longer set"), cx1, cy + 1, TEXT, 0xFFFF7A7A, false);
			cy += 14;
		}
	}

	// ------------------------------------------------------------------ Collection

	/** Everything of the item as it would be with nothing changed. */
	private void plain() {
		work = new ItemStack(work.getItem(), work.getCount());
	}

	private void slot(GuiGraphics g, int x, int y, ItemStack stack, Runnable onRightClick) {
		boolean hover = hits.hovered(x, y, x + 18, y + 18);
		Draw.panel(g, x, y, x + 18, y + 18, 3, hover ? t().border() : t().card(), t().border());
		g.renderItem(stack, x + 1, y + 1);
		g.renderItemDecorations(Draw.font(), stack, x + 1, y + 1);
		if (hover) g.setTooltipForNextFrame(Draw.font(), stack, (int) (hits.mouseX * scale), (int) (hits.mouseY * scale));
		hits.add(x, y, x + 18, y + 18, (mx, my, b) -> {
			if (b == 1 && onRightClick != null) onRightClick.run();
			// the wheel click puts the saved item's properties onto the item being edited
			else if (b == 2) edit(() -> work.applyComponents(stack.getComponentsPatch()));
			else edit(() -> work = stack.copy());
		});
	}

	private void collection(GuiGraphics g) {
		if (target != null) {
			caption(g, L.tr("aether.ui.ed.target", "Items of %s", target.getName().getString()));
			int x = cx1;
			for (EquipmentSlot s : EquipmentSlot.values()) {
				ItemStack stack = target.getItemBySlot(s);
				if (stack.isEmpty()) continue;
				slot(g, x, cy, stack, null);
				x += 20;
			}
			if (x == cx1) note(g, L.ui("ed.target_empty", "They hold and wear nothing."));
			else cy += 26;
		}
		caption(g, L.ui("ed.presets", "Ready-made"));
		int half = (cx2 - cx1 - 4) / 2;
		w.button(g, cx1, cy, half, 18, L.ui("ed.preset_max", "Everything to the maximum"), false, () -> edit(() -> {
			for (Holder.Reference<Enchantment> e : allEnchants()) {
				if (e.is(net.minecraft.tags.EnchantmentTags.CURSE) || !e.value().canEnchant(work)) continue;
				setEnchant(e, e.value().getMaxLevel());
			}
			work.set(DataComponents.UNBREAKABLE, Unit.INSTANCE);
		}));
		w.button(g, cx1 + half + 4, cy, cx2 - cx1 - half - 4, 18, L.ui("ed.preset_plain", "A plain item"), false, () -> edit(this::plain));
		cy += 28;

		caption(g, L.ui("ed.saved_items", "Saved items"));
		boxRow(g, "folder", L.ui("ed.folder", "Folder for new ones"), 150, folder, L.ui("ed.folder_none", "none"), ANY, 24, s -> folder = s);
		if (saved.isEmpty()) {
			note(g, L.ui("ed.saved_none", "Nothing saved yet. \"Save to collection\" under the item keeps it here."));
			return;
		}
		box(g, "collection_search", cx1, cy, cx2 - cx1, collectionSearch, L.ui("ed.search", "Search..."), ANY, 40, s -> collectionSearch = s);
		cy += 24;
		// folders: all, then each one that has something in it
		List<String> folders = new ArrayList<>();
		for (ItemCollection.Saved s : saved) if (!s.folder().isEmpty() && !folders.contains(s.folder())) folders.add(s.folder());
		if (!folders.isEmpty()) {
			int fx = cx1;
			folders.add(0, null);
			for (String f : folders) {
				String label = f == null ? L.ui("ed.folder_all", "All") : f;
				int fw = (int) (Draw.width(label) * TEXT) + 14;
				if (fx + fw > cx2) {
					fx = cx1;
					cy += 20;
				}
				boolean on = java.util.Objects.equals(f, folderShown), hover = hits.hovered(fx, cy, fx + fw, cy + 16);
				Draw.panel(g, fx, cy, fx + fw, cy + 16, t().radius, on ? t().accent(0x50) : hover ? t().border() : t().card(), on ? t().accent() : t().border());
				Draw.textCenterScaled(g, label, fx + fw / 2f, cy + 4.5f, TEXT, t().text());
				hits.add(fx, cy, fx + fw, cy + 16, (mx, my, b) -> folderShown = f);
				fx += fw + 4;
			}
			cy += 22;
		}
		String q = collectionSearch.trim().toLowerCase(Locale.ROOT);
		int cols = Math.max(1, (cx2 - cx1) / 20), shown = 0;
		for (ItemCollection.Saved s : saved) {
			if (folderShown != null && !folderShown.equals(s.folder())) continue;
			if (!q.isEmpty() && !s.stack().getHoverName().getString().toLowerCase(Locale.ROOT).contains(q)) continue;
			slot(g, cx1 + shown % cols * 20, cy + shown / cols * 20, s.stack(), () -> {
				saved.remove(s);
				ItemCollection.save(saved, registries());
			});
			shown++;
		}
		cy += ((shown + cols - 1) / cols) * 20 + 6;
		note(g, L.ui("ed.saved_hint", "Click takes an item into the editor, the wheel click puts its properties onto your item, right click removes it. They are kept in config/aether/items.json."));
	}

	// ------------------------------------------------------------------ input

	private TextField focused() {
		if (search.focused) return search;
		for (TextField f : fields.values()) if (f.focused) return f;
		return null;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		unfocus();
		hits.click(event.x() / scale, event.y() / scale, event.button());
		return true;
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
		return hits.scrollAt(mx / scale, my / scale, vertical);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.hasControlDown() && event.key() == GLFW.GLFW_KEY_Z) {
			if (event.hasShiftDown()) stepForward();
			else stepBack();
			return true;
		}
		if (event.hasControlDown() && event.key() == GLFW.GLFW_KEY_Y) {
			stepForward();
			return true;
		}
		TextField field = focused();
		if (field != null) return field.keyPressed(event);
		if (event.key() == GLFW.GLFW_KEY_ESCAPE && picker != null) {
			picker = null;
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		TextField field = focused();
		if (field != null) return field.charTyped(event);
		if (picker != null && event.codepoint() > 32) {
			search.focused = true;
			return search.charTyped(event);
		}
		return false;
	}
}
