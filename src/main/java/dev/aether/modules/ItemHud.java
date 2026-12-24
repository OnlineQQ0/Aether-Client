package dev.aether.modules;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.ui.Draw;
import dev.aether.ui.HudEditorScreen;
import dev.aether.ui.ItemIcon;
import dev.aether.setting.ModeSetting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Item counters (totems, pearls, gapples, arrows, XP) and armor durability on the HUD. Every counter is an
 * element; elements sit in groups that can be moved, merged, split, given a background and scaled in the
 * HUD editor. A group's position is stored as a fraction of the free space, so it never leaves the screen.
 */
public class ItemHud extends Module {
	public static final String[] ELEMENTS = {"totems", "pearls", "gapples", "arrows", "xp", "helmet", "chest", "legs", "boots", "effects", "fps", "ping", "tps", "cps", "speed", "cooldowns", "events", "scoreboard", "bossbar", "title", "notifications"};

	private final BoolSetting totems = bool("totems", "Totems", true);
	private final BoolSetting pearls = bool("pearls", "Ender pearls", true);
	private final BoolSetting gapples = bool("gapples", "Golden apples", true);
	private final BoolSetting arrows = bool("arrows", "Arrows", true);
	private final BoolSetting xp = bool("xp", "XP bottles", false);
	private final BoolSetting armor = bool("armor", "Armor durability", true);
	private final BoolSetting hideEmpty = bool("hide_empty", "Hide items you have none of", false);
	private final BoolSetting effects = bool("effects", "Potion effects", true);
	private final BoolSetting fps = bool("fps", "FPS", true);
	private final BoolSetting pingCounter = bool("ping", "Ping", true);
	private final BoolSetting pingLine = bool("ping_line", "Ping trend line", true);
	private final BoolSetting tpsCounter = bool("tps", "Server TPS", true);
	private final BoolSetting cps = bool("cps", "Clicks per second", true);
	private final BoolSetting speed = bool("speed", "Speed", false);
	private final BoolSetting cooldowns = bool("cooldowns", "Item cooldowns", true);
	private final BoolSetting chatCooldowns = bool("chat_cooldowns", "Learn custom cooldowns from server messages", true).visibleWhen(cooldowns::get);
	private final ModeSetting scoreboardMode = mode("scoreboard_mode", "Scoreboard", "Movable", "Movable", "Hidden", "Vanilla");
	private final ModeSetting bossBarMode = mode("bossbar_mode", "Boss bars", "Movable", "Movable", "Hidden", "Vanilla");
	private final ModeSetting titleMode = mode("title_mode", "Titles", "Movable", "Movable", "Hidden", "Vanilla");
	private final BoolSetting editInChat = bool("edit_in_chat", "Move the HUD while the chat is open", true);
	private double speedValue;
	private final BoolSetting hideVanillaEffects = bool("hide_vanilla_effects", "Hide the game's own effect icons", true).visibleWhen(effects::get);
	private final ModeSetting effectStyle = mode("effect_style", "Effects look", "Name and time", "Name and time", "Compact").visibleWhen(effects::get);
	private final BoolSetting effectBar = bool("effect_bar", "Bar of time left under each effect", true).visibleWhen(effects::get);
	private final BoolSetting effectAlert = bool("effect_alert", "Sound when a good effect is about to end", false).visibleWhen(effects::get);
	/** The longest duration seen for each active effect: what its bar counts down from. */
	private final java.util.Map<net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect>, Integer> effectFull = new java.util.HashMap<>();
	private final java.util.Set<net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect>> effectWarned = new java.util.HashSet<>();

	public static final class Group {
		public final List<String> items = new ArrayList<>();
		public boolean vertical;
		public boolean background = true;
		public int bgAlpha = 0x70;
		public float scale = 1;
		/** Position as a fraction (0..1) of the space left around the group. */
		public float px, py;
	}

	/** Something bigger than an icon and text: the scoreboard, boss bars, titles. */
	public interface Custom {
		int width();

		int height();

		void draw(GuiGraphics g, int x, int y, boolean background);
	}

