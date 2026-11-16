package dev.aether.util;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.network.HashedStack;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.world.inventory.ClickType;

/**
 * Asks the server for a full copy of the open container.
 * <p>
 * The server answers any container click whose state id doesn't match its own with the full container
 * contents. We send a click outside the window with nothing on the cursor (which does nothing) and a
 * state id that can never match, so the only effect is the server re-sending the real inventory.
 */
public final class Resync {
	private static final int OUTSIDE = -999;
	private static long last;
	/** True while we send our own close packet, so it isn't mistaken for the player closing a screen. */
	public static boolean closing;

	private Resync() {
	}

	public static void inventory() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.getConnection() == null) return;
		if (!mc.player.containerMenu.getCarried().isEmpty()) return;
		long now = System.currentTimeMillis();
		if (now - last < 150) return;
		last = now;
		int container = mc.player.containerMenu.containerId;
		mc.getConnection().send(new ServerboundContainerClickPacket(
			container, -1, (short) OUTSIDE, (byte) 0, ClickType.PICKUP, new Int2ObjectOpenHashMap<>(), HashedStack.EMPTY));
		closeIfNoScreen(container);
	}

	/**
	 * A vanilla client can only click its inventory with the inventory screen open, and it sends a close when
	 * the screen goes away. Anti-cheats (Grim's Inventory checks) track that: a click with no close after it
	 * reads as "inventory still open", and walking or hitting then gets you kicked. So when we click with no
	 * screen open, we close right after, like a quick open-click-close.
	 */
	public static void closeIfNoScreen(int container) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.getConnection() == null || container != 0) return;
		if (mc.screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) return;
		closing = true;
		try {
			mc.getConnection().send(new net.minecraft.network.protocol.game.ServerboundContainerClosePacket(0));
		} finally {
			closing = false;
		}
	}

	public static long lastResync() {
		return last;
	}
}
