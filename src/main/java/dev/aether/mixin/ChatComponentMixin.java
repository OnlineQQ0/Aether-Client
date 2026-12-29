package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.aether.config.ConfigManager;
import dev.aether.module.ModuleManager;
import dev.aether.modules.ChatPlus;
import dev.aether.util.ChatEntry;
import dev.aether.util.ChatFace;
import dev.aether.util.ChatHistory;
import dev.aether.util.ChatLook;
import dev.aether.util.FoundText;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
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
	private static final String FOR_EACH_LINE = "Lnet/minecraft/client/gui/components/ChatComponent;forEachLine(Lnet/minecraft/client/gui/components/ChatComponent$AlphaCalculator;Lnet/minecraft/client/gui/components/ChatComponent$LineConsumer;)I";

	@Unique
	private ChatHistory aether$history;
	@Unique
	private ChatLook aether$look;
	@Unique
	private boolean aether$cut;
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

	@Shadow
	protected abstract int getWidth();

	@Unique
	private static boolean aether$on() {
		return ModuleManager.CHAT_PLUS != null && ModuleManager.CHAT_PLUS.isEnabled();
	}

	@Inject(method = "<init>", at = @At("TAIL"))
	private void aether$lists(CallbackInfo ci) {
		aether$history = new ChatHistory(this);
		allMessages = aether$history.messages;
		trimmedMessages = aether$history.lines;
		aether$look = new ChatLook(aether$history.lines);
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
		if (!aether$on()) {
			original.call(chat, message);
			return;
		}
		ChatEntry.of(message).aether$writtenBy(ModuleManager.CHAT_PLUS.writer());
		aether$history.add(message, ModuleManager.CHAT_PLUS.repeated());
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
			PlayerInfo writer = ModuleManager.CHAT_PLUS.heads() ? ChatEntry.of(message).aether$writer() : null;
			for (int i = 0; writer != null && i < aether$wrapped.size(); i++) ChatFace.of(aether$wrapped.get(i)).aether$write(writer, i == aether$wrapped.size() - 1);
			return aether$wrapped.toArray(GuiMessage.Line[]::new);
		} finally {
			aether$wrapped.clear();
			trimmedMessages = lines;
			chatScrollbarPos = scroll;
		}
	}

	/** The text beside a head has less room. */
	@WrapOperation(method = "addMessageToDisplayQueue", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/GuiMessage;splitLines(Lnet/minecraft/client/gui/Font;I)Ljava/util/List;"))
	private List<FormattedCharSequence> aether$split(GuiMessage message, Font font, int width, Operation<List<FormattedCharSequence>> original) {
		boolean head = aether$on() && ModuleManager.CHAT_PLUS.heads() && ChatEntry.of(message).aether$writer() != null;
		return original.call(message, font, head ? width - ChatLook.HEAD : width);
	}

	@Override
	public void aether$arrived(int added, int gone) {
		if (ModuleManager.CHAT_PLUS.appears()) aether$look.arrived(added, gone);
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

	// ------------------------------------------------------------------ how it looks

	/** What is still on its way in comes out from under the edge of the chat. */
	@Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/gui/Font;IIIZZ)V", at = @At("HEAD"))
	private void aether$cut(GuiGraphics g, Font font, int ticks, int mouseX, int mouseY, boolean focused, boolean insertions, CallbackInfo ci) {
		aether$cut = ChatLook.wanted() && aether$look.moving();
		if (aether$cut) g.enableScissor(0, 0, g.guiWidth(), ChatLook.edge(g.guiHeight(), (float) getScale()));
	}

	@Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/gui/Font;IIIZZ)V", at = @At("RETURN"))
	private void aether$uncut(GuiGraphics g, Font font, int ticks, int mouseX, int mouseY, boolean focused, boolean insertions, CallbackInfo ci) {
		if (aether$cut) g.disableScissor();
		aether$cut = false;
	}

	@WrapOperation(method = "render(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/gui/Font;IIIZZ)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/ChatComponent;render(Lnet/minecraft/client/gui/components/ChatComponent$ChatGraphicsAccess;IIZ)V"))
	private void aether$draw(ChatComponent chat, ChatComponent.ChatGraphicsAccess graphics, int height, int ticks, boolean focused, Operation<Void> original, @Local(argsOnly = true) GuiGraphics g) {
		original.call(chat, ChatLook.wanted() ? aether$look.over(graphics, g) : graphics, height, ticks, focused);
	}

	@WrapOperation(method = "captureClickableText", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/ChatComponent;render(Lnet/minecraft/client/gui/components/ChatComponent$ChatGraphicsAccess;IIZ)V"))
	private void aether$find(ChatComponent chat, ChatComponent.ChatGraphicsAccess finder, int height, int ticks, boolean focused, Operation<Void> original) {
		original.call(chat, ChatLook.wanted() ? aether$look.over(finder, null) : finder, height, ticks, focused);
	}

	@Unique
	private int aether$bottom(int height) {
		return Mth.floor((height - 40) / (float) getScale());
	}

	/** How far above the bottom of a line its text begins. */
	@Unique
	private int aether$textAbove() {
		double spacing = minecraft.options.chatLineSpacing().get();
		return (int) Math.round(8 * (spacing + 1) - 4 * spacing);
	}

	@Inject(method = "render(Lnet/minecraft/client/gui/components/ChatComponent$ChatGraphicsAccess;IIZ)V", at = @At(value = "INVOKE", target = FOR_EACH_LINE, ordinal = 0))
	private void aether$grounds(ChatComponent.ChatGraphicsAccess graphics, int height, int ticks, boolean focused, CallbackInfo ci) {
		if (graphics == aether$look) aether$look.grounds(aether$bottom(height), getLineHeight(), aether$textAbove(), Mth.ceil(getWidth() / (float) getScale()), chatScrollbarPos);
	}

	@Inject(method = "render(Lnet/minecraft/client/gui/components/ChatComponent$ChatGraphicsAccess;IIZ)V", at = @At(value = "INVOKE", target = FOR_EACH_LINE, ordinal = 0, shift = At.Shift.AFTER))
	private void aether$groundsDone(ChatComponent.ChatGraphicsAccess graphics, int height, int ticks, boolean focused, CallbackInfo ci) {
		if (graphics == aether$look) aether$look.groundsDone();
	}

	@Inject(method = "render(Lnet/minecraft/client/gui/components/ChatComponent$ChatGraphicsAccess;IIZ)V", at = @At(value = "INVOKE", target = FOR_EACH_LINE, ordinal = 1))
	private void aether$lines(ChatComponent.ChatGraphicsAccess graphics, int height, int ticks, boolean focused, CallbackInfo ci) {
		if (graphics == aether$look) aether$look.lines();
		if (focused && aether$history.picksOut()) aether$marks(graphics, height);
	}

	@Inject(method = "render(Lnet/minecraft/client/gui/components/ChatComponent$ChatGraphicsAccess;IIZ)V", at = @At(value = "INVOKE", target = FOR_EACH_LINE, ordinal = 1, shift = At.Shift.AFTER))
	private void aether$linesDone(ChatComponent.ChatGraphicsAccess graphics, int height, int ticks, boolean focused, CallbackInfo ci) {
		if (graphics == aether$look) aether$look.linesDone();
	}

	/** Search: a violet ground for the found text, over the lines' backgrounds and under their letters. */
	@Unique
	private void aether$marks(ChatComponent.ChatGraphicsAccess graphics, int height) {
		int bottom = aether$bottom(height), step = getLineHeight(), text = aether$textAbove();
		int color = ConfigManager.THEME.accent(0xB0);
		for (int i = Math.min(trimmedMessages.size() - chatScrollbarPos, getLinesPerPage()) - 1; i >= 0; i--) {
			GuiMessage.Line line = trimmedMessages.get(chatScrollbarPos + i);
			if (!(line.content() instanceof FoundText.Line found)) continue;
			int[] marks = found.marks();
			int x = ChatFace.of(line).aether$writer() == null ? 0 : ChatLook.HEAD, y = bottom - i * step - text;
			for (int m = 0; m < marks.length; m += 2) graphics.fill(x + marks[m], y - 1, x + marks[m + 1], y + 8, color);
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