	/** A cell to draw: item icon (or a GUI sprite, for effects), text and its color; or a custom drawing. bar: 0-1 share of time left drawn under the text, -1 for none. */
	public record Cell(String id, ItemStack icon, net.minecraft.resources.Identifier sprite, String text, int color, Custom custom, float bar) {
		public Cell(String id, ItemStack icon, net.minecraft.resources.Identifier sprite, String text, int color, Custom custom) {
			this(id, icon, sprite, text, color, custom, -1);
		}

		Cell(String id, ItemStack icon, net.minecraft.resources.Identifier sprite, String text, int color) {
			this(id, icon, sprite, text, color, null, -1);
		}

		Cell(String id, ItemStack icon, String text, int color) {
			this(id, icon, null, text, color, null, -1);
		}
	}

	/** A laid out group on screen, in GUI units; cells are relative to the group's inner origin, unscaled. */
	public record Box(Group group, int x, int y, int w, int h, int pad, List<Cell> cells, List<int[]> rects, ItemIcon[] icons) {
	}

	public final List<Group> groups = new ArrayList<>();

	/** Gap kept between groups and the screen edge. */
	public static final int MARGIN = 4;

	/** Screen position of a group of the given size from its stored fraction. */
	public static int toScreen(float fraction, int size, int screen) {
		return MARGIN + Math.round(fraction * Math.max(0, screen - size - MARGIN * 2));
	}

	/** The stored fraction for a group placed at pos. */
	public static float toFraction(double pos, int size, int screen) {
		int free = screen - size - MARGIN * 2;
		return free <= 0 ? 0 : (float) Math.max(0, Math.min(1, (pos - MARGIN) / free));
	}

	public ItemHud() {
		super("item_hud", "Item Counter", "Totems, pearls and armor at a glance", Category.HUD, "package");
		defaultLayout();
	}

	public void defaultLayout() {
		groups.clear();
		Group items = new Group();
		items.items.addAll(List.of("totems", "pearls", "gapples", "arrows", "xp"));
		items.px = 1;
		items.py = 1;
		Group info = new Group();
		info.items.addAll(List.of("fps", "ping", "tps", "cps", "speed"));
		info.px = 0;
		info.py = 0;
		groups.add(info);
		Group cooldownGroup = new Group();
		cooldownGroup.items.add("cooldowns");
		cooldownGroup.vertical = true;
		cooldownGroup.px = 0;
		cooldownGroup.py = 0.4f;
		groups.add(cooldownGroup);
		groups.add(eventsGroup());
		Group effectsGroup = new Group();
		effectsGroup.items.add("effects");
		effectsGroup.vertical = true;
		effectsGroup.px = 1;
		effectsGroup.py = 0;
		groups.add(effectsGroup);
		Group armorGroup = new Group();
		armorGroup.items.addAll(List.of("helmet", "chest", "legs", "boots"));
		armorGroup.vertical = true;
		armorGroup.px = 1;
		armorGroup.py = 0.55f;
		groups.add(items);
		groups.add(armorGroup);
		for (String id : List.of("scoreboard", "bossbar", "title")) groups.add(gameElement(id));
		groups.add(notificationsGroup());
	}

	private static Group eventsGroup() {
		Group g = new Group();
		g.items.add("events");
		g.vertical = true;
		g.px = 0;
		g.py = 0.62f;
		return g;
	}

	private List<Cell> eventCells(boolean editing) {
		List<Cell> cells = new ArrayList<>();
		for (String[] line : dev.aether.module.ModuleManager.EVENT_TIMERS.lines()) {
			cells.add(new Cell("events", CLOCK, line[0], line[1].isEmpty() ? 0xFFFFFFFF : 0xFFFFB020));
		}
		if (cells.isEmpty() && editing) cells.add(new Cell("events", new ItemStack(Items.CLOCK), dev.aether.ui.L.ui("hud.events", "Events"), 0xFF8A8F9C));
		return cells;
	}

