package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BindSetting;
import dev.aether.setting.BoolSetting;
import dev.aether.ui.ItemEditorScreen;
import net.minecraft.world.entity.LivingEntity;
import dev.aether.ui.L;
import dev.aether.util.Chat;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

/**
 * A screen for the attributes of the item in your hand: see them all, and in creative mode change, add and remove
 * them. Outside creative the game doesn't let a client change its items, so there it only shows.
 */
public class ItemEditor extends Module {
	private final BindSetting open = bindSetting("open", "Open for the item in hand", GLFW.GLFW_KEY_I);
	private final BoolSetting anvil = bool("anvil", "Colours for the name in the anvil", true);

	public ItemEditor() {
		super("item_editor", "Item Editor", "View and change everything about the item in your hand", Category.PLAYER, "sliders-horizontal");
		enabledByDefault = true;
		dev.aether.util.AnvilColors.init();
	}

	public boolean anvilColors() {
		return isEnabled() && anvil.get();
	}

	@Override
	public boolean onBindPressed(int bind) {
		if (bind != open.get() || !inGame() || mc.screen != null) return false;
		ItemStack stack = mc.player.getMainHandItem();
		if (stack.isEmpty()) {
			dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.CLIENT, L.tr("aether.item_editor.empty", "Take the item in your hand first"));
			return true;
		}
		// looking at someone when it opens: their items can be copied from the Collection section
		LivingEntity target = mc.crosshairPickEntity instanceof LivingEntity living ? living : null;
		mc.setScreen(new ItemEditorScreen(36 + mc.player.getInventory().getSelectedSlot(), target));
		return true;
	}
}
