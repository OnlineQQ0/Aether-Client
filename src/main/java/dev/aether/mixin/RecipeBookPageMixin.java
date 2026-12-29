package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.aether.modules.ItemWindows;
import dev.aether.ui.ItemCard;
import dev.aether.ui.WindowSkin;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.recipebook.RecipeBookPage;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** The recipe book: tells the item card which recipe the tooltip is about, and writes the page number the way Item Windows does the rest. */
@Mixin(RecipeBookPage.class)
public class RecipeBookPageMixin {
	@WrapOperation(method = "renderTooltip", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;setComponentTooltipForNextFrame(Lnet/minecraft/client/gui/Font;Ljava/util/List;IILnet/minecraft/resources/Identifier;)V"))
	private void aether$about(GuiGraphics g, Font font, List<Component> lines, int x, int y, Identifier style, Operation<Void> original, @Local ItemStack stack) {
		ItemCard.about(stack);
		original.call(g, font, lines, x, y, style);
		ItemCard.about(null);
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)V"))
	private void aether$page(GuiGraphics g, Font font, Component text, int x, int y, int color, Operation<Void> original) {
		if (ItemWindows.shown()) WindowSkin.page(g, font, text, x, y);
		else original.call(g, font, text, x, y, color);
	}
}