	/** The client's messages: their own panels, so no background; at the left under the counters, clear of the screenshot preview. */
	private static Group notificationsGroup() {
		Group g = new Group();
		g.items.add("notifications");
		g.vertical = true;
		g.background = false;
		g.px = 0;
		g.py = 0.12f;
		return g;
	}

	/** A group holding the game's own scoreboard, boss bars or title, about where the game puts them. */
	private static Group gameElement(String id) {
		Group g = new Group();
		g.items.add(id);
		g.vertical = true;
		g.background = id.equals("scoreboard");
		g.px = id.equals("scoreboard") ? 1 : 0.5f;
		g.py = id.equals("scoreboard") ? 0.22f : id.equals("title") ? 0.35f : 0;
		return g;
	}

	/** The game shouldn't draw its own scoreboard. */
	public boolean replacesScoreboard() {
		return isEnabled() && !scoreboardMode.is("Vanilla");
	}

	public boolean replacesBossBars() {
		return isEnabled() && !bossBarMode.is("Vanilla");
	}

	public boolean replacesTitles() {
		return isEnabled() && !titleMode.is("Vanilla");
	}

	private List<Cell> gameCell(String id, ModeSetting mode, boolean editing) {
		if (!mode.is("Movable")) return List.of();
		// the player list opens over these, as it does over the game's own
		if (!editing && !id.equals("scoreboard") && mc.options.keyPlayerList.isDown()) return List.of();
		Custom custom = switch (id) {
			case "scoreboard" -> dev.aether.util.VanillaHud.scoreboard(editing);
			case "bossbar" -> dev.aether.util.VanillaHud.bossBars(editing);
			default -> dev.aether.util.VanillaHud.title(editing);
		};
		if (custom == null) return List.of();
		return List.of(new Cell(id, ItemStack.EMPTY, null, dev.aether.ui.L.ui("hud." + id, id), 0xFFFFFFFF, custom));
	}

	/** What stands for each counter; made once, they are asked for every tick. */
	private static final ItemStack TOTEM = new ItemStack(Items.TOTEM_OF_UNDYING), PEARL = new ItemStack(Items.ENDER_PEARL), GAPPLE = new ItemStack(Items.GOLDEN_APPLE),
			ARROW = new ItemStack(Items.ARROW), XP = new ItemStack(Items.EXPERIENCE_BOTTLE), CLOCK = new ItemStack(Items.CLOCK),
			HELMET = new ItemStack(Items.NETHERITE_HELMET), CHEST = new ItemStack(Items.NETHERITE_CHESTPLATE), LEGS = new ItemStack(Items.NETHERITE_LEGGINGS), BOOTS = new ItemStack(Items.NETHERITE_BOOTS);
	private static final java.util.Set<String> COUNTERS = java.util.Set.of("fps", "ping", "tps", "cps", "speed");

	private int count(Predicate<ItemStack> match) {
		var inv = mc.player.getInventory();
		int n = 0;
		for (int i = 0; i < inv.getContainerSize(); i++) {
			ItemStack s = inv.getItem(i);
			if (!s.isEmpty() && match.test(s)) n += s.getCount();
		}
		return n;
	}

	private Cell counter(String id, BoolSetting on, ItemStack icon, Predicate<ItemStack> match, int warnBelow, boolean editing) {
		if (!on.get()) return null;
		int n = count(match);
		if (n == 0 && hideEmpty.get() && !editing) return null;
		int color = n == 0 ? 0xFFFF4D5E : n < warnBelow ? 0xFFFFB020 : 0xFFFFFFFF;
		return new Cell(id, icon, String.valueOf(n), color);
	}

	private Cell armorCell(String id, EquipmentSlot slot, ItemStack placeholder, boolean editing) {
		if (!armor.get()) return null;
		ItemStack s = mc.player.getItemBySlot(slot);
		if (s.isEmpty() || !s.isDamageableItem()) return editing ? new Cell(id, placeholder, "--", 0xFF8A8F9C) : null;
		int pct = Math.round(100f * (s.getMaxDamage() - s.getDamageValue()) / s.getMaxDamage());
		int color = pct <= 15 ? 0xFFFF4D5E : pct <= 35 ? 0xFFFFB020 : 0xFF5FE0B8;
		return new Cell(id, s, pct + "%", color);
	}

