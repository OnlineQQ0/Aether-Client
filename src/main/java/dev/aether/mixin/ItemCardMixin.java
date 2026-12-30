package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.aether.module.ModuleManager;
import dev.aether.ui.ItemCard;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Item tooltips as cards: the lines get the card's own name line, and the card takes the place of the background. */
@Mixin(GuiGraphics.class)
public class ItemCardMixin {
	@Inject(method = "setTooltipForNextFrame(Lnet/minecraft/client/gui/Font;Lnet/minecraft/world/item/ItemStack;II)V", at = @At("HEAD"))
	private void aether$about(Font font, ItemStack stack, int x, int y, CallbackInfo ci) {
		if (ModuleManager.ITEM_TIPS.showsCards()) ItemCard.about(stack);
	}

	@ModifyVariable(method = "setTooltipForNextFrameInternal", at = @At("HEAD"), argsOnly = true)
	private List<ClientTooltipComponent> aether$dress(List<ClientTooltipComponent> lines, Font font, List<ClientTooltipComponent> same, int x, int y,
	                                                  ClientTooltipPositioner positioner, Identifier style, boolean replace) {
		return ModuleManager.ITEM_TIPS.showsCards() ? ItemCard.dress(font, lines, style != null, ModuleManager.ITEM_TIPS.showsOnBody()) : lines;
	}

	@WrapOperation(method = "renderTooltip", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/inventory/tooltip/TooltipRenderUtil;renderTooltipBackground(Lnet/minecraft/client/gui/GuiGraphics;IIIILnet/minecraft/resources/Identifier;)V"))
	private void aether$plate(GuiGraphics g, int x, int y, int width, int height, Identifier style, Operation<Void> original,
	                          @Local(argsOnly = true) List<ClientTooltipComponent> lines) {
		if (!ItemCard.drawPlate(g, lines, x, y, width, height)) original.call(g, x, y, width, height, style);
	}
}
