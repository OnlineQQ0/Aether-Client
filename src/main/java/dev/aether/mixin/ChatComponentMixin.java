package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.aether.config.ConfigManager;
import dev.aether.module.ModuleManager;
import dev.aether.modules.ChatPlus;
import dev.aether.util.ChatHistory;
import dev.aether.util.FoundText;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * Chat+: folds a repeated line into the previous one, decorates every incoming line and hands the lists of messages and
 * lines to {@link ChatHistory}, which keeps a long history fast and does the search. Commands that carry a password
 * (/login, /register) stay out of the history under the up arrow and out of command_history.txt.
 */
@Mixin(ChatComponent.class)
public abstract class ChatComponentMixin implements ChatHistory.Chat {
	@Shadow
	@Final
	Minecraft minecraft;
	@Shadow
	@Final
	@Mutable
	private List<GuiMessage> allMessages;
	@Shadow
	@Final
	@Mutable
	private List<GuiMessage.Line> trimmedMessages;
	@Shadow
	private int chatScrollbarPos;
	@Shadow
	private boolean newMessageSinceScroll;

	@Unique
	private ChatHistory aether$history;
	@Unique
	private final List<GuiMessage.Line> aether$wrapped = new ArrayList<>();

	@Shadow
	protected abstract void refreshTrimmedMessages();

	@Shadow
	protected abstract void addMessageToDisplayQueue(GuiMessage message);

	@Shadow
	public abstract int getLinesPerPage();

	@Shadow
	public abstract void scrollChat(int by);

	@Shadow
	protected abstract double getScale();

	@Shadow
	protected abstract int getLineHeight();

	@Unique
	private static boolean aether$on() {
		return ModuleManager.CHAT_PLUS != null && ModuleManager.CHAT_PLUS.isEnabled();
	}

	@Inject(method = "<init>", at = @At("TAIL"))
	private void aether$lists(CallbackInfo ci) {
		aether$history = new ChatHistory(this);
		allMessages = aether$history.messages;
		trimmedMessages = aether$history.lines;
	}

	// ------------------------------------------------------------------ what the game does with the lists