	public boolean editInChat() {
		return editInChat.get();
	}

	/** Whether the vanilla effect icons (top right) should be left out. */
	public boolean hidesVanillaEffects() {
		return isEnabled() && effects.get() && hideVanillaEffects.get();
	}

	private static String roman(int n) {
		String[] r = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
		return n >= 0 && n < r.length ? r[n] : String.valueOf(n);
	}

	private List<Cell> effectCells(boolean editing) {
		List<Cell> cells = new ArrayList<>();
		if (!effects.get()) return cells;
		float tickrate = mc.level == null ? 20 : mc.level.tickRateManager().tickrate();
		boolean compact = effectStyle.is("Compact");
		// the one that runs out first on top; endless ones last
		List<net.minecraft.world.effect.MobEffectInstance> active = new ArrayList<>(mc.player.getActiveEffects());
		active.sort(java.util.Comparator.comparingInt(i -> i.isInfiniteDuration() ? Integer.MAX_VALUE : i.getDuration()));
		for (var inst : active) {
			if (!inst.showIcon()) continue;
			var effect = inst.getEffect();
			String name = compact ? "" : net.minecraft.network.chat.Component.translatable(effect.value().getDescriptionId()).getString();
			if (inst.getAmplifier() > 0) name += (compact ? "" : " ") + roman(inst.getAmplifier() + 1);
			String time = net.minecraft.world.effect.MobEffectUtil.formatDuration(inst, 1.0f, tickrate).getString();
			float bar = -1;
			if (effectBar.get() && !inst.isInfiniteDuration()) {
				int full = effectFull.merge(effect, inst.getDuration(), Math::max);
				bar = full <= 0 ? -1 : Math.min(1f, inst.getDuration() / (float) full);
			}
			boolean harmful = effect.value().getCategory() == net.minecraft.world.effect.MobEffectCategory.HARMFUL;
			int color = harmful ? 0xFFFF7A7A : 0xFFFFFFFF;
			// blink during the last 10 seconds
			if (!inst.isInfiniteDuration() && inst.getDuration() < 200 && (System.currentTimeMillis() / 400) % 2 == 0) color = 0xFFFFB020;
			cells.add(new Cell("effects", ItemStack.EMPTY, net.minecraft.client.gui.Gui.getMobEffectSprite(effect), name.isEmpty() ? time : name + "  " + time, color, null, bar));
		}
		if (cells.isEmpty() && editing) cells.add(new Cell("effects", new ItemStack(Items.POTION), dev.aether.ui.L.ui("hud.effects", "Effects"), 0xFF8A8F9C));
		return cells;
	}

	/** The element's cells (one, or one per active effect); empty when switched off / nothing to show. */
	@Override
	public void onTick() {
		double dx = mc.player.getX() - mc.player.xo, dz = mc.player.getZ() - mc.player.zo;
		speedValue = speedValue * 0.6 + Math.sqrt(dx * dx + dz * dz) * 20 * 0.4;
		effectFull.keySet().removeIf(e -> !mc.player.hasEffect(e));
		effectWarned.removeIf(e -> !mc.player.hasEffect(e));
		for (var inst : mc.player.getActiveEffects()) {
			var effect = inst.getEffect();
			// a re-applied effect starts a new, longer countdown
			if (inst.isInfiniteDuration() || inst.getDuration() > 100) {
				effectWarned.remove(effect);
				continue;
			}
			boolean good = effect.value().getCategory() == net.minecraft.world.effect.MobEffectCategory.BENEFICIAL;
			if (effects.get() && effectAlert.get() && good && inst.showIcon() && effectWarned.add(effect)) {
				dev.aether.util.Chat.ping(net.minecraft.sounds.SoundEvents.NOTE_BLOCK_PLING.value(), 1.6f);
			}
		}
	}

