package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.ui.AetherDeathScreen;
import dev.aether.util.Deaths;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;

/** Who killed the player, with what and where, on a quiet veil in place of the game's red screen. */
public class DeathScreen extends Module {
	/** The life whose end is on the screen, and since when: the game closes and opens the screen again as it likes. */
	private int life = -1;
	private long since;

	public DeathScreen() {
		super("death_screen", "Death Screen", "Who, with what and where", Category.MISC, "ghost");
	}

	public net.minecraft.client.gui.screens.DeathScreen open(Component message, boolean hardcore, LocalPlayer player) {
		if (life != Deaths.life()) {
			life = Deaths.life();
			since = System.nanoTime();
		}
		return new AetherDeathScreen(message, hardcore, player, since);
	}
}
