package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import dev.aether.util.ClientGuard;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A server can open a sign editor for a moment and read back the lines: they are resolved as a client without mods would. */
@Mixin(AbstractSignEditScreen.class)
public abstract class AbstractSignEditScreenMixin {
	@Shadow
	@Final
	private SignText text;

	@Shadow
	@Final
	private String[] messages;

	@Inject(method = "<init>(Lnet/minecraft/world/level/block/entity/SignBlockEntity;ZZLnet/minecraft/network/chat/Component;)V", at = @At("TAIL"))
	private void aether$vanillaLines(SignBlockEntity sign, boolean front, boolean filtered, Component title, CallbackInfo ci) {
		if (ModuleManager.PROTECTION == null || !ModuleManager.PROTECTION.hideMods()) return;
		for (int line = 0; line < messages.length; line++) {
			Component message = text.getMessage(line, filtered);
			messages[line] = ClientGuard.asVanilla(message::getString);
		}
	}
}
