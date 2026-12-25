package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.aether.util.Answers;
import dev.aether.util.EcoMode;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * In eco mode the frame a second shows the HUD and screens over black: the world, and its chunk building, is skipped.
 * A picture taken of a game that is saving power neither opens the pause menu (the window isn't in front, which is what
 * that menu waits for) nor shows the one that is open.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererEcoMixin {
	@WrapWithCondition(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;)V"))
	private boolean aether$worldOutsideEco(GameRenderer renderer, DeltaTracker delta) {
		return EcoMode.drawsWorld();
	}

	@WrapWithCondition(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;pauseGame(Z)V"))
	private boolean aether$noPauseForPicture(Minecraft mc, boolean pauseOnly) {
		return !Answers.pictureOfResting();
	}

	@WrapWithCondition(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;renderWithTooltipAndSubtitles(Lnet/minecraft/client/gui/GuiGraphics;IIF)V"))
	private boolean aether$pictureWithoutPause(Screen screen, GuiGraphics g, int mouseX, int mouseY, float delta) {
		return !(screen instanceof PauseScreen) || !Answers.pictureOfResting();
	}
}
