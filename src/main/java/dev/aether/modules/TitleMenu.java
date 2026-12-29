package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;

/**
 * The client-styled title screen, the client's backdrop behind every menu outside a world, and the game's
 * own buttons, sliders and text fields drawn in the client's look. Turning the module off brings the game's own title screen back.
 */
public class TitleMenu extends Module {
	private final BoolSetting background = bool("background", "Client backdrop in menus", true);
	private final BoolSetting widgets = bool("widgets", "Client style for the game's buttons", true);
	private final dev.aether.setting.ModeSetting backdrop = mode("backdrop", "Backdrop", "Night", "Night", "Aurora", "Plain");
	private final BoolSetting smoothEntry = bool("smooth_entry", "Smooth world entry", true);
	private final BoolSetting winter = bool("winter", "Winter", true).visibleWhen(() -> dev.aether.ui.Winter.SEASON);

	public TitleMenu() {
		super("title_menu", "Main Menu", "The title screen and menus in the client's style", Category.MISC, "home");
		enabledByDefault = true;
		dev.aether.ui.WorldEntry.prepare();
	}

	public boolean customBackground() {
		return isEnabled() && background.get();
	}

	/** Night, Aurora or Plain. */
	public String backdrop() {
		return backdrop.get();
	}

	/** Snow over the menus while it is the season for it. */
	public boolean winter() {
		return winter.get();
	}

	/** The loading screen fades into the world instead of vanishing. */
	public boolean smoothEntry() {
		return isEnabled() && smoothEntry.get();
	}

	public boolean stylesWidgets() {
		return isEnabled() && widgets.get();
	}

	/**
	 * Whether a requested screen should become the client title screen: a vanilla title screen, or "nothing"
	 * with no world open (which the game turns into a title screen).
	 */
	public boolean replaces(Screen screen) {
		if (!isEnabled()) return false;
		return screen instanceof TitleScreen || screen == null && mc.level == null;
	}
}
