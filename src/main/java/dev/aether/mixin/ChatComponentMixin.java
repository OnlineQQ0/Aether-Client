package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import dev.aether.modules.ChatPlus;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Chat+: folds a repeated line into the previous one and decorates every incoming line. Commands that carry a password
 * (/login, /register) stay out of the history under the up arrow and out of command_history.txt.
 */
@Mixin(ChatComponent.class)
public abstract class ChatComponentMixin {
	@Shadow
	@Final
	private List<GuiMessage> allMessages;

	@Shadow
	protected abstract void refreshTrimmedMessages();

	@ModifyVariable(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/GuiMessageTag;)V", at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private Component aether$decorate(Component message) {
		ChatPlus chat = ModuleManager.CHAT_PLUS;
		if (chat == null || !chat.isEnabled()) return message;
		if (chat.foldsPrevious(message) && !allMessages.isEmpty()) {
			// the newest line is first; drop it and redraw, the repeat comes back with a counter
			allMessages.remove(0);
			refreshTrimmedMessages();
		}
		return chat.decorate(new ChatPlus.Message(message));
	}

	@Inject(method = "addRecentChat", at = @At("HEAD"), cancellable = true)
	private void aether$keepPasswordsOut(String message, CallbackInfo ci) {
		if (message.startsWith("/") && dev.aether.modules.AutoLogin.isSecret(message.substring(1))) ci.cancel();
	}
}
