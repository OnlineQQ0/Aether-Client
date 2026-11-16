package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BindSetting;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.input.Bind;
import dev.aether.util.InventoryUtil;
import dev.aether.util.Resync;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;

/**
 * Phantom slots: the hotbar shows one slot while the server still has another selected.
 * <ul>
 *   <li>Vanilla only tells the server about a new slot on the next tick (or right before an attack/use).
 *   We send it the moment the slot changes, so a fast scroll + click can't go out in the wrong order.</li>
 *   <li>After respawning or changing dimension the client keeps its slot but the server may not:
 *   we re-announce the slot once the new player exists.</li>
 *   <li>Container clicks that the server rejected leave ghost items behind; a resync fixes the view.</li>
 * </ul>
 */
public class SlotFix extends Module {
	private final BoolSetting instantSync = bool("instant_sync", "Instant slot sync", true);
	private final BoolSetting respawnSync = bool("respawn_sync", "Resync after respawn", true);
	private final BoolSetting resyncOnClose = bool("resync_on_close", "Resync on inventory close", false);
	private final NumberSetting respawnDelay = number("respawn_delay", "Respawn sync delay", 5, 1, 20, 1, " ticks");
	private final BindSetting resyncKey = bindSetting("resync_key", "Manual resync key", Bind.NONE);

	private int respawnTimer = -1;
	private boolean resyncNextTick;
	private Object lastPlayer;

	public SlotFix() {
		super("slot_fix", "Slot Fix", "Keeps your hotbar slot in sync", Category.PLAYER, "slots");
	}

	/** Called whenever the local inventory's selected slot changes. */
	public void onSlotChanged() {
		if (isEnabled() && instantSync.get() && inGame()) InventoryUtil.syncSelectedSlot();
	}

	public void onContainerClosed() {
		// the close packet hasn't gone out yet, resync once it has
		if (isEnabled() && resyncOnClose.get() && inGame()) resyncNextTick = true;
	}

	@Override
	public void onTick() {
		if (resyncNextTick) {
			resyncNextTick = false;
			Resync.inventory();
		}
		if (mc.player != lastPlayer) {
			lastPlayer = mc.player;
			if (respawnSync.get()) respawnTimer = respawnDelay.intValue();
		}
		if (respawnTimer > 0 && --respawnTimer == 0) {
			respawnTimer = -1;
			// force the packet out even though the client thinks the server already knows this slot
			mc.getConnection().send(new ServerboundSetCarriedItemPacket(mc.player.getInventory().getSelectedSlot()));
			Resync.inventory();
		}
	}

	@Override
	public boolean onBindPressed(int bind) {
		if (bind == resyncKey.get() && inGame()) {
			Resync.inventory();
			mc.player.getInventory().setSelectedSlot(mc.player.getInventory().getSelectedSlot());
			return true;
		}
		return false;
	}
}
