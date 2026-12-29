package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import dev.aether.modules.ItemWindows;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Item Windows: decides about a window before its first frame, and lights the slot under the mouse. */
@Mixin(AbstractContainerScreen.class)
public class ContainerWindowMixin {
	@Shadow
	@Nullable
	protected Slot hoveredSlot;

	@Inject(method = "renderBackground", at = @At("HEAD"))
	private void aether$enterWindow(GuiGraphics g, int mouseX, int mouseY, float delta, CallbackInfo ci) {
		if (ModuleManager.ITEM_WINDOWS.isEnabled()) ModuleManager.ITEM_WINDOWS.enter((AbstractContainerScreen<?>) (Object) this);
	}

	@Inject(method = "renderSlotHighlightBack", at = @At("HEAD"), cancellable = true)
	private void aether$lightBehind(GuiGraphics g, CallbackInfo ci) {
		if (!ItemWindows.shown()) return;
		ModuleManager.ITEM_WINDOWS.highlight(g, hoveredSlot, false);
		ci.cancel();
	}

	@Inject(method = "renderSlotHighlightFront", at = @At("HEAD"), cancellable = true)
	private void aether$lightOver(GuiGraphics g, CallbackInfo ci) {
		if (!ItemWindows.shown()) return;
		ModuleManager.ITEM_WINDOWS.highlight(g, hoveredSlot, true);
		ci.cancel();
	}
}
