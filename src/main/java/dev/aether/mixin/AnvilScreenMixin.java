package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.aether.module.ModuleManager;
import dev.aether.util.ClientGuard;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The anvil sends an item's resolved name back as the rename: resolved as a client without mods would. */
@Mixin(AnvilScreen.class)
public abstract class AnvilScreenMixin {
	@WrapOperation(method = {"slotChanged", "onNameChanged"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/network/chat/Component;getString()Ljava/lang/String;"))
	private String aether$vanillaName(Component name, Operation<String> original) {
		if (ModuleManager.PROTECTION == null || !ModuleManager.PROTECTION.hideMods()) return original.call(name);
		return ClientGuard.asVanilla(() -> original.call(name));
	}
}
