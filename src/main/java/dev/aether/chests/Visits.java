package dev.aether.chests;

import dev.aether.util.WindowTitle;
import it.unimi.dsi.fastutil.objects.Object2IntLinkedOpenCustomHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Tells the containers the player opens in the world from the menus servers make out of the same windows, and takes down
 * what lies in one when it closes, whoever closes it.
 */
public final class Visits {
	/** A window that opens later than this after a click at a block has nothing to do with it. */
	private static final long PATIENCE = 2000;
	private static final String GAME_TITLE = "container.", ENDER_CHEST_TITLE = "container.enderchest";

	/** A click at a container whose window hasn't come yet. */
	private record Click(BlockPos pos, ClientLevel level, long at) {
	}

	/** An open container. */
	private static final class Visit {
		final AbstractContainerMenu menu;
		final WorldMemory memory;
		final ContainerKind kind;
		final String dimension;
		final List<BlockPos> blocks;
		/** The window opens empty; what is in it comes after. */
		boolean filled;

		Visit(AbstractContainerMenu menu, WorldMemory memory, ContainerKind kind, String dimension, List<BlockPos> blocks) {
			this.menu = menu;
			this.memory = memory;
			this.kind = kind;
			this.dimension = dimension;
			this.blocks = blocks;
		}

		Place place() {
			var counts = new Object2IntLinkedOpenCustomHashMap<ItemStack>(Stacks.ALIKE);
			for (Slot slot : menu.slots) if (isOwn(slot) && slot.hasItem()) counts.addTo(slot.getItem(), slot.getItem().getCount());
			List<Place.Pile> piles = new ArrayList<>(counts.size());
			counts.object2IntEntrySet().forEach(entry -> piles.add(new Place.Pile(entry.getKey().copyWithCount(1), entry.getIntValue())));
			return new Place(kind, dimension, blocks, System.currentTimeMillis(), piles);
		}
	}

	private final Minecraft mc = Minecraft.getInstance();
	/** In the order the server answers them: with a slow one a held button clicks again before the first window comes. */
	private final ArrayDeque<Click> clicks = new ArrayDeque<>();
	private Visit visit;

	/** Not one of the player's own slots below. */
	private static boolean isOwn(Slot slot) {
		return !(slot.container instanceof Inventory);
	}

	public void onUse(Player player, BlockPos pos) {
		boolean handsFull = !player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty();
		// sneaking with something in hand puts it down beside the chest instead of opening it
		boolean opens = !(player.isSecondaryUseActive() && handsFull) && ContainerKind.of(mc.level.getBlockState(pos)) != null;
		if (!opens) {
			forgetUse();
			return;
		}
		dropLate();
		clicks.add(new Click(pos.immutable(), mc.level, Util.getMillis()));
	}

	private void dropLate() {
		clicks.removeIf(click -> click.level != mc.level || Util.getMillis() - click.at >= PATIENCE);
	}

	/** The player did something else that may open a window. */
	public void forgetUse() {
		clicks.clear();
	}

	/** A window opened, or was laid out anew. Tells the blocks when it is a container that was just used, else null. */
	public List<BlockPos> onOpen(AbstractContainerScreen<?> screen, WorldMemory memory) {
		AbstractContainerMenu menu = screen.getMenu();
		// the player's own inventory opens without the server, and has as many slots beside the Inventory's as a hopper
		if (menu.containerId == 0 || visit != null && visit.menu == menu) return null;
		finish();
		dropLate();
		Click click = clicks.poll();
		if (click == null || memory == null) return null;
		BlockPos pos = click.pos;
		BlockState state = mc.level.getBlockState(pos);
		ContainerKind kind = ContainerKind.of(state);
		int slots = 0;
		for (Slot slot : menu.slots) if (isOwn(slot)) slots++;
		if (kind == null || !kind.fits(state, slots) || !isOwnTitle(screen.getTitle(), kind)) return null;
		List<BlockPos> standsOn = ContainerKind.isDouble(state) ? List.of(pos, ChestBlock.getConnectedBlockPos(pos, state)) : List.of(pos);
		// another one was clicked meanwhile: whose window this is can't be told, the first may have stayed shut
		for (Click later : clicks) if (!standsOn.contains(later.pos)) return null;
		List<BlockPos> blocks = kind == ContainerKind.ENDER_CHEST ? List.of() : standsOn;
		visit = new Visit(menu, memory, kind, blocks.isEmpty() ? null : Place.dimension(mc.level), blocks);
		return blocks;
	}

	/** The game's title for a block or a name given on an anvil. Colours, fonts and pictures are the work of plugins. */
	private static boolean isOwnTitle(Component title, ContainerKind kind) {
		if (!(title.getContents() instanceof TranslatableContents words)) return isPlain(title);
		boolean ender = words.getKey().equals(ENDER_CHEST_TITLE);
		return title.getStyle().equals(Style.EMPTY) && words.getKey().startsWith(GAME_TITLE) && ender == (kind == ContainerKind.ENDER_CHEST);
	}

	private static boolean isPlain(Component title) {
		if (!title.getStyle().equals(Style.EMPTY) || !(title.getContents() instanceof PlainTextContents words)) return false;
		if (words.text().codePoints().anyMatch(c -> c == '§' || WindowTitle.isPicture(c))) return false;
		for (Component part : title.getSiblings()) if (!isPlain(part)) return false;
		return true;
	}

	public void onContents(int containerId) {
		if (visit != null && visit.menu.containerId == containerId) visit.filled = true;
	}

	/** The menu of the open container, or null. */
	public AbstractContainerMenu open() {
		return visit == null ? null : visit.menu;
	}

	/** Collects the slots of the open container with something that is wanted. */
	public void collect(Predicate<ItemStack> wanted, List<Slot> into) {
		if (visit == null) return;
		for (Slot slot : visit.menu.slots) if (isOwn(slot) && slot.hasItem() && wanted.test(slot.getItem())) into.add(slot);
	}

	public void tick() {
		if (visit != null && mc.player.containerMenu != visit.menu) finish();
	}

	/** Takes down what is in the open container so far. */
	public void note() {
		if (visit != null && visit.filled) visit.memory.remember(visit.place());
	}

	public void finish() {
		note();
		visit = null;
	}
}
