package dev.aether.util;

import dev.aether.mixin.MultiPlayerGameModeAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;

import java.util.function.Predicate;

/**
 * Inventory helpers. Slot numbers are {@link net.minecraft.world.entity.player.Inventory} indices
 * (0-8 hotbar, 9-35 main) unless a method says it takes an {@code InventoryMenu} slot.
 */
public final class InventoryUtil {
	public static final int OFFHAND_MENU_SLOT = 45;
	public static final int OFFHAND_SWAP_BUTTON = 40;

	private InventoryUtil() {
	}

	private static Minecraft mc() {
		return Minecraft.getInstance();
	}

	public static int findHotbar(Predicate<ItemStack> filter) {
		LocalPlayer player = mc().player;
		int selected = player.getInventory().getSelectedSlot();
		if (filter.test(player.getInventory().getItem(selected))) return selected;
		for (int i = 0; i < 9; i++) if (filter.test(player.getInventory().getItem(i))) return i;
		return -1;
	}

	public static int findMain(Predicate<ItemStack> filter) {
		LocalPlayer player = mc().player;
		for (int i = 9; i < 36; i++) if (filter.test(player.getInventory().getItem(i))) return i;
		return -1;
	}

	/** Inventory index (0-35) to InventoryMenu slot. */
	public static int toMenuSlot(int inventorySlot) {
		return inventorySlot < 9 ? 36 + inventorySlot : inventorySlot;
	}

	public static int armorMenuSlot(EquipmentSlot slot) {
		return switch (slot) {
			case HEAD -> 5;
			case CHEST -> 6;
			case LEGS -> 7;
			case FEET -> 8;
			default -> -1;
		};
	}

	/** Sends the selected hotbar slot to the server right now instead of on the next tick. */
	public static void syncSelectedSlot() {
		if (mc().gameMode != null) ((MultiPlayerGameModeAccessor) mc().gameMode).aether$ensureHasSentCarriedItem();
	}

	public static void select(int hotbarSlot) {
		LocalPlayer player = mc().player;
		if (player.getInventory().getSelectedSlot() == hotbarSlot) return;
		player.getInventory().setSelectedSlot(hotbarSlot);
		syncSelectedSlot();
	}

	/** Swaps an InventoryMenu slot with a hotbar slot (the vanilla number-key swap). Works without the inventory open. */
	public static void swapWithHotbar(int menuSlot, int hotbarSlotOrOffhandButton) {
		LocalPlayer player = mc().player;
		mc().gameMode.handleInventoryMouseClick(player.inventoryMenu.containerId, menuSlot, hotbarSlotOrOffhandButton, ClickType.SWAP, player);
		Resync.closeIfNoScreen(player.inventoryMenu.containerId);
	}

	/** The hotbar slot next to the selected one, used as a temporary home for items pulled out of the inventory. */
	public static int neighbourSlot() {
		int selected = mc().player.getInventory().getSelectedSlot();
		return selected == 8 ? 7 : selected + 1;
	}

	/**
	 * Uses the first matching item and puts everything back: hotbar items are selected and reselected,
	 * inventory items are swapped into the neighbouring hotbar slot and swapped back afterwards.
	 *
	 * @return false if no matching item was found or it is on cooldown.
	 */
	public static boolean useFromAnywhere(Predicate<ItemStack> filter, boolean allowOffhand) {
		LocalPlayer player = mc().player;
		if (player == null || mc().gameMode == null || player.isSpectator()) return false;

		if (allowOffhand && filter.test(player.getOffhandItem())) {
			if (onCooldown(player.getOffhandItem())) return false;
			mc().gameMode.useItem(player, InteractionHand.OFF_HAND);
			return true;
		}

		int previous = player.getInventory().getSelectedSlot();
		int hotbar = findHotbar(filter);
		if (hotbar >= 0) {
			if (onCooldown(player.getInventory().getItem(hotbar))) return false;
			select(hotbar);
			mc().gameMode.useItem(player, InteractionHand.MAIN_HAND);
			select(previous);
			return true;
		}

		int main = findMain(filter);
		if (main < 0 || onCooldown(player.getInventory().getItem(main))) return false;
		int temp = neighbourSlot();
		swapWithHotbar(main, temp);
		select(temp);
		mc().gameMode.useItem(player, InteractionHand.MAIN_HAND);
		select(previous);
		swapWithHotbar(main, temp);
		return true;
	}

	/** Brings a matching item into the hotbar (if needed) and selects it. Returns the slot or -1. */
	public static int bringToHand(Predicate<ItemStack> filter) {
		int hotbar = findHotbar(filter);
		if (hotbar >= 0) {
			select(hotbar);
			return hotbar;
		}
		int main = findMain(filter);
		if (main < 0) return -1;
		int selected = mc().player.getInventory().getSelectedSlot();
		swapWithHotbar(main, selected);
		syncSelectedSlot();
		return selected;
	}

	/** Moves a matching item into the offhand. */
	public static boolean moveToOffhand(Predicate<ItemStack> filter) {
		LocalPlayer player = mc().player;
		if (filter.test(player.getOffhandItem())) return true;
		int slot = findHotbar(filter);
		if (slot < 0) slot = findMain(filter);
		if (slot < 0) return false;
		swapWithHotbar(toMenuSlot(slot), OFFHAND_SWAP_BUTTON);
		return true;
	}

	/** Equips a matching wearable item into the armor slot it belongs to (swapping out what was there). */
	public static boolean equip(Predicate<ItemStack> filter) {
		LocalPlayer player = mc().player;
		int slot = findHotbar(filter);
		if (slot < 0) slot = findMain(filter);
		if (slot < 0) return false;
		ItemStack stack = player.getInventory().getItem(slot);
		EquipmentSlot target = player.getEquipmentSlotForItem(stack);
		int armorSlot = armorMenuSlot(target);
		if (armorSlot < 0) return target == EquipmentSlot.OFFHAND && moveToOffhand(filter);
		if (slot < 9) {
			swapWithHotbar(armorSlot, slot);
		} else {
			int temp = neighbourSlot();
			swapWithHotbar(slot, temp);
			swapWithHotbar(armorSlot, temp);
			swapWithHotbar(slot, temp);
		}
		return true;
	}

	public static boolean onCooldown(ItemStack stack) {
		return !stack.isEmpty() && mc().player.getCooldowns().isOnCooldown(stack);
	}
}
