package dev.aether.modules;

import com.mojang.blaze3d.platform.InputConstants;
import dev.aether.module.Category;
import dev.aether.module.Module;

/** Holds the sprint key for you; the game still decides when sprinting is allowed (hunger, sneaking, using items). */
public class AutoSprint extends Module {
	public AutoSprint() {
		super("auto_sprint", "Auto Sprint", "Always sprint when moving forward", Category.PLAYER, "chevrons-right");
	}

	@Override
	public void onTick() {
		if (mc.screen == null) mc.options.keySprint.setDown(true);
	}

	@Override
	public void onDisable() {
		// leave the key the way the keyboard has it
		var key = InputConstants.getKey(mc.options.keySprint.saveString());
		mc.options.keySprint.setDown(key.getType() == InputConstants.Type.KEYSYM && InputConstants.isKeyDown(mc.getWindow(), key.getValue()));
	}
}
