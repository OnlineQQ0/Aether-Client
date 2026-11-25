package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;

/** Defences against what a server can do to the client. Each one can be turned off if it gets in the way somewhere. */
public class Protection extends Module {
	private final BoolSetting hideMods = bool("hide_mods", "Hide mods from signs and anvils", true);
	private final BoolSetting packsInside = bool("local_packs", "Block packs from local addresses", true);
	private final BoolSetting limits = bool("limits", "Limit particles and boss bars", true);
	private final BoolSetting flood = bool("flood", "Leave on a packet flood", true);
	private final BoolSetting fonts = bool("fonts", "Safe fonts on old FreeType", true);

	public Protection() {
		super("protection", "Protection", "Shields the client from servers", Category.CHAT, "shield");
		enabledByDefault = true;
	}

	public boolean hideMods() {
		return isEnabled() && hideMods.get();
	}

	public boolean blockInsidePacks() {
		return isEnabled() && packsInside.get();
	}

	public boolean limits() {
		return isEnabled() && limits.get();
	}

	public boolean leaveOnFlood() {
		return isEnabled() && flood.get();
	}

	public boolean safeFonts() {
		return isEnabled() && fonts.get();
	}
}
