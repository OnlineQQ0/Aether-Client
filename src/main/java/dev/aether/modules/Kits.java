package dev.aether.modules;

import com.mojang.blaze3d.platform.NativeImage;
import dev.aether.AetherClient;
import dev.aether.kits.Arranger;
import dev.aether.kits.Carried;
import dev.aether.kits.Click;
import dev.aether.kits.Kit;
import dev.aether.kits.KitCheck;
import dev.aether.kits.KitCheck.Grade;
import dev.aether.kits.KitCheck.Lack;
import dev.aether.kits.KitCheck.Mark;
import dev.aether.kits.KitPlan;
import dev.aether.kits.KitShelf;
import dev.aether.kits.Likeness;
import dev.aether.kits.Pockets;
import dev.aether.config.ConfigManager;
import dev.aether.mixin.AbstractContainerScreenAccessor;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.ui.Draw;
import dev.aether.ui.ItemCard;
import dev.aether.ui.ItemIcon;
import dev.aether.ui.KitPanel;
import dev.aether.ui.L;
import dev.aether.ui.WindowSkin;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleResourceReloadListener;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Saved sets of what one wears and carries. With one chosen, the inventory shows what is missing and what lies in the
 * wrong slot, an open chest shows what to take, and a button puts things where they belong with ordinary clicks.
 */
public class Kits extends Module {
	public static final int MISSING = 0xFFD98A8A, DIFFERENT = 0xFFDDB982, TAKE = 0xFF7CC9AE;

	private final NumberSetting pause = number("pause", "Pause between clicks", 3, 1, 10, 1, " ticks");
	private final BoolSetting chests = bool("chests", "Highlight in chests", true);

	private final KitShelf shelf = new KitShelf();
	private KitCheck check;
	private Arranger arranger;
	private String failure;
	private int failureTicks;
	/** Goes up with everything the panel shows. */
	private int revision;

	/** An edge around a slot, a wash of its colour over what is to be taken, and what belongs in it when it is empty. */
	private record SlotMark(int x, int y, int color, boolean lit, ItemStack missing, ItemIcon ghost) {
	}

	private final List<SlotMark> marks = new ArrayList<>();
	/** Tooltip lines by the very stack that lies in the slot. */
	private final Map<ItemStack, Component> notes = new IdentityHashMap<>();
	private AbstractContainerScreen<?> looked;
	private ItemStack[] seen = new ItemStack[0];
	private int[] seenCounts = new int[0];
	/** The colour of an empty slot in the current resource pack, for covering what isn't there. */
	private volatile int slotColor = 0x8B8B8B;