	/**
	 * The ping counter with its recent history as thin bars in front: drawn, not typed, since the HUD font has no
	 * block characters and the game's pixel font filled in for them.
	 */
	private record PingLine(float[] heights, String label, int color) implements Custom {
		private static final int BAR = 2, GAP = 1, TALL = 8;

		private int barsWidth() {
			return heights.length * (BAR + GAP) - GAP;
		}

		@Override
		public int width() {
			return barsWidth() + 4 + Draw.width(label) + 1;
		}

		@Override
		public int height() {
			return 16;
		}

		@Override
		public void draw(GuiGraphics g, int x, int y, boolean background) {
			boolean light = background && dev.aether.config.ConfigManager.THEME.light();
			int color = light && this.color == 0xFFFFFFFF ? dev.aether.config.ConfigManager.THEME.text() : this.color;
			int base = y + 13;
			Draw.begin(g);
			for (int i = 0; i < heights.length; i++) {
				int h = Math.max(1, Math.round(heights[i] * TALL));
				// older samples fade back, the newest is as bright as the number
				int alpha = 0x50 + (0xC0 - 0x50) * i / Math.max(1, heights.length - 1);
				int bx = x + i * (BAR + GAP);
				Draw.fill(g, bx, base - h, bx + BAR, base, (alpha << 24) | (color & 0xFFFFFF));
			}
			Draw.end(g);
			if (light) Draw.text(g, label, x + barsWidth() + 4, y + 5, color);
			else Draw.textShadow(g, label, x + barsWidth() + 4, y + 5, color);
		}
	}

	private static Cell text(String id, String text, int color) {
		return new Cell(id, ItemStack.EMPTY, null, text, color);
	}

	private Cell counterCell(String id) {
		return switch (id) {
			case "fps" -> fps.get() ? text(id, mc.getFps() + " FPS", 0xFFFFFFFF) : null;
			case "ping" -> {
				// in single player there is no network, so no ping worth showing
				if (!pingCounter.get() || mc.hasSingleplayerServer()) yield null;
				int ms = dev.aether.util.NetUtil.ping();
				String label = ms + " " + dev.aether.ui.L.ui("hud.ms", "ms");
				int color = ms < 80 ? 0xFF5FE0B8 : ms < 160 ? 0xFFFFB020 : 0xFFFF4D5E;
				float[] line = pingLine.get() ? dev.aether.util.ServerLag.pingHeights() : null;
				if (line == null) yield text(id, label, color);
				yield new Cell(id, ItemStack.EMPTY, null, label, color, new PingLine(line, label, color));
			}
			case "tps" -> {
				// in single player there is no lag worth showing
				if (!tpsCounter.get() || mc.hasSingleplayerServer() || !dev.aether.util.ServerLag.known()) yield null;
				int frozen = dev.aether.util.ServerLag.frozenSeconds();
				if (frozen > 0) yield text(id, dev.aether.ui.L.tr("aether.hud.server_frozen", "Server silent %s s", String.valueOf(frozen)), 0xFFFF4D5E);
				double tps = dev.aether.util.ServerLag.tps();
				yield text(id, String.format(java.util.Locale.ROOT, "TPS %.1f", tps), tps > 18.5 ? 0xFF5FE0B8 : tps > 14 ? 0xFFFFB020 : 0xFFFF4D5E);
			}
			case "cps" -> cps.get() ? text(id, "CPS " + dev.aether.util.Cps.left() + " | " + dev.aether.util.Cps.right(), 0xFFFFFFFF) : null;
			case "speed" -> speed.get() ? text(id, String.format("%.1f %s", speedValue, dev.aether.ui.L.ui("hud.bps", "b/s")), 0xFFFFFFFF) : null;
			default -> null;
		};
	}

	/**
	 * Everything of yours cooling down, vanilla or a server's custom item: the icon and name come from the item
	 * in your inventory that uses that cooldown group, the time from the length the server sent.
	 */
	/** The separate cooldowns HUD element is on screen. */
	public boolean showsCooldowns() {
		return isEnabled() && cooldowns.get();
	}

	public boolean readsChatCooldowns() {
		return chatCooldowns.get() && (isEnabled() && cooldowns.get() || dev.aether.module.ModuleManager.PEARL_TIMER.isEnabled());
	}

