package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;

/**
 * Dropped items behave like things: they tumble while they fall and then lie flat where they landed, each facing
 * its own way, instead of hovering and spinning. Only how they are drawn changes.
 */
public class ItemPhysics extends Module {
	private final BoolSetting tumble = bool("tumble", "Tumble while falling", true);

	public ItemPhysics() {
		super("item_physics", "Item Physics", "Drops fall, tumble and lie flat", Category.RENDER, "package");
	}

	public boolean tumbles() {
		return tumble.get();
	}
}
