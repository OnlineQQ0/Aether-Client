package dev.aether.mixin;

import dev.aether.input.InputHandler;
import dev.aether.module.ModuleManager;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
public class KeyboardHandlerMixin {
	@Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
	private void aether$onKey(long window, int action, KeyEvent event, CallbackInfo ci) {
		Minecraft mc = Minecraft.getInstance();
		if (window != mc.getWindow().handle()) return;
		if (action == GLFW.GLFW_PRESS && ModuleManager.SCREENSHOTS.onKey(event.key())) {
			ci.cancel();
			return;
		}
		if (InputHandler.onKey(event.key(), action)) {
			ci.cancel();
			return;
		}
		if (action == GLFW.GLFW_PRESS && mc.screen == null && mc.options.keySwapOffhand.matches(event) && ModuleManager.TOTEM_FIX.onSwapKey()) {
			ci.cancel();
		}
	}
}
