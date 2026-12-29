package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.aether.module.ModuleManager;
import dev.aether.modules.ItemWindows;
import dev.aether.ui.WindowSkin;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.ImageButton;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.AbstractFurnaceScreen;
import net.minecraft.client.gui.screens.inventory.AbstractMountInventoryScreen;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.client.gui.screens.inventory.BrewingStandScreen;
import net.minecraft.client.gui.screens.inventory.CartographyTableScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.CrafterScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.CyclingSlotBackground;
import net.minecraft.client.gui.screens.inventory.DispenserScreen;
import net.minecraft.client.gui.screens.inventory.EffectsInInventory;
import net.minecraft.client.gui.screens.inventory.EnchantmentScreen;
import net.minecraft.client.gui.screens.inventory.GrindstoneScreen;
import net.minecraft.client.gui.screens.inventory.HopperScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.ItemCombinerScreen;
import net.minecraft.client.gui.screens.inventory.LoomScreen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.client.gui.screens.inventory.ShulkerBoxScreen;
import net.minecraft.client.gui.screens.inventory.SmithingScreen;
import net.minecraft.client.gui.screens.inventory.StonecutterScreen;
import net.minecraft.client.gui.screens.recipebook.OverlayRecipeComponent;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import net.minecraft.client.gui.screens.recipebook.RecipeBookTabButton;
import net.minecraft.client.gui.screens.recipebook.RecipeButton;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Item Windows: every picture, sprite and text the container windows and the recipe book draw goes past the module, which
 * draws its own or lets the game's through. Each of these classes has only some of the calls, so none is required.
 */
@Mixin(value = {
	AbstractContainerScreen.class, InventoryScreen.class, CreativeModeInventoryScreen.class, ContainerScreen.class, ShulkerBoxScreen.class, HopperScreen.class,
	DispenserScreen.class, CrafterScreen.class, CraftingScreen.class, AbstractFurnaceScreen.class, BrewingStandScreen.class, ItemCombinerScreen.class, AnvilScreen.class,
	SmithingScreen.class, EnchantmentScreen.class, GrindstoneScreen.class, StonecutterScreen.class, LoomScreen.class, CartographyTableScreen.class,
	AbstractMountInventoryScreen.class, MerchantScreen.class, CyclingSlotBackground.class, EffectsInInventory.class, ImageButton.class, CycleButton.class,
	RecipeBookComponent.class, RecipeBookTabButton.class, RecipeButton.class, OverlayRecipeComponent.class
}, targets = "net.minecraft.client.gui.screens.recipebook.OverlayRecipeComponent$OverlayRecipeButton")
public class ContainerSpritesMixin {
	@WrapOperation(method = "*", require = 0, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;blit(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIFFIIII)V"))
	private static void aether$window(GuiGraphics g, RenderPipeline pipeline, Identifier picture, int x, int y, float u, float v, int w, int h, int textureWidth, int textureHeight, Operation<Void> original) {
		if (ItemWindows.shown()) ModuleManager.ITEM_WINDOWS.background(g, picture, x, y, v);
		else original.call(g, pipeline, picture, x, y, u, v, w, h, textureWidth, textureHeight);
	}

	@WrapOperation(method = "*", require = 0, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;blitSprite(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIII)V"))
	private static void aether$sprite(GuiGraphics g, RenderPipeline pipeline, Identifier sprite, int x, int y, int w, int h, Operation<Void> original) {
		if (ItemWindows.shown() && ModuleManager.ITEM_WINDOWS.sprite(g, sprite, x, y, w, h, 0, 0, w, h, -1)) return;
		original.call(g, pipeline, sprite, x, y, w, h);
	}

	@WrapOperation(method = "*", require = 0, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;blitSprite(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIIII)V"))
	private static void aether$fadedSprite(GuiGraphics g, RenderPipeline pipeline, Identifier sprite, int x, int y, int w, int h, int color, Operation<Void> original) {
		if (ItemWindows.shown() && ModuleManager.ITEM_WINDOWS.sprite(g, sprite, x, y, w, h, 0, 0, w, h, color)) return;
		original.call(g, pipeline, sprite, x, y, w, h, color);
	}

	/** A part of a sprite; the place given is that of the part. */
	@WrapOperation(method = "*", require = 0, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;blitSprite(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIIIIIII)V"))
	private static void aether$partOfSprite(GuiGraphics g, RenderPipeline pipeline, Identifier sprite, int w, int h, int u, int v, int x, int y, int partWidth, int partHeight, Operation<Void> original) {
		if (ItemWindows.shown() && ModuleManager.ITEM_WINDOWS.sprite(g, sprite, x - u, y - v, w, h, u, v, partWidth, partHeight, -1)) return;
		original.call(g, pipeline, sprite, w, h, u, v, x, y, partWidth, partHeight);
	}

	@WrapOperation(method = "*", require = 0, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIZ)V"))
	private static void aether$label(GuiGraphics g, Font font, Component text, int x, int y, int color, boolean shadow, Operation<Void> original) {
		if (ItemWindows.shown() && ModuleManager.ITEM_WINDOWS.label(g, text, x, y, color)) return;
		original.call(g, font, text, x, y, color, shadow);
	}

	@WrapOperation(method = "*", require = 0, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;drawWordWrap(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/FormattedText;IIIIZ)V"))
	private static void aether$offer(GuiGraphics g, Font font, FormattedText text, int x, int y, int width, int color, boolean shadow, Operation<Void> original) {
		original.call(g, font, text, x, y, width, ItemWindows.shown() ? WindowSkin.offerText(color) : color, shadow);
	}
}