	private List<Cell> cooldownCells(boolean editing) {
		List<Cell> cells = new ArrayList<>();
		if (!cooldowns.get()) return cells;
		for (var e : dev.aether.util.Cooldowns.active().entrySet()) {
			ItemStack icon = dev.aether.util.Cooldowns.icon(e.getKey());
			if (icon.isEmpty()) {
				var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(e.getKey());
				icon = item.map(ItemStack::new).orElse(new ItemStack(Items.CLOCK));
			}
			String name = icon.is(Items.CLOCK) && !e.getKey().getPath().equals("clock") ? e.getKey().getPath() : icon.getHoverName().getString();
			if (name.length() > 22) name = name.substring(0, 21) + "...";
			float secs = e.getValue() / 1000f;
			int color = secs < 1 ? 0xFF5FE0B8 : 0xFFFFFFFF;
			cells.add(new Cell("cooldowns", icon.copyWithCount(1), null, name + "  " + (secs >= 10 ? String.format("%.0f", secs) : String.format("%.1f", secs)) + dev.aether.ui.L.ui("hud.sec", "s"), color));
		}
		if (cells.isEmpty() && editing) cells.add(new Cell("cooldowns", new ItemStack(Items.CLOCK), dev.aether.ui.L.ui("hud.cooldowns", "Cooldowns"), 0xFF8A8F9C));
		return cells;
	}

	public List<Cell> cells(String id, boolean editing) {
		if (id.equals("effects")) return effectCells(editing);
		if (id.equals("cooldowns")) return cooldownCells(editing);
		if (id.equals("events")) return eventCells(editing);
		if (id.equals("scoreboard")) return gameCell(id, scoreboardMode, editing);
		if (id.equals("bossbar")) return gameCell(id, bossBarMode, editing);
		if (id.equals("title")) return gameCell(id, titleMode, editing);
		if (id.equals("notifications")) {
			Custom toasts = dev.aether.util.Notify.element(editing);
			return toasts == null ? List.of() : List.of(new Cell(id, ItemStack.EMPTY, null, dev.aether.ui.L.ui("hud.notifications", "Notifications"), 0xFFFFFFFF, toasts));
		}
		if (COUNTERS.contains(id)) {
			Cell c = counterCell(id);
			return c == null ? List.of() : List.of(c);
		}
		Cell c = cell(id, editing);
		return c == null ? List.of() : List.of(c);
	}

	private Cell cell(String id, boolean editing) {
		return switch (id) {
			case "totems" -> counter(id, totems, TOTEM, s -> s.is(Items.TOTEM_OF_UNDYING), 2, editing);
			case "pearls" -> counter(id, pearls, PEARL, s -> s.is(Items.ENDER_PEARL), 4, editing);
			case "gapples" -> counter(id, gapples, GAPPLE, s -> s.is(Items.GOLDEN_APPLE) || s.is(Items.ENCHANTED_GOLDEN_APPLE), 4, editing);
			case "arrows" -> counter(id, arrows, ARROW, s -> s.is(Items.ARROW) || s.is(Items.SPECTRAL_ARROW) || s.is(Items.TIPPED_ARROW), 8, editing);
			case "xp" -> counter(id, xp, XP, s -> s.is(Items.EXPERIENCE_BOTTLE), 16, editing);
			case "helmet" -> armorCell(id, EquipmentSlot.HEAD, HELMET, editing);
			case "chest" -> armorCell(id, EquipmentSlot.CHEST, CHEST, editing);
			case "legs" -> armorCell(id, EquipmentSlot.LEGS, LEGS, editing);
			case "boots" -> armorCell(id, EquipmentSlot.FEET, BOOTS, editing);
			default -> null;
		};
	}

	public static boolean hasIcon(Cell c) {
		return c.sprite != null || !c.icon.isEmpty();
	}

	public static int cellWidth(Cell c) {
		if (c.custom != null) return c.custom.width();
		return (hasIcon(c) ? 17 : 0) + Draw.shadowedWidth(c.text) + 1;
	}

