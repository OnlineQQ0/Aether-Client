package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.ui.Draw;
import dev.aether.util.Cooldowns;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * Item cooldowns as small bars with seconds left under the crosshair: vanilla items and a server's custom ones
 * (from the cooldowns the server sends, or learned from its "wait N seconds" messages).
 */
public class PearlTimer extends Module {
	private final BoolSetting all = bool("all", "Every item on cooldown (server's custom ones too)", true);
	private final BoolSetting pearls = bool("pearls", "Ender pearls", true).visibleWhen(() -> !all.get());
	private final BoolSetting windCharges = bool("wind_charges", "Wind charges", true).visibleWhen(() -> !all.get());
	private final BoolSetting held = bool("held", "Any held item on cooldown", true).visibleWhen(() -> !all.get());
	private final NumberSetting max = number("max", "At most", 4, 1, 8, 1, "").visibleWhen(all::get);
	private final BoolSetting seconds = bool("seconds", "Show seconds", true);
	private final BoolSetting hideWithHud = bool("hide_with_hud", "Hide while the HUD's cooldowns element is on", true);

	public PearlTimer() {
		super("pearl_timer", "Item Timer", "Cooldowns of your items at the crosshair", Category.HUD, "timer");
	}

	private boolean wanted(Identifier group) {
		if (all.get()) return true;
		var cd = mc.player.getCooldowns();
		if (pearls.get() && cd.getCooldownGroup(new ItemStack(Items.ENDER_PEARL)).equals(group)) return true;
		if (windCharges.get() && cd.getCooldownGroup(new ItemStack(Items.WIND_CHARGE)).equals(group)) return true;
		ItemStack hand = mc.player.getMainHandItem();
		if (!held.get() || hand.isEmpty()) return false;
		return cd.getCooldownGroup(hand).equals(group) || ItemStack.isSameItemSameComponents(Cooldowns.icon(group), hand);
	}

	public void renderHud(GuiGraphics g, float partial) {
		if (!isEnabled() || mc.player == null) return;
		if (hideWithHud.get() && dev.aether.module.ModuleManager.ITEM_HUD.showsCooldowns()) return;
		var active = Cooldowns.active();
		if (active.isEmpty()) return;
		List<Identifier> shown = new ArrayList<>();
		for (var e : active.entrySet()) {
			if (shown.size() >= (all.get() ? max.intValue() : 3)) break;
			if (wanted(e.getKey())) shown.add(e.getKey());
		}
		int cx = g.guiWidth() / 2, y = g.guiHeight() / 2 + 9;
		int bw = 28;
		for (Identifier group : shown) {
			ItemStack icon = Cooldowns.icon(group);
			float left = Cooldowns.fractionLeft(group);
			float secs = Cooldowns.secondsLeft(group);
			if (secs < 0) continue;
			if (!icon.isEmpty()) g.renderItem(icon, cx - bw / 2 - 18, y - 4);
			Draw.round(g, cx - bw / 2, y + 2, cx + bw / 2, y + 5, 1, 0x90000000);
			Draw.round(g, cx - bw / 2, y + 2, cx - bw / 2 + Math.max(2, Math.round(bw * (1 - left))), y + 5, 1, 0xFFB79CFF);
			if (seconds.get()) Draw.textShadow(g, secs >= 10 ? String.format("%.0fs", secs) : String.format("%.1fs", secs), cx + bw / 2 + 4, y, 0xFFFFFFFF);
			y += 17;
		}
	}
}