	public Kits() {
		super("kits", "Kits", "Shows what a saved kit lacks and puts it in order", Category.PLAYER, "backpack");
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (!isEnabled() || !inGame() || !(screen instanceof InventoryScreen inventory) || mc.player.hasInfiniteMaterials()) return;
			KitPanel.attach(this, inventory);
			look(inventory);
		});
		ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> {
			Component note = notes.isEmpty() ? null : notes.get(stack);
			if (note != null) lines.add(note);
		});
		ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(new SlotColor());
	}

	public KitShelf shelf() {
		return shelf;
	}

	/** What the chosen kit lacks. */
	public List<Lack> lacks() {
		return check == null ? List.of() : check.lacks();
	}

	public int revision() {
		return revision;
	}

	public String failure() {
		return failure;
	}

	// ------------------------------------------------------------------ the kits themselves

	public void saveNew() {
		shelf.add(Kit.of(shelf.freeName(L.tr("aether.kits.name", "Kit %s")), mc.player.getInventory(), mc.level.registryAccess()));
		lookAgain();
	}

	public void saveOver(Kit kit) {
		kit.save(mc.player.getInventory(), mc.level.registryAccess());
		shelf.save();
		lookAgain();
	}

	public void rename(Kit kit, String name) {
		if (!name.isBlank()) kit.name = name.strip();
		shelf.save();
		revision++;
	}

	public void delete(Kit kit) {
		shelf.remove(kit);
		lookAgain();
	}

	/** The chosen one again means none. */
	public void choose(Kit kit) {
		shelf.choose(kit == shelf.chosen() ? null : kit);
		lookAgain();
	}

	private void lookAgain() {
		revision++;
		if (looked != null && mc.screen == looked) look(looked);
	}

	// ------------------------------------------------------------------ arranging

	public boolean arranging() {
		return arranger != null;
	}

	public boolean canArrange() {
		return check != null && check.anythingToMove() && mc.player.containerMenu.getCarried().isEmpty();
	}

	public void arrange(InventoryScreen screen) {
		Kit kit = shelf.chosen();
		if (kit == null || arranger != null || !canArrange()) return;
		ItemStack[] want = kit.items(mc.level.registryAccess());
		failure = null;
		arranger = new Arranger(screen, pockets -> KitPlan.clicks(new KitCheck(want, pockets, Carried.locked(mc.player))), pause.intValue());
		revision++;
	}

	/** Whatever the player does in the inventory ends the arranging; true if there was something to end. */
	public boolean interrupt() {
		if (arranger == null) return false;
		arranger = null;
		revision++;
		return true;
	}

	@Override
	public void onTick() {
		if (arranger != null) {
			arranger.tick();
			if (arranger.finished()) {
				failure = arranger.failure();
				failureTicks = 80;
				arranger = null;
				revision++;
			}
		}
		if (failure != null && --failureTicks <= 0) {
			failure = null;
			revision++;
		}
		AbstractContainerScreen<?> screen = screen();
		if (screen == null) forget();
		else if (screen != looked || changed(screen)) look(screen);
	}

	@Override
	public void onDisable() {
		interrupt();
		forget();
	}

	// ------------------------------------------------------------------ what lies where

	private AbstractContainerScreen<?> screen() {
		if (!(mc.screen instanceof AbstractContainerScreen<?> screen) || screen instanceof CreativeModeInventoryScreen || shelf.chosen() == null) return null;
		return screen instanceof InventoryScreen || chests.get() ? screen : null;
	}

	private void forget() {
		if (looked == null) return;
		looked = null;
		check = null;
		marks.clear();
		notes.clear();
		seen = new ItemStack[0];
	}

	/** The game puts new stacks into slots or changes their counts; nothing else is of interest here. */
	private boolean changed(AbstractContainerScreen<?> screen) {
		List<Slot> slots = screen.getMenu().slots;
		if (slots.size() != seen.length) return true;
		for (int i = 0; i < seen.length; i++) {
			ItemStack stack = slots.get(i).getItem();
			if (stack != seen[i] || stack.getCount() != seenCounts[i]) return true;
		}
		// what is worn isn't on a chest's screen, but it hardly changes while one is open
		return false;
	}

	private void look(AbstractContainerScreen<?> screen) {
		revision++;
		looked = screen;
		List<Slot> slots = screen.getMenu().slots;
		if (seen.length != slots.size()) {
			seen = new ItemStack[slots.size()];
			seenCounts = new int[slots.size()];
		}
		for (int i = 0; i < seen.length; i++) {
			seen[i] = slots.get(i).getItem();
			seenCounts[i] = seen[i].getCount();
		}
		marks.clear();
		notes.clear();
		Kit kit = shelf.chosen();
		if (kit == null) {
			check = null;
			return;
		}
		ItemStack[] want = kit.items(mc.level.registryAccess());
		check = new KitCheck(want, Carried.now(mc.player), Carried.locked(mc.player));
		if (screen instanceof InventoryScreen) markOwn(slots, want);
		else markWanted(slots);
	}

	private void markOwn(List<Slot> slots, ItemStack[] want) {
		for (int slot = 0; slot < Pockets.SIZE; slot++) {
			Slot place = slots.get(Click.menuSlot(slot));
			String note = check.note(slot);
			Mark mark = check.mark(slot);
			if (note != null) note(place.getItem(), note, mark == Mark.DIFFERENT);
			if (mark == Mark.NONE) continue;
			int edge = switch (mark) {
				case MISSING -> MISSING;
				case SHORT -> Draw.withAlpha(MISSING, 0xA0);
				case DIFFERENT -> DIFFERENT;
				default -> place.hasItem() ? ConfigManager.THEME.accent(0xA0) : 0;
			};
			ItemIcon ghost = place.hasItem() ? null : new ItemIcon(want[slot]);
			marks.add(new SlotMark(place.x, place.y, edge, false, want[slot], ghost));
		}
	}

	/** Lights as many stacks as it takes, the biggest first, or the closest stand-in when the thing itself isn't there. */
	private void markWanted(List<Slot> slots) {
		List<Slot> offered = new ArrayList<>();
		for (Slot slot : slots) if (!(slot.container instanceof Inventory) && slot.hasItem() && slot.isActive()) offered.add(slot);
		offered.sort(Comparator.comparingInt(slot -> -slot.getItem().getCount()));
		for (Lack lack : check.lacks()) {
			int needed = lack.amount();
			for (int i = 0; i < offered.size() && needed > 0; i++) {
				Slot slot = offered.get(i);
				if (Likeness.of(lack.want(), slot.getItem()) < Likeness.SAME) continue;
				needed -= slot.getItem().getCount();
				marks.add(new SlotMark(slot.x, slot.y, TAKE, true, null, null));
				offered.remove(i--);
			}
			if (lack.grade() != Grade.MISSING || needed < lack.amount()) continue;
			Slot standIn = Likeness.closest(lack.want(), offered, Slot::getItem);
			if (standIn == null) continue;
			marks.add(new SlotMark(standIn.x, standIn.y, DIFFERENT, true, null, null));
			note(standIn.getItem(), Likeness.difference(lack.want(), standIn.getItem()), true);
			offered.remove(standIn);
		}
	}

	private void note(ItemStack stack, String text, boolean different) {
		notes.put(stack, different ? Component.literal(text).withColor(DIFFERENT & 0xFFFFFF) : Component.literal(text).withStyle(ChatFormatting.GRAY));
	}

	/** Called with the slots drawn and the origin at the window's corner. */
	public void drawMarks(GuiGraphics g, AbstractContainerScreen<?> screen, int mouseX, int mouseY) {
		if (screen != looked || marks.isEmpty()) return;
		for (SlotMark mark : marks) if (mark.ghost != null) mark.ghost.draw(g, mark.x, mark.y);
		Draw.pixelScale = (float) mc.getWindow().getGuiScale();
		Draw.fade = 1;
		Draw.begin(g);
		for (SlotMark mark : marks) {
			if (mark.ghost != null) Draw.fill(g, mark.x, mark.y, mark.x + 16, mark.y + 16, 0xB0000000 | (ItemWindows.shown() ? WindowSkin.cell() & 0xFFFFFF : slotColor));
			Draw.slotMark(g, mark.x, mark.y, mark.color, mark.lit);
		}
		Draw.end(g);
		if (!screen.getMenu().getCarried().isEmpty()) return;
		var window = (AbstractContainerScreenAccessor) screen;
		int x = mouseX - window.aether$left(), y = mouseY - window.aether$top();
		for (SlotMark mark : marks) {
			if (mark.ghost != null && Draw.inside(x, y, mark.x - 1, mark.y - 1, mark.x + 17, mark.y + 17)) tooltip(g, mark.missing, null, mouseX, mouseY);
		}
	}

	/** The game's own tooltip for something that isn't there. */
	public static void tooltip(GuiGraphics g, ItemStack stack, String note, int x, int y) {
		List<Component> lines = Screen.getTooltipFromItem(mc, stack);
		if (note != null) lines.add(Component.literal(note).withColor(DIFFERENT & 0xFFFFFF));
		ItemCard.about(stack);
		g.setTooltipForNextFrame(mc.font, lines, stack.getTooltipImage(), x, y);
		ItemCard.about(null);
	}

	/** Reads the colour of an empty slot from the inventory picture along with the other resources. */
	private final class SlotColor implements SimpleResourceReloadListener<Integer> {
		@Override
		public Identifier getFabricId() {
			return Identifier.fromNamespaceAndPath(AetherClient.MOD_ID, "slot_color");
		}

		@Override
		public CompletableFuture<Integer> load(ResourceManager manager, Executor executor) {
			return CompletableFuture.supplyAsync(() -> {
				try (InputStream in = manager.open(AbstractContainerScreen.INVENTORY_LOCATION); NativeImage picture = NativeImage.read(in)) {
					int scale = Math.max(1, picture.getWidth() / 256);
					return picture.getPixel(16 * scale, 92 * scale) & 0xFFFFFF;
				} catch (IOException e) {
					AetherClient.LOG.warn("Kits: the inventory picture could not be read: {}", e.toString());
					return 0x8B8B8B;
				}
			}, executor);
		}

		@Override
		public CompletableFuture<Void> apply(Integer color, ResourceManager manager, Executor executor) {
			slotColor = color;
			return CompletableFuture.completedFuture(null);
		}
	}
}
