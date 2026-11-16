package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import net.minecraft.world.item.component.ItemContainerContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game's few lines listing a container's items step aside for the grid. */
@Mixin(ItemContainerContents.class)
public abstract class ItemContainerContentsMixin {
	@Inject(method = "addToTooltip", at = @At("HEAD"), cancellable = true)
	private void aether$noLines(CallbackInfo ci) {
		if (ModuleManager.ITEM_TIPS != null && ModuleManager.ITEM_TIPS.showsPreview()) ci.cancel();
	}
}
