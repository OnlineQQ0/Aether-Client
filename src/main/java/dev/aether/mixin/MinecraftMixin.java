package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Leave Confirmation: the pause menu's disconnect asks first. */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
	/** Main Menu: the vanilla title screen is swapped for the client-styled one. */
	@Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
	private void aether$titleScreen(net.minecraft.client.gui.screens.Screen screen, CallbackInfo ci) {
		var menu = ModuleManager.TITLE_MENU;
		if (menu == null) return;
		Minecraft mc = (Minecraft) (Object) this;
		if (menu.replaces(screen)) {
			ci.cancel();
			mc.setScreen(new dev.aether.ui.AetherTitleScreen());
		}
	}

	@Inject(method = "disconnectFromWorld", at = @At("HEAD"), cancellable = true)
	private void aether$confirmLeave(Component message, CallbackInfo ci) {
		if (ModuleManager.LEAVE_CONFIRM != null && ModuleManager.LEAVE_CONFIRM.intercept(message)) ci.cancel();
	}
}