	/** Lays every non-empty group out for a screen of width x height. */
	public List<Box> layout(int width, int height, boolean editing) {
		List<Box> boxes = new ArrayList<>();
		if (mc.player == null) return boxes;
		for (Group g : groups) {
			List<Cell> cells = new ArrayList<>();
			for (String id : g.items) cells.addAll(cells(id, editing));
			if (cells.isEmpty()) continue;
			int pad = g.background ? 3 : 0;
			List<int[]> rects = new ArrayList<>();
			int cx = 0, cy = 0, innerW = 0, innerH = 0;
			for (Cell c : cells) {
				int cw = cellWidth(c);
				int ch = c.custom != null ? c.custom.height() : 16;
				rects.add(new int[]{cx, cy, cw, ch});
				if (g.vertical) {
					innerW = Math.max(innerW, cw);
					cy += ch + 2;
					innerH = cy - 2;
				} else {
					cx += cw + 5;
					innerW = cx - 5;
					innerH = Math.max(innerH, ch);
				}
			}
			int w = Math.round((innerW + pad * 2) * g.scale), h = Math.round((innerH + pad * 2) * g.scale);
			int x = toScreen(g.px, w, width), y = toScreen(g.py, h, height);
			ItemIcon[] icons = new ItemIcon[cells.size()];
			for (int i = 0; i < icons.length; i++) {
				Cell c = cells.get(i);
				if (c.custom == null && c.sprite == null && !c.icon.isEmpty()) icons[i] = new ItemIcon(c.icon);
			}
			boxes.add(new Box(g, x, y, w, h, pad, cells, rects, icons));
		}
		return boxes;
	}

	public void draw(GuiGraphics g, Box b) {
		Group group = b.group;
		g.pose().pushMatrix();
		g.pose().translate(b.x, b.y);
		g.pose().scale(group.scale, group.scale);
		float before = Draw.pixelScale;
		Draw.pixelScale *= group.scale;
		int iw = Math.round(b.w / group.scale), ih = Math.round(b.h / group.scale);
		boolean light = group.background && dev.aether.config.ConfigManager.THEME.light();
		Draw.begin(g);
		// on the light theme a group's background is white glass, dense enough for dark text over a bright world
		if (group.background) Draw.round(g, 0, 0, iw, ih, 3, light ? (Math.max(group.bgAlpha, 0xD8) << 24) | 0xF7F8FB : (group.bgAlpha << 24) | 0x0B0D14);
		for (int i = 0; i < b.cells.size(); i++) {
			Cell c = b.cells.get(i);
			if (c.custom != null || c.bar < 0) continue;
			int[] r = b.rects.get(i);
			int tx = b.pad + r[0] + (hasIcon(c) ? 17 : 0), y = b.pad + r[1], w = Draw.shadowedWidth(c.text);
			Draw.fill(g, tx, y + 15, tx + w, y + 16, light ? 0x20000000 : 0x50000000);
			Draw.fill(g, tx, y + 15, tx + Math.max(1, Math.round(w * c.bar)), y + 16, (c.color & 0xFFFFFF) | 0xE0000000);
		}
		Draw.end(g);
		for (int i = 0; i < b.cells.size(); i++) {
			Cell c = b.cells.get(i);
			int[] r = b.rects.get(i);
			int x = b.pad + r[0], y = b.pad + r[1];
			if (c.custom != null) {
				c.custom.draw(g, x, y, group.background);
				continue;
			}
			if (c.sprite != null) g.blitSprite(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, c.sprite, x, y, 16, 16);
			else if (b.icons[i] != null) b.icons[i].draw(g, x, y);
			int tx = x + (hasIcon(c) ? 17 : 0);
			// on white, plain text turns dark and warning colors a third darker, or mint and amber barely read
			if (light) Draw.text(g, c.text, tx, y + 5, c.color == 0xFFFFFFFF ? dev.aether.config.ConfigManager.THEME.text() : Draw.mix(c.color, 0xFF000000, 0.33f));
			else Draw.textShadow(g, c.text, tx, y + 5, c.color);
		}
		Draw.pixelScale = before;
		g.pose().popMatrix();
	}

