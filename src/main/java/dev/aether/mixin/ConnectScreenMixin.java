package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.aether.ui.Draw;
import dev.aether.ui.LoadingArt;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Connecting to a server: the status in the client's font, with a gliding line while there is nothing to count. */
@Mixin(ConnectScreen.class)
public abstract class ConnectScreenMixin extends Screen {
	protected ConnectScreenMixin(Component title) {
		super(title);
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;drawCenteredString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)V"))
	private void aether$status(GuiGraphics g, Font font, Component status, int x, int y, int color, Operation<Void> original) {
		Draw.textCenterScaled(g, status.getString(), width / 2f, height / 2f - 14, 1.1f, 0xFFFFFFFF);
		LoadingArt.waiting(g, width / 2 - 70, height / 2 + 4, 140);
	}
}
