package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.aether.module.ModuleManager;
import dev.aether.ui.Draw;
import dev.aether.ui.LoadingArt;
import dev.aether.ui.WorldEntry;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.progress.ChunkLoadStatusView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Entering a world: the client's own words and progress line in place of the chunk map and the green bar. */
@Mixin(LevelLoadingScreen.class)
public abstract class LevelLoadingScreenMixin extends Screen {
	@Unique
	private final LoadingArt.Follower aether$shown = new LoadingArt.Follower();

	protected LevelLoadingScreenMixin(Component title) {
		super(title);
	}

	@Inject(method = "onClose", at = @At("HEAD"))
	private void aether$keepLastLook(CallbackInfo ci) {
		if (ModuleManager.TITLE_MENU != null && ModuleManager.TITLE_MENU.smoothEntry()) WorldEntry.begin();
	}

	@WrapWithCondition(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/LevelLoadingScreen;renderChunks(Lnet/minecraft/client/gui/GuiGraphics;IIIILnet/minecraft/server/level/progress/ChunkLoadStatusView;)V"))
	private boolean aether$noChunkMap(GuiGraphics g, int x, int y, int size, int gap, ChunkLoadStatusView status) {
		return false;
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;drawCenteredString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)V"))
	private void aether$title(GuiGraphics g, Font font, Component text, int x, int y, int color, Operation<Void> original) {
		Draw.textCenterScaled(g, text.getString(), width / 2f, height / 2f - 14, 1.1f, 0xFFFFFFFF);
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/LevelLoadingScreen;drawProgressBar(Lnet/minecraft/client/gui/GuiGraphics;IIIIF)V"))
	private void aether$progress(LevelLoadingScreen screen, GuiGraphics g, int x, int y, int w, int h, float progress, Operation<Void> original) {
		// the game moves its value on ticks only, twenty steps a second
		LoadingArt.progress(g, width / 2 - 70, height / 2 + 4, 140, aether$shown.follow(progress, 10), 1.0F);
	}
}
