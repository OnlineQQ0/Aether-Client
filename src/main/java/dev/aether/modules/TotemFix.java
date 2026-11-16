package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.util.NetUtil;
import dev.aether.util.Resync;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Phantom totems: the client shows a totem in the offhand that the server doesn't have yet (or at all),
 * so you die holding it.
 * <ul>
 *   <li>Vanilla handles the swap-hands key on the next client tick; we send it the moment the key goes
 *   down, up to 50 ms earlier, which is often the difference with a lethal hit in flight.</li>
 *   <li>An offhand change made by the client is "pending" until the server confirms it. If the
 *   confirmation never comes we ask the server for the real inventory, so what you see is what you have.</li>
 *   <li>While at low health the offhand is re-verified regularly.</li>
 * </ul>
 */
public class TotemFix extends Module {
	private final BoolSetting instantSwap = bool("instant_swap", "Instant offhand swap", true);
	private final BoolSetting verify = bool("verify", "Verify offhand with server", true);
	private final NumberSetting lowHealth = number("low_health", "Low health check", 8, 0, 20, 1, " hp");
	private final NumberSetting interval = number("interval", "Low health interval", 2, 0.5, 10, 0.5, "s");
	private final BoolSetting warning = bool("warning", "Unconfirmed totem warning", true);

	private long pendingSince = -1;
	private boolean expectEcho;
	private long lastVerified;
	private boolean lastHadTotem;

	public TotemFix() {
		super("totem_fix", "Totem Fix", "No more phantom totems", Category.COMBAT, "totem");
	}

	/** Swap-hands key pressed with no screen open. Returns true if we sent the swap ourselves. */
	public boolean onSwapKey() {
		if (!isEnabled() || !instantSwap.get() || !inGame() || mc.player.isSpectator()) return false;
		mc.getConnection().send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO, Direction.DOWN));
		markPending(true);
		return true;
	}

	/** The client sent something that changes the offhand. */
	public void markPending(boolean echoExpected) {
		if (!isEnabled() || !verify.get()) return;
		pendingSince = System.currentTimeMillis();
		expectEcho = echoExpected;
	}

	/** Server sent the offhand slot (or the whole inventory). */
	public void onServerOffhand() {
		pendingSince = -1;
		lastVerified = System.currentTimeMillis();
	}

	public boolean isUnconfirmed() {
		return isEnabled() && warning.get() && pendingSince >= 0 && hasTotem() && System.currentTimeMillis() - pendingSince > 120;
	}

	private boolean hasTotem() {
		ItemStack off = mc.player.getOffhandItem();
		return off.is(Items.TOTEM_OF_UNDYING) || mc.player.getMainHandItem().is(Items.TOTEM_OF_UNDYING);
	}

	@Override
	public void onTick() {
		long now = System.currentTimeMillis();
		boolean hasTotem = mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING);
		// an offhand totem that appeared without the server telling us is a prediction, verify it
		if (hasTotem && !lastHadTotem && pendingSince < 0 && now - lastVerified > 250) markPending(false);
		lastHadTotem = hasTotem;

		if (!verify.get()) return;
		long timeout = Math.max(250, NetUtil.ping() * 2L + 100);
		if (pendingSince >= 0 && now - pendingSince > timeout) {
			// clicks are not echoed when the server agrees, only swaps are; silence after a click is fine
			if (expectEcho) Resync.inventory();
			pendingSince = -1;
			lastVerified = now;
		}

		if (hasTotem && lowHealth.get() > 0 && mc.player.getHealth() <= lowHealth.get() && now - lastVerified > interval.get() * 1000 && mc.screen == null) {
			Resync.inventory();
			lastVerified = now;
		}
	}
}
