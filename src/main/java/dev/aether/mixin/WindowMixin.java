package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.IconSet;
import com.mojang.blaze3d.platform.Window;
import dev.aether.AetherClient;
import dev.aether.util.FrameTest;
import dev.aether.util.GameWindow;
import net.minecraft.server.packs.PackResources;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.IOException;

/**
 * The window keeps the Aether name and icon (title mods and the game's own updates go through here too), and stays up
 * fullscreen while a screenshot tool is in front, see GameWindow.
 */
@Mixin(Window.class)
public abstract class WindowMixin {
	@Shadow
	@Final
	private long handle;

	@WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwCreateWindow(IILjava/lang/CharSequence;JJ)J", remap = false))
	private long aether$create(int width, int height, CharSequence title, long monitor, long share, Operation<Long> original) {
		if (FrameTest.active()) FrameTest.hideWindow();
		return original.call(width, height, title, monitor, share);
	}

	@Inject(method = "<init>", at = @At("TAIL"))
	private void aether$created(CallbackInfo ci) {
		GameWindow.keepUpForScreenshots(handle);
	}

	@ModifyVariable(method = "setTitle", at = @At("HEAD"), argsOnly = true)
	private String aether$title(String title) {
		return GameWindow.title();
	}

	@Inject(method = "setIcon", at = @At("HEAD"), cancellable = true)
	private void aether$icon(PackResources pack, IconSet icons, CallbackInfo ci) {
		// macOS takes the dock icon from the app bundle, not the window
		if (Util.getPlatform() == Util.OS.OSX) return;
		try {
			GameWindow.setIcon(handle);
			ci.cancel();
		} catch (IOException e) {
			AetherClient.LOG.warn("Window icon not set, keeping the game's own", e);
		}
	}
}
