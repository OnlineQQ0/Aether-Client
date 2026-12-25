package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Kits and Chest Memory: marks over the slots, but under what is on the cursor and the tooltips. */
@Mixin(AbstractContainerScreen.class)
public class AbstractContainerScreenKitsMixin {
	@Inject(method = "renderSlots", at = @At("TAIL"))
	private void aether$kitMarks(GuiGraphics g, int mouseX, int mouseY, CallbackInfo ci) {
		if (ModuleManager.KITS.isEnabled()) ModuleManager.KITS.drawMarks(g, (AbstractContainerScreen<?>) (Object) this, mouseX, mouseY);
		if (ModuleManager.CHEST_MEMORY.isEnabled()) ModuleManager.CHEST_MEMORY.drawMarks(g, (AbstractContainerScreen<?>) (Object) this);
	}
}
