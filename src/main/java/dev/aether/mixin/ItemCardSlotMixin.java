package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.aether.ui.ItemCard;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.Optional;

/** Tells the item card which slot's item the tooltip is about. */
@Mixin(AbstractContainerScreen.class)
public class ItemCardSlotMixin {
	@WrapOperation(method = "renderTooltip", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;setTooltipForNextFrame(Lnet/minecraft/client/gui/Font;Ljava/util/List;Ljava/util/Optional;IILnet/minecraft/resources/Identifier;)V"))
	private void aether$about(GuiGraphics g, Font font, List<Component> lines, Optional<TooltipComponent> image, int x, int y, Identifier style, Operation<Void> original,
	                          @Local ItemStack stack) {
		ItemCard.about(stack);
		original.call(g, font, lines, image, x, y, style);
		ItemCard.about(null);
	}
}
