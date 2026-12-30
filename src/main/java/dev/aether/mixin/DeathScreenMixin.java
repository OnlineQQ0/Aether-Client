package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import dev.aether.ui.AetherDeathScreen;
import net.minecraft.client.gui.ActiveTextCollector;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.DeathScreen;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Death Screen: the game's own buttons for ours to press, the veil in place of the red, and no text under the text. */
@Mixin(DeathScreen.class)
public abstract class DeathScreenMixin implements AetherDeathScreen.GameButtons {
	@Shadow
	@Final
	private List<Button> exitButtons;

	@Override
	public List<Button> aether$buttons() {
		return exitButtons;
	}

	/** Also behind the question whether to leave for the menu. */
	@Inject(method = "renderDeathBackground", at = @At("HEAD"), cancellable = true)
	private static void aether$veil(GuiGraphics g, int width, int height, CallbackInfo ci) {
		if (!ModuleManager.DEATH_SCREEN.isEnabled()) return;
		AetherDeathScreen.veil(g, width, height, 1);
		ci.cancel();
	}

	@Inject(method = "visitText", at = @At("HEAD"), cancellable = true)
	private void aether$noText(ActiveTextCollector text, CallbackInfo ci) {
		if ((Object) this instanceof AetherDeathScreen) ci.cancel();
	}
}
