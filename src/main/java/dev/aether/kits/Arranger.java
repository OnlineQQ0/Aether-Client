package dev.aether.kits;

import dev.aether.AetherClient;
import dev.aether.ui.L;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.function.Function;

/**
 * Carries out a plan in the open inventory: ordinary clicks, one at a time, a fixed pause apart. Before each one the
 * real inventory has to look the way the plan expects. It ends at once when the player does anything, moves or is hurt,
 * and when the server won't have it.
 */
public final class Arranger {
	/** Ticks to let the server have its say, on top of the way there and back. */
	private static final int SETTLE = 6;

	private final Minecraft mc = Minecraft.getInstance();
	private final InventoryScreen screen;
	private final Function<Pockets, List<Click>> planner;
	private final int pause;
	private final Vec3 stood;
	private float health;

	private List<Click> clicks;
	private Pockets expected;
	private int next, wait;
	private boolean disturbed, retried, finished;
	private String failure;

	/** The planner is asked again when the server puts something back. */
	public Arranger(InventoryScreen screen, Function<Pockets, List<Click>> planner, int pause) {
		this.screen = screen;
		this.planner = planner;
		this.pause = pause;
		stood = mc.player.position();
		health = mc.player.getHealth();
		if (mc.player.inventoryMenu.getCarried().isEmpty()) plan();
		else finished = true;
	}

	private void plan() {
		expected = Carried.now(mc.player);
		clicks = planner.apply(expected);
		next = 0;
		finished = clicks.isEmpty();
	}

	public boolean finished() {
		return finished;
	}

	/** Why it gave up, for the player; null when it didn't. */
	public String failure() {
		return failure;
	}

	public void stop() {
		finished = true;
	}

	public void tick() {
		if (finished) return;
		LocalPlayer player = mc.player;
		boolean left = player == null || mc.screen != screen || player.containerMenu != player.inventoryMenu || player.isDeadOrDying();
		if (left || player.hurtTime > 0 || player.getHealth() < health || player.position().distanceToSqr(stood) > 1e-4) {
			finished = true;
			return;
		}
		health = player.getHealth();
		boolean asExpected = Carried.now(player).matches(expected);
		if (!asExpected && !disturbed) {
			// maybe only half of the server's answer: look again once it has all arrived
			disturbed = true;
			wait = settling();
			return;
		}
		if (--wait > 0) return;
		if (disturbed) {
			disturbed = false;
			if (!asExpected && !again()) return;
		}
		if (next == clicks.size()) {
			finished = true;
			return;
		}
		Click click = clicks.get(next++);
		expected.apply(click);
		mc.gameMode.handleInventoryMouseClick(player.inventoryMenu.containerId, Click.menuSlot(click.slot()), click.button(), click.type(), player);
		// after the last one stay to see whether the server agrees
		wait = next == clicks.size() ? settling() : pause;
	}

	private boolean again() {
		if (retried || !mc.player.inventoryMenu.getCarried().isEmpty()) {
			AetherClient.LOG.info("Kits: gave up at click {} of {}, the server keeps putting things back", next, clicks.size());
			failure = L.tr("aether.kits.refused", "The server put it back");
			finished = true;
			return false;
		}
		retried = true;
		plan();
		return !finished;
	}

	private int settling() {
		var info = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(mc.player.getUUID());
		return SETTLE + (info == null ? 0 : Math.min(40, info.getLatency() / 50));
	}
}
