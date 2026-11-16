package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.aether.module.ModuleManager;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Freelook: the camera takes the free angles instead of the player's. */
@Mixin(Camera.class)
public abstract class CameraMixin {
	@WrapOperation(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setRotation(FF)V"))
	private void aether$freeRotation(Camera camera, float yaw, float pitch, Operation<Void> original) {
		if (ModuleManager.FREELOOK != null && ModuleManager.FREELOOK.active()) original.call(camera, ModuleManager.FREELOOK.yaw(), ModuleManager.FREELOOK.pitch());
		else original.call(camera, yaw, pitch);
	}
}
