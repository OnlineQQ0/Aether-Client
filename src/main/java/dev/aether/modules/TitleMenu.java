package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.ModeSetting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;

/**
 * The client-styled title screen, the client's backdrop behind every menu outside a world, and the game's
 * own buttons, sliders and text fields drawn in the client's look. Turning the module off brings the game's own title screen back.
 */
public class TitleMenu extends Module {
	private final BoolSetting background = bool("background", "Client backdrop in menus", true);
	private final BoolSetting widgets = bool("widgets", "Client style for the game's buttons", true);
	private final ModeSetting backdrop = mode("scene", "Backdrop", "Lake", "Lake", "Clouds", "Valley", "Night", "Aurora", "Plain");
	private final ModeSetting pose = mode("pose", "Pose", "Sits", "Sits", "Fishes", "Stands", "Waves", "Floats", "Nobody");
	private final ModeSetting buttons = mode("buttons", "Buttons", "Rows", "Rows", "Orbit", "Cards");
	private final ModeSetting detail = mode("detail", "Detail", "High", "High", "Low", "Still");
	private final BoolSetting smoothEntry = bool("smooth_entry", "Smooth world entry", true);
	private final BoolSetting winter = bool("winter", "Winter", true).visibleWhen(() -> dev.aether.ui.Winter.SEASON);

	public TitleMenu() {
		super("title_menu", "Main Menu", "The title screen and menus in the client's style", Category.MISC, "home");
		enabledByDefault = true;
		dev.aether.ui.WorldEntry.prepare();
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			dev.aether.ui.LiveBackdrop.releaseUnused();
			dev.aether.ui.AetherTitleScreen.releaseUnused();
		});
	}

	public boolean customBackground() {
		return isEnabled() && background.get();
	}

	/** Lake, Clouds and Valley are alive, Night, Aurora and Plain are pictures. */
	public ModeSetting backdrop() {
		return backdrop;
	}

	/** How the player stands in front of it, or Nobody. */
	public ModeSetting pose() {
		return pose;
	}

	public ModeSetting buttons() {
		return buttons;
	}

	/** High, Low for weak computers, Still for a backdrop that is drawn once. */
	public ModeSetting detail() {
		return detail;
	}

	/** The detail in use: Low instead of High on a computer that turned out too slow for it. */
	public String detailNow() {
		return slow && detail.is("High") ? "Low" : detail.get();
	}

	/**
	 * Asked every tick of the main menu. After four slow seconds in a row Low is tried; when that isn't faster, something else
	 * holds the frames back (a limit in the driver, another program), and High stays. Decided once until the next start.
	 */
	public void watchSpeed() {
		if (settled || !detail.is("High") || !mc.isWindowActive() || mc.getOverlay() != null) {
			slowTicks = 0;
			return;
		}
		if (slow) {
			if (++slowTicks < 60) return;
			settled = true;
			slow = mc.getFps() > slowFrames * 1.25f;
			return;
		}
		slowTicks = mc.getFps() < menuFrames(260) * 0.55f ? slowTicks + 1 : 0;
		if (slowTicks < 80) return;
		slow = true;
		slowTicks = 0;
		slowFrames = mc.getFps();
	}

	public void chooseDetail(String mode) {
		detail.set(mode);
		slow = false;
		settled = true;
	}

	private boolean slow, settled;
	private int slowTicks, slowFrames;

	/**
	 * How many frames a second the menus outside a world get: the rate of the screen divided by a whole number, 90 at most.
	 * The game's own 60 don't fit into most screens, so some pictures would stay longer than others.
	 */
	public int menuFrames(int limit) {
		if (!isEnabled()) return limit;
		if (!mc.isWindowActive()) return Math.min(limit, 30);
		long now = net.minecraft.util.Util.getMillis();
		if (now - screenSeen > 1000) {
			screenSeen = now;
			int rate = Math.max(30, mc.getWindow().getRefreshRate());
			menuFrames = Math.ceilDiv(rate, Math.ceilDiv(rate - 2, 90));
		}
		// with vsync the screen itself sets the pace; a limit just below it would miss every other picture
		int frames = mc.options.enableVsync().get() ? menuFrames + 3 : menuFrames;
		return Math.min(frames, mc.options.framerateLimit().get());
	}

	private long screenSeen;
	private int menuFrames;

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
