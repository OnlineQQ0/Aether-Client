package dev.aether.modules;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.aether.input.Bind;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.util.InventoryUtil;
import com.mojang.serialization.JsonOps;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.RegistryOps;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * User defined rules: item → where to put it (main hand / offhand) → what to do (use once, hold, rapid,
 * just move it, equip) → optional sneak while using → optional put everything back afterwards.
 * Example: "totem → offhand, sneak + use, return" or "pearl → main hand, use, return".
 */
public class FastUse extends Module {
	public enum Action {
		USE("Use once", "Right-clicks once with the item"),
		HOLD("Hold to use", "Keeps right-click held while the bind is held (food, bows, shields)"),
		RAPID("Rapid use", "Right-clicks every tick while the bind is held"),
		SELECT("Move to hand", "Puts the item in the chosen hand; with Put back, press again to return everything"),
		EQUIP("Equip", "Puts the item on (armor, elytra, heads)");

		public final String label;
		public final String hint;

		Action(String label, String hint) {
			this.label = label;
			this.hint = hint;
		}

		public boolean uses() {
			return this == USE || this == HOLD || this == RAPID;
		}

		public boolean canReturn() {
			return uses() || this == SELECT;
		}
	}

	public static class Entry {
		public Item item = Items.AIR;
		public Action action = Action.USE;
		public boolean offhand;
		public boolean sneak;
		public boolean returnAfter = true;
		public int bind = Bind.NONE;
		public boolean enabled = true;
		/** Only this exact item (name, enchantments, head skin...), not any item of the type. Needs a template. */
		public boolean exact;
		/** With exact: if the exact item is gone, take any item of the type instead. */
		public boolean fallback;

		// the picked item with all its data; kept as JSON because enchantments etc. need the world's registries
		private JsonElement templateJson;
		private ItemStack template;
		private Object decodedFor;

