package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.function.Consumer;

/** Screenshots: the "saved" message also goes to the preview. */
@Mixin(Screenshot.class)
public abstract class ScreenshotMixin {
	@ModifyVariable(method = "grab(Ljava/io/File;Ljava/lang/String;Lcom/mojang/blaze3d/pipeline/RenderTarget;ILjava/util/function/Consumer;)V", at = @At("HEAD"), argsOnly = true)
	private static Consumer<Component> aether$preview(Consumer<Component> original) {
		return message -> {
			original.accept(message);
			if (ModuleManager.SCREENSHOTS != null) ModuleManager.SCREENSHOTS.onSaved(message);
		};
	}
}
