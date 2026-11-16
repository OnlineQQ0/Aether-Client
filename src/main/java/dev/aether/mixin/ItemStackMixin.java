package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

/** Shulker boxes show their contents as a grid in the tooltip. */
@Mixin(ItemStack.class)
public abstract class ItemStackMixin {
	@Inject(method = "getTooltipImage", at = @At("HEAD"), cancellable = true)
	private void aether$preview(CallbackInfoReturnable<Optional<TooltipComponent>> cir) {
		if (ModuleManager.ITEM_TIPS == null) return;
		var preview = ModuleManager.ITEM_TIPS.previewOf((ItemStack) (Object) this);
		if (preview.isPresent()) cir.setReturnValue(Optional.of(preview.get()));
	}
}