	public void renderHud(GuiGraphics g) {
		if (!isEnabled() || mc.player == null || mc.screen instanceof HudEditorScreen) return;
		// what the HUD shows changes with the game's ticks, not with every frame: worked out once a tick, drawn every frame
		int w = g.guiWidth(), h = g.guiHeight(), tick = mc.player.tickCount;
		if (laidOut == null || tick != laidOutTick || w != laidOutW || h != laidOutH) {
			laidOut = layout(w, h, false);
			laidOutTick = tick;
			laidOutW = w;
			laidOutH = h;
		}
		for (Box b : laidOut) draw(g, b);
	}

	private List<Box> laidOut;
	private int laidOutTick, laidOutW, laidOutH;

	/** Puts every element that isn't in a group into one of its own (new elements, old configs). */
	public void normalize() {
		groups.removeIf(g -> g.items.isEmpty());
		// counters missing from an older layout go together into one row at the top left
		Group info = null;
		for (String id : List.of("fps", "ping", "tps", "cps", "speed")) {
			if (groups.stream().anyMatch(g -> g.items.contains(id))) continue;
			if (info == null) {
				info = new Group();
				groups.add(info);
			}
			info.items.add(id);
		}
		for (String id : ELEMENTS) {
			boolean placed = groups.stream().anyMatch(g -> g.items.contains(id));
			if (placed) continue;
			if (id.equals("events")) {
				groups.add(eventsGroup());
				continue;
			}
			if (List.of("scoreboard", "bossbar", "title").contains(id)) {
				groups.add(gameElement(id));
				continue;
			}
			if (id.equals("notifications")) {
				groups.add(notificationsGroup());
				continue;
			}
			Group g = new Group();
			g.items.add(id);
			g.vertical = id.equals("effects") || id.equals("cooldowns");
			g.px = id.equals("cooldowns") ? 0 : 1;
			g.py = id.equals("effects") ? 0 : id.equals("cooldowns") ? 0.4f : 0.3f;
			groups.add(g);
		}
	}

	@Override
	protected void saveExtra(JsonObject o) {
		JsonArray list = new JsonArray();
		for (Group g : groups) {
			JsonObject j = new JsonObject();
			JsonArray items = new JsonArray();
			g.items.forEach(items::add);
			j.add("items", items);
			j.addProperty("vertical", g.vertical);
			j.addProperty("background", g.background);
			j.addProperty("bgAlpha", g.bgAlpha);
			j.addProperty("scale", g.scale);
			j.addProperty("x", g.px);
			j.addProperty("y", g.py);
			list.add(j);
		}
		o.add("layout", list);
	}

	@Override
	protected void loadExtra(JsonObject o) {
		if (!o.has("layout")) {
			defaultLayout();
			return;
		}
		groups.clear();
		for (JsonElement e : o.getAsJsonArray("layout")) {
			JsonObject j = e.getAsJsonObject();
			Group g = new Group();
			for (JsonElement i : j.getAsJsonArray("items")) {
				String id = i.getAsString();
				if (List.of(ELEMENTS).contains(id) && groups.stream().noneMatch(x -> x.items.contains(id)) && !g.items.contains(id)) g.items.add(id);
			}
			g.vertical = j.has("vertical") && j.get("vertical").getAsBoolean();
			g.background = !j.has("background") || j.get("background").getAsBoolean();
			g.bgAlpha = j.has("bgAlpha") ? Math.max(0, Math.min(255, j.get("bgAlpha").getAsInt())) : 0x70;
			g.scale = j.has("scale") ? Math.max(0.5f, Math.min(3f, j.get("scale").getAsFloat())) : 1;
			g.px = j.has("x") ? Math.max(0, Math.min(1, j.get("x").getAsFloat())) : 1;
			g.py = j.has("y") ? Math.max(0, Math.min(1, j.get("y").getAsFloat())) : 1;
			groups.add(g);
		}
		normalize();
	}
}
