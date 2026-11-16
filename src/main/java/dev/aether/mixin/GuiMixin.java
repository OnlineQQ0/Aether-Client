package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game's own effect icons step aside while the HUD shows effects. */
@Mixin(Gui.class)
public abstract class GuiMixin {
	@Inject(method = "renderEffects", at = @At("HEAD"), cancellable = true)
	private void aether$hideEffects(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
		if (ModuleManager.ITEM_HUD != null && ModuleManager.ITEM_HUD.hidesVanillaEffects()) ci.cancel();
	}

	/** The HUD draws these itself, wherever you put them (or not at all). */
	@Inject(method = "renderScoreboardSidebar", at = @At("HEAD"), cancellable = true)
	private void aether$scoreboard(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
		if (ModuleManager.ITEM_HUD != null && ModuleManager.ITEM_HUD.replacesScoreboard()) ci.cancel();
	}

	@Inject(method = "renderBossOverlay", at = @At("HEAD"), cancellable = true)
	private void aether$bossBars(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
		if (ModuleManager.ITEM_HUD != null && ModuleManager.ITEM_HUD.replacesBossBars()) ci.cancel();
	}

	@Inject(method = "renderTitle", at = @At("HEAD"), cancellable = true)
	private void aether$title(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
		if (ModuleManager.ITEM_HUD != null && ModuleManager.ITEM_HUD.replacesTitles()) ci.cancel();
	}

	/** Chat+: the chat isn't wiped when you leave a server. */
	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "onDisconnected", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/ChatComponent;clearMessages(Z)V"))
	private void aether$keepChat(net.minecraft.client.gui.components.ChatComponent chat, boolean history, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
		if (ModuleManager.CHAT_PLUS == null || !ModuleManager.CHAT_PLUS.keepHistory()) original.call(chat, history);
	}

	/** Clean Screen: the icons of the effects on you (top right corner) are not drawn. */
	@Inject(method = "renderEffects", at = @At("HEAD"), cancellable = true)
	private void aether$noEffectIcons(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
		if (ModuleManager.CLEAN_SCREEN != null && ModuleManager.CLEAN_SCREEN.hideEffectIcons()) ci.cancel();
	}

	/** Clean Screen: no darkened screen edges. */
	@Inject(method = "renderVignette", at = @At("HEAD"), cancellable = true)
	private void aether$noVignette(GuiGraphics g, net.minecraft.world.entity.Entity entity, CallbackInfo ci) {
		if (ModuleManager.CLEAN_SCREEN != null && ModuleManager.CLEAN_SCREEN.noVignette()) ci.cancel();
	}
}