	@ModifyVariable(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/GuiMessageTag;)V", at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private Component aether$decorate(Component message) {
		ChatPlus chat = ModuleManager.CHAT_PLUS;
		if (chat == null || !chat.isEnabled()) return message;
		chat.count(message);
		return chat.decorate(new ChatPlus.Message(message));
	}

	@WrapOperation(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/GuiMessageTag;)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/ChatComponent;addMessageToDisplayQueue(Lnet/minecraft/client/GuiMessage;)V"))
	private void aether$add(ChatComponent chat, GuiMessage message, Operation<Void> original) {
		if (aether$on()) aether$history.add(message, ModuleManager.CHAT_PLUS.repeated());
		else original.call(chat, message);
	}

	@ModifyExpressionValue(method = "addMessageToQueue", at = @At(value = "CONSTANT", args = "intValue=100"))
	private int aether$limit(int limit) {
		return aether$on() ? ModuleManager.CHAT_PLUS.historySize() : limit;
	}

	@ModifyExpressionValue(method = "addMessageToQueue", at = @At(value = "INVOKE", target = "Ljava/util/List;removeLast()Ljava/lang/Object;"))
	private Object aether$forget(Object oldest) {
		if (aether$on()) aether$history.forget((GuiMessage) oldest);
		return oldest;
	}

	@Inject(method = "refreshTrimmedMessages", at = @At("HEAD"), cancellable = true)
	private void aether$refreshLines(CallbackInfo ci) {
		if (!aether$on()) return;
		aether$history.refresh();
		ci.cancel();
	}

	@Inject(method = "rescaleChat", at = @At("HEAD"))
	private void aether$resized(CallbackInfo ci) {
		aether$history.resized();
	}

	/** Another server: its resource pack may have come with letters of other widths. */
	@Inject(method = "restoreState", at = @At("HEAD"))
	private void aether$restored(ChatComponent.State state, CallbackInfo ci) {
		aether$history.resized();
	}

	@Inject(method = "clearMessages", at = @At("TAIL"))
	private void aether$cleared(boolean commandsToo, CallbackInfo ci) {
		aether$history.cleared();
	}

	@Inject(method = "tick", at = @At("HEAD"))
	private void aether$tick(CallbackInfo ci) {
		if (aether$on()) aether$history.tick();
	}

	@Inject(method = "scrollChat", at = @At("HEAD"))
	private void aether$scrolled(int by, CallbackInfo ci) {
		if (by > 0 && aether$on()) aether$history.reach(chatScrollbarPos + by);
	}

	// ------------------------------------------------------------------ what the history needs from the game

	@Override
	public ChatHistory aether$history() {
		return aether$history;
	}

	@Override
	public GuiMessage.Line[] aether$wrap(GuiMessage message) {
		List<GuiMessage.Line> lines = trimmedMessages;
		int scroll = chatScrollbarPos;
		// the game's own method, with whatever other mods add to it, only into an empty list and with nothing to scroll
		trimmedMessages = aether$wrapped;
		chatScrollbarPos = 0;
		try {
			addMessageToDisplayQueue(message);
			return aether$wrapped.toArray(GuiMessage.Line[]::new);
		} finally {
			aether$wrapped.clear();
			trimmedMessages = lines;
			chatScrollbarPos = scroll;
		}
	}

	@Override
	public int aether$linesPerPage() {
		return getLinesPerPage();
	}

	@Override
	public int aether$scroll() {
		return chatScrollbarPos;
	}

	@Override
	public boolean aether$news() {
		return newMessageSinceScroll;
	}

	@Override
	public void aether$scrollTo(int lines, boolean news) {
		// through the game's own method: mods that scroll smoothly follow that, not the field
		scrollChat(Math.max(0, Math.min(lines, trimmedMessages.size() - getLinesPerPage())) - chatScrollbarPos);
		newMessageSinceScroll = news && chatScrollbarPos > 0;
	}

	@Override
	public void aether$refresh() {
		refreshTrimmedMessages();
	}

	/** Search: a violet ground for the found text, over the lines' backgrounds and under their letters. */
	@Inject(method = "render(Lnet/minecraft/client/gui/components/ChatComponent$ChatGraphicsAccess;IIZ)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/ChatComponent;forEachLine(Lnet/minecraft/client/gui/components/ChatComponent$AlphaCalculator;Lnet/minecraft/client/gui/components/ChatComponent$LineConsumer;)I", ordinal = 1))
	private void aether$marks(ChatComponent.ChatGraphicsAccess graphics, int height, int ticks, boolean focused, CallbackInfo ci) {
		if (!focused || !aether$history.picksOut()) return;
		double spacing = minecraft.options.chatLineSpacing().get();
		int bottom = Mth.floor((height - 40) / (float) getScale()), step = getLineHeight(), text = (int) Math.round(8 * (spacing + 1) - 4 * spacing);
		int color = ConfigManager.THEME.accent(0xB0);
		for (int i = Math.min(trimmedMessages.size() - chatScrollbarPos, getLinesPerPage()) - 1; i >= 0; i--) {
			if (!(trimmedMessages.get(chatScrollbarPos + i).content() instanceof FoundText.Line found)) continue;
			int[] marks = found.marks();
			int y = bottom - i * step - text;
			for (int m = 0; m < marks.length; m += 2) graphics.fill(marks[m], y - 1, marks[m + 1], y + 8, color);
		}
	}

	/** The scroll bar is drawn upwards and as high as the share of the chat in view: with thousands of lines that is nothing. */
	@WrapOperation(method = "render(Lnet/minecraft/client/gui/components/ChatComponent$ChatGraphicsAccess;IIZ)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/ChatComponent$ChatGraphicsAccess;fill(IIIII)V"), require = 0)
	private void aether$scrollBar(ChatComponent.ChatGraphicsAccess graphics, int x1, int y1, int x2, int y2, int color, Operation<Void> original) {
		original.call(graphics, x1, y1, x2, y2 <= y1 ? Math.min(y2, y1 - 6) : y2, color);
	}

	@Inject(method = "addRecentChat", at = @At("HEAD"), cancellable = true)
	private void aether$keepPasswordsOut(String message, CallbackInfo ci) {
		if (message.startsWith("/") && dev.aether.modules.AutoLogin.isSecret(message.substring(1))) ci.cancel();
	}
}
