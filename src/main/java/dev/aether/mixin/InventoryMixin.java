package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Inventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Inventory.class)
public class InventoryMixin {
	@Inject(method = "setSelectedSlot", at = @At("TAIL"))
	private void aether$onSelect(int slot, CallbackInfo ci) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player != null && mc.player.getInventory() == (Object) this && mc.isSameThread()) ModuleManager.SLOT_FIX.onSlotChanged();
	}
}
