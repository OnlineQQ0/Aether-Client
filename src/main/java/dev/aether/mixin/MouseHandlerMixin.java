package dev.aether.mixin;

import dev.aether.input.InputHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public class MouseHandlerMixin {
	/** Freelook: the mouse turns the free camera instead of the player. */
	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "turnPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"))
	private void aether$freelook(net.minecraft.client.player.LocalPlayer player, double dx, double dy, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
		if (dev.aether.module.ModuleManager.FREELOOK.active()) dev.aether.module.ModuleManager.FREELOOK.turn(dx, dy);
		else original.call(player, dx, dy);
	}

	@Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
	private void aether$onButton(long window, MouseButtonInfo info, int action, CallbackInfo ci) {
		if (window != Minecraft.getInstance().getWindow().handle()) return;
		if (action == 1 && Minecraft.getInstance().screen == null) dev.aether.util.Cps.click(info.button());
		if (InputHandler.onMouse(info.button(), action)) ci.cancel();
	}
}
