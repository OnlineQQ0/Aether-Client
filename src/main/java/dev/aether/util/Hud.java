package dev.aether.util;

import dev.aether.module.ModuleManager;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

public final class Hud {
	private Hud() {
	}

	public static void render(GuiGraphics g, DeltaTracker delta) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.options.hideGui) return;
		ModuleManager.HIT_REG.onFrame();
		dev.aether.ui.Draw.pixelScale = (float) mc.getWindow().getGuiScale();
		float partial = delta.getGameTimeDeltaPartialTick(true);
		FxParticles.render(g);
		ModuleManager.NAMETAGS.renderHud(g, partial);
		ModuleManager.DAMAGE_NUMBERS.renderHud(g);
		ModuleManager.TRAJECTORIES.renderHud(g);
		ModuleManager.FRIENDLY_FIRE.renderHud(g);
		ModuleManager.PEARL_TIMER.renderHud(g, delta.getGameTimeDeltaPartialTick(true));
		ModuleManager.ITEM_HUD.renderHud(g);
		ModuleManager.SCREENSHOTS.renderHud(g);

		String input = ModuleManager.AUTO_INPUT.hudText();
		if (input != null) dev.aether.ui.Draw.textShadow(g, input, 4, 4, 0xFFB79CFF);

		if (ModuleManager.TOTEM_FIX.isUnconfirmed()) {
			String text = dev.aether.ui.L.tr("aether.hud.totem", "Totem not confirmed by server");
			int x = g.guiWidth() / 2 - dev.aether.ui.Draw.width(text) / 2;
			int y = g.guiHeight() / 2 + 14;
			boolean blink = (System.currentTimeMillis() / 250) % 2 == 0;
			dev.aether.ui.Draw.textShadow(g, text, x, y, blink ? 0xFFFF4D5E : 0xFFFFB020);
		}
	}
}
