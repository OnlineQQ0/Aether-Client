package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.aether.ui.ChatSearch;
import net.minecraft.client.gui.ActiveTextCollector;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.input.MouseButtonEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Chat+ search: what the chat screen leaves to the search field while it is open. */
@Mixin(ChatScreen.class)
public abstract class ChatScreenMixin {
	/** The hints for a half-written command belong to the input line: they wait while the search is being typed. */
	@WrapWithCondition(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/CommandSuggestions;render(Lnet/minecraft/client/gui/GuiGraphics;II)V"))
	private boolean aether$hints(CommandSuggestions hints, GuiGraphics g, int mouseX, int mouseY) {
		return !ChatSearch.typing();
	}

	/** A click on the field isn't a click on the message behind it. */
	@WrapWithCondition(method = "mouseClicked", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/ChatComponent;captureClickableText(Lnet/minecraft/client/gui/ActiveTextCollector;IIZ)V"))
	private boolean aether$behind(ChatComponent chat, ActiveTextCollector finder, int height, int ticks, boolean focused, @Local(argsOnly = true) MouseButtonEvent click) {
		return !ChatSearch.covers(click.x(), click.y());
	}

	/** A clicked message put its text into the input line: that is where typing goes on. */
	@Inject(method = "insertText", at = @At("TAIL"))
	private void aether$inserted(String text, boolean instead, CallbackInfo ci) {
		ChatSearch.backToInput();
	}
}
