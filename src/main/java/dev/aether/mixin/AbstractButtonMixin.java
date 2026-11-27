package dev.aether.mixin;

import dev.aether.ui.WidgetStyle;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Main Menu: vanilla buttons (in every screen, other mods' too) in the client's style and font. */
@Mixin(AbstractButton.class)
public abstract class AbstractButtonMixin extends AbstractWidget {
	AbstractButtonMixin() {
		super(0, 0, 0, 0, Component.empty());
	}

	@Inject(method = "renderDefaultSprite", at = @At("HEAD"), cancellable = true)
	private void aether$sprite(GuiGraphics g, CallbackInfo ci) {
		if (!WidgetStyle.on()) return;
		WidgetStyle.button(g, this, getX(), getY(), getWidth(), getHeight(), active, isHoveredOrFocused(), alpha);
		ci.cancel();
	}

	@ModifyArg(method = "renderDefaultLabel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/AbstractButton;renderScrollingStringOverContents(Lnet/minecraft/client/gui/ActiveTextCollector;Lnet/minecraft/network/chat/Component;I)V"), index = 1)
	private Component aether$label(Component message) {
		return WidgetStyle.on() ? WidgetStyle.label(message) : message;
	}
}