		public void setTemplate(ItemStack stack) {
			item = stack.getItem();
			template = stack.copyWithCount(1);
			Minecraft mc = Minecraft.getInstance();
			decodedFor = mc.level == null ? null : mc.level.registryAccess();
			templateJson = mc.level == null ? null : ItemStack.CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, mc.level.registryAccess()), template).result().orElse(null);
			exact = templateJson != null;
		}

		public void clearTemplate() {
			template = null;
			templateJson = null;
			exact = false;
		}

		public boolean hasTemplate() {
			return templateJson != null;
		}

		/** The exact picked item, or null if there is none or it can't be read in the current world. */
		public ItemStack template() {
			if (templateJson == null) return null;
			Minecraft mc = Minecraft.getInstance();
			if (mc.level == null) return template;
			if (decodedFor != mc.level.registryAccess()) {
				decodedFor = mc.level.registryAccess();
				template = ItemStack.CODEC.parse(RegistryOps.create(JsonOps.INSTANCE, mc.level.registryAccess()), templateJson).result().orElse(null);
			}
			return template;
		}

		/** What to show in the menu: the exact item when known. */
		public ItemStack display() {
			ItemStack t = template();
			return t != null ? t : new ItemStack(item);
		}

		public Predicate<ItemStack> typeMatcher() {
			Item target = item;
			return s -> !s.isEmpty() && s.is(target);
		}

		public Predicate<ItemStack> matcher() {
			ItemStack t = exact ? template() : null;
			if (t == null) return typeMatcher();
			return s -> sameItem(s, t);
		}

		JsonObject save() {
			JsonObject o = new JsonObject();
			o.addProperty("item", BuiltInRegistries.ITEM.getKey(item).toString());
			if (templateJson != null) o.add("stack", templateJson);
			o.addProperty("exact", exact);
			o.addProperty("fallback", fallback);

			o.addProperty("action", action.name());
			o.addProperty("offhand", offhand);
			o.addProperty("sneak", sneak);
			o.addProperty("return", returnAfter);
			o.addProperty("bind", bind);
			o.addProperty("enabled", enabled);
			return o;
		}

		static Entry load(JsonObject o) {
			Entry e = new Entry();
			Identifier id = Identifier.tryParse(o.get("item").getAsString());
			if (id != null) e.item = BuiltInRegistries.ITEM.getValue(id);
			String action = o.has("action") ? o.get("action").getAsString() : "USE";
			switch (action) {
				// formats from older versions
				case "OFFHAND" -> {
					e.action = Action.SELECT;
					e.offhand = true;
				}
				default -> {
					try {
						e.action = Action.valueOf(action);
					} catch (IllegalArgumentException ignored) {
					}
				}
			}
			if (o.has("offhand")) e.offhand = o.get("offhand").getAsBoolean();
			e.sneak = o.has("sneak") && o.get("sneak").getAsBoolean();
			e.returnAfter = !o.has("return") || o.get("return").getAsBoolean();
			e.bind = o.has("bind") ? o.get("bind").getAsInt() : Bind.NONE;
			e.enabled = !o.has("enabled") || o.get("enabled").getAsBoolean();
			if (o.has("stack")) e.templateJson = o.get("stack");
			e.exact = e.templateJson != null && o.has("exact") && o.get("exact").getAsBoolean();
			e.fallback = o.has("fallback") && o.get("fallback").getAsBoolean();
			return e;
		}
	}

	/** Same item and data, ignoring durability and stack size, so a worn-down copy still counts. */
	public static boolean sameItem(ItemStack a, ItemStack b) {
		if (a.isEmpty() || !a.is(b.getItem())) return false;
		ItemStack x = a.copyWithCount(1), y = b.copyWithCount(1);
		for (ItemStack s : new ItemStack[]{x, y}) {
			s.remove(DataComponents.DAMAGE);
			s.remove(DataComponents.REPAIR_COST);
		}
		return ItemStack.isSameItemSameComponents(x, y);
	}

	/** Where an item was moved from, so it can be moved back. */
	private record Placement(InteractionHand hand, int previousSelected, int swappedMenuSlot, int swapButton) {
	}

	public final List<Entry> entries = new ArrayList<>();

	private Entry holding;
	private int holdingBind = Bind.NONE;
	private Placement holdingPlacement;
	private Placement pendingRestore;
	private int restoreIn = -1;
	/** "Move to hand" rules that are currently in hand, so a second press puts things back. */
	private final java.util.Map<Entry, Placement> selected = new java.util.IdentityHashMap<>();

	public FastUse() {
		super("fast_use", "FastUse", "Bind any item to an action", Category.PLAYER, "bolt");
	}

	@Override
	public boolean onBindPressed(int bind) {
		if (!inGame() || holding != null || mc.player.isSpectator()) return false;
		for (Entry e : entries) {
			if (!e.enabled || e.bind != bind || e.item == Items.AIR) continue;
			run(e, bind);
			return true;
		}
		return false;
	}

	private void run(Entry e, int bind) {
		Predicate<ItemStack> m = e.matcher();
		if (e.exact && e.fallback && !present(m)) m = e.typeMatcher();
		switch (e.action) {
			case EQUIP -> InventoryUtil.equip(m);
			case SELECT -> toggleSelect(e, m);
			case USE -> {
				Placement p = place(m, e.offhand);
				if (p == null) return;
				if (InventoryUtil.onCooldown(mc.player.getItemInHand(p.hand))) {
					if (e.returnAfter) restore(p);
					return;
				}
				if (e.sneak) sendSneak(true);
				click(p.hand);
				if (e.sneak) sendSneak(false);
				if (e.returnAfter) restore(p);
			}
			case HOLD, RAPID -> {
				Placement p = place(m, e.offhand);
				if (p == null) return;
				holding = e;
				holdingBind = bind;
				holdingPlacement = p;
				if (e.sneak) mc.options.keyShift.setDown(true);
				if (e.action == Action.HOLD) {
					if (p.hand == InteractionHand.MAIN_HAND) mc.options.keyUse.setDown(true);
					else mc.gameMode.useItem(mc.player, InteractionHand.OFF_HAND);
				} else {
					click(p.hand);
				}
			}
		}
	}

	private void toggleSelect(Entry e, Predicate<ItemStack> m) {
		Placement previous = selected.remove(e);
		if (previous != null && e.returnAfter && m.test(mc.player.getItemInHand(previous.hand))) {
			restore(previous);
			return;
		}
		Placement p = place(m, e.offhand);
		if (p != null && e.returnAfter) selected.put(e, p);
	}

	private boolean present(Predicate<ItemStack> m) {
		var inv = mc.player.getInventory();
		for (int i = 0; i < inv.getContainerSize(); i++) {
			if (m.test(inv.getItem(i))) return true;
		}
		return false;
	}

	/** Puts a matching item into the requested hand. Returns null if there is none. */
	private Placement place(Predicate<ItemStack> m, boolean offhand) {
		LocalPlayer player = mc.player;
		int selected = player.getInventory().getSelectedSlot();
		if (offhand) {
			if (m.test(player.getOffhandItem())) return new Placement(InteractionHand.OFF_HAND, selected, -1, 0);
			int slot = InventoryUtil.findHotbar(m);
			if (slot < 0) slot = InventoryUtil.findMain(m);
			if (slot < 0) return null;
			int menuSlot = InventoryUtil.toMenuSlot(slot);
			InventoryUtil.swapWithHotbar(menuSlot, InventoryUtil.OFFHAND_SWAP_BUTTON);
			return new Placement(InteractionHand.OFF_HAND, selected, menuSlot, InventoryUtil.OFFHAND_SWAP_BUTTON);
		}
		int hotbar = InventoryUtil.findHotbar(m);
		if (hotbar >= 0) {
			InventoryUtil.select(hotbar);
			return new Placement(InteractionHand.MAIN_HAND, selected, -1, 0);
		}
		int main = InventoryUtil.findMain(m);
		if (main >= 0) {
			int temp = InventoryUtil.neighbourSlot();
			InventoryUtil.swapWithHotbar(main, temp);
			InventoryUtil.select(temp);
			return new Placement(InteractionHand.MAIN_HAND, selected, main, temp);
		}
		if (m.test(player.getOffhandItem())) {
			// only in the offhand: swap it into the selected hotbar slot
			int menuSlot = InventoryUtil.toMenuSlot(selected);
			InventoryUtil.swapWithHotbar(menuSlot, InventoryUtil.OFFHAND_SWAP_BUTTON);
			return new Placement(InteractionHand.MAIN_HAND, selected, menuSlot, InventoryUtil.OFFHAND_SWAP_BUTTON);
		}
		return null;
	}

	private void restore(Placement p) {
		if (p.hand == InteractionHand.MAIN_HAND) InventoryUtil.select(p.previousSelected);
		if (p.swappedMenuSlot >= 0) InventoryUtil.swapWithHotbar(p.swappedMenuSlot, p.swapButton);
	}

	/** A right click: on the targeted block first (like vanilla), otherwise in the air. */
	private void click(InteractionHand hand) {
		if (mc.hitResult instanceof BlockHitResult block && mc.hitResult.getType() == HitResult.Type.BLOCK) {
			InteractionResult result = mc.gameMode.useItemOn(mc.player, hand, block);
			if (result.consumesAction()) {
				mc.player.swing(hand);
				return;
			}
		}
		InteractionResult result = mc.gameMode.useItem(mc.player, hand);
		if (result instanceof InteractionResult.Success success && success.swingSource() == InteractionResult.SwingSource.CLIENT) mc.player.swing(hand);
	}

	/** Tells the server we are (not) sneaking right now, without waiting for the next tick. */
	private void sendSneak(boolean sneaking) {
		Input now = mc.player.input.keyPresses;
		Input input = sneaking ? new Input(now.forward(), now.backward(), now.left(), now.right(), now.jump(), true, now.sprint()) : now;
		mc.getConnection().send(new ServerboundPlayerInputPacket(input));
	}

	@Override
	public void onBindReleased(int bind) {
		if (holding == null || bind != holdingBind) return;
		if (holding.action == Action.HOLD) mc.options.keyUse.setDown(false);
		if (mc.player != null && mc.player.isUsingItem()) mc.gameMode.releaseUsingItem(mc.player);
		if (holding.sneak) mc.options.keyShift.setDown(false);
		pendingRestore = holding.returnAfter ? holdingPlacement : null;
		holding = null;
		holdingBind = Bind.NONE;
		holdingPlacement = null;
		// give the server a tick to see the release before the item moves away
		restoreIn = 1;
	}

	@Override
	public void onTick() {
		if (holding != null) {
			if (holding.sneak && !mc.options.keyShift.isDown()) mc.options.keyShift.setDown(true);
			InteractionHand hand = holdingPlacement.hand;
			if (holding.action == Action.RAPID) {
				if (mc.player.getItemInHand(hand).is(holding.item)) click(hand);
			} else if (hand == InteractionHand.MAIN_HAND && !mc.options.keyUse.isDown()) {
				mc.options.keyUse.setDown(true);
			}
			return;
		}
		if (restoreIn > 0) {
			restoreIn--;
			return;
		}
		if (restoreIn == 0) {
			restoreIn = -1;
			if (pendingRestore != null) restore(pendingRestore);
			pendingRestore = null;
		}
	}

	@Override
	public void onDisable() {
		if (holding != null) onBindReleased(holdingBind);
	}

	@Override
	protected void saveExtra(JsonObject o) {
		JsonArray array = new JsonArray();
		for (Entry e : entries) array.add(e.save());
		o.add("entries", array);
	}

	@Override
	protected void loadExtra(JsonObject o) {
		holding = null;
		selected.clear();
		entries.clear();
		if (!o.has("entries")) return;
		for (JsonElement el : o.getAsJsonArray("entries")) {
			try {
				entries.add(Entry.load(el.getAsJsonObject()));
			} catch (RuntimeException ignored) {
			}
		}
	}
}
