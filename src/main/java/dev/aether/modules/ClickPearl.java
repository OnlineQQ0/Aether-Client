package dev.aether.modules;

import dev.aether.input.Bind;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BindSetting;
import dev.aether.setting.BoolSetting;
import dev.aether.util.InventoryUtil;
import net.minecraft.world.item.Items;

public class ClickPearl extends Module {
	private final BindSetting throwKey = bindSetting("throw_key", "Throw key", Bind.mouse(2));
	private final BoolSetting fromInventory = bool("from_inventory", "Take from inventory", true);
	private final BoolSetting useOffhand = bool("use_offhand", "Use offhand pearls", true);
	private final BoolSetting ignoreWhileUsing = bool("ignore_while_using", "Skip while using an item", false);

	public ClickPearl() {
		super("click_pearl", "ClickPearl", "Throw an ender pearl with one bind", Category.PLAYER, "pearl");
	}

	@Override
	public boolean onBindPressed(int bind) {
		if (bind != throwKey.get() || !inGame()) return false;
		if (ignoreWhileUsing.get() && mc.player.isUsingItem()) return true;
		if (fromInventory.get()) {
			InventoryUtil.useFromAnywhere(s -> s.is(Items.ENDER_PEARL), useOffhand.get());
		} else if (InventoryUtil.findHotbar(s -> s.is(Items.ENDER_PEARL)) >= 0 || (useOffhand.get() && mc.player.getOffhandItem().is(Items.ENDER_PEARL))) {
			InventoryUtil.useFromAnywhere(s -> s.is(Items.ENDER_PEARL), useOffhand.get());
		}
		return true;
	}
}
