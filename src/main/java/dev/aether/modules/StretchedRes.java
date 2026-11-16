package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.ModeSetting;
import dev.aether.setting.NumberSetting;

/**
 * Stretched resolution: the world is drawn as if the screen had another aspect ratio (e.g. 4:3) and stretched
 * to fill the window, so everything looks wider. Menus, inventory and the HUD keep the real shape.
 */
public class StretchedRes extends Module {
	private final ModeSetting ratio = mode("ratio", "Aspect ratio", "4:3", "4:3", "5:4", "3:2", "16:10", "Custom");
	private final NumberSetting width = number("width", "Width", 1440, 640, 3840, 10, "px").visibleWhen(() -> ratio.is("Custom"));
	private final NumberSetting height = number("height", "Height", 1080, 480, 2160, 10, "px").visibleWhen(() -> ratio.is("Custom"));

	public StretchedRes() {
		super("stretched_res", "Stretched Resolution", "Play stretched like 4:3", Category.RENDER, "monitor");
	}

	/** Aspect ratio to render the world with, instead of the window's. */
	public float aspect(float window) {
		if (!isEnabled()) return window;
		return switch (ratio.get()) {
			case "4:3" -> 4 / 3f;
			case "5:4" -> 5 / 4f;
			case "3:2" -> 3 / 2f;
			case "16:10" -> 16 / 10f;
			default -> (float) (width.get() / height.get());
		};
	}
}
