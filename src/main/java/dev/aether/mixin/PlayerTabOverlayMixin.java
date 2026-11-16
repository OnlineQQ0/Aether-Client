package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.aether.module.ModuleManager;
import dev.aether.modules.TabList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Comparator;
import java.util.List;

/** Player List: the order, the friend marks and the ping numbers. */
@Mixin(PlayerTabOverlay.class)
public abstract class PlayerTabOverlayMixin {
	@Shadow
	@Final
	private static Comparator<PlayerInfo> PLAYER_COMPARATOR;

	@Shadow
	@Final
	private Minecraft minecraft;

	@Inject(method = "getPlayerInfos", at = @At("HEAD"), cancellable = true)
	private void aether$order(CallbackInfoReturnable<List<PlayerInfo>> cir) {
		TabList tab = ModuleManager.TAB_LIST;
		if (tab != null && tab.isEnabled()) cir.setReturnValue(tab.order(minecraft.player.connection.getListedOnlinePlayers(), PLAYER_COMPARATOR));
	}

	@ModifyReturnValue(method = "getNameForDisplay", at = @At("RETURN"))
	private Component aether$name(Component name, PlayerInfo player) {
		TabList tab = ModuleManager.TAB_LIST;
		return tab != null && tab.isEnabled() ? tab.decorate(player, name) : name;
	}

	@Inject(method = "renderPingIcon", at = @At("HEAD"), cancellable = true)
	private void aether$ping(GuiGraphics g, int width, int x, int y, PlayerInfo player, CallbackInfo ci) {
		TabList tab = ModuleManager.TAB_LIST;
		if (tab == null || !tab.numbersOn()) return;
		ci.cancel();
		int ms = player.getLatency();
		String text = ms < 0 ? "?" : String.valueOf(ms);
		g.drawString(minecraft.font, text, x + width - 1 - minecraft.font.width(text), y, TabList.pingColor(ms));
	}
}
