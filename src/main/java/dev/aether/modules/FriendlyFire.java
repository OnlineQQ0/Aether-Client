package dev.aether.modules;

import dev.aether.friends.Friends;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.module.ModuleManager;
import dev.aether.setting.BoolSetting;
import dev.aether.ui.Draw;
import dev.aether.ui.L;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.TridentItem;

/**
 * Projectile version of the friend pass-through: the held bow / trident / throwable is simulated and, if it
 * would land on a friend, you get a warning and (optionally) the shot is held back.
 */
public class FriendlyFire extends Module {
	private final BoolSetting warn = bool("warn", "Warning at crosshair", true);
	private final BoolSetting block = bool("block", "Hold the shot", true);

	private Entity friendInLine;

	public FriendlyFire() {
		super("friendly_fire", "Friendly Fire Guard", "Arrows and pearls won't hit friends", Category.COMBAT, "shield-alert");
	}

	@Override
	public void onTick() {
		friendInLine = null;
		if (Friends.pvp || !friendAround()) return;
		Entity hit = ModuleManager.TRAJECTORIES.predictHeldHit();
		if (hit != null && Friends.isFriend(hit)) friendInLine = hit;
	}

	/** Working out where a throw would land is only worth it with a friend in sight. */
	private boolean friendAround() {
		if (Friends.none()) return false;
		for (var player : mc.level.players()) if (Friends.isFriend(player)) return true;
		return false;
	}

	@Override
	public void onDisable() {
		friendInLine = null;
	}

	/** A bow or trident release: while a friend is in the line the draw is simply kept. */
	public boolean holdRelease() {
		if (!isEnabled() || !block.get() || mc.player == null) return false;
		var item = mc.player.getUseItem().getItem();
		if (!(item instanceof BowItem || item instanceof TridentItem)) return false;
		onTick();
		return friendInLine != null;
	}

	/** A throw (pearl, snowball, potion) or a loaded crossbow: refused while it would hit a friend. */
	public boolean refuseUse() {
		if (!isEnabled() || !block.get() || mc.player == null || mc.player.isUsingItem()) return false;
		var item = mc.player.getMainHandItem().getItem();
		if (item instanceof BowItem || item instanceof TridentItem) return false;
		if (item instanceof CrossbowItem && !CrossbowItem.isCharged(mc.player.getMainHandItem())) return false;
		onTick();
		return friendInLine != null;
	}

	public void renderHud(GuiGraphics g) {
		if (!isEnabled() || !warn.get() || friendInLine == null) return;
		String text = L.tr("aether.friendly_fire.warning", "Friend in the line: %s", friendInLine.getName().getString());
		boolean blink = (System.currentTimeMillis() / 300) % 2 == 0;
		Draw.textShadow(g, text, g.guiWidth() / 2 - Draw.width(text) / 2, g.guiHeight() / 2 - 22, blink ? 0xFFFF4D5E : 0xFFFFB020);
	}
}
