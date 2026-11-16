package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.ui.L;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;

/** Asks before the pause menu's Disconnect button takes you off a server. */
public class LeaveConfirm extends Module {
	private final BoolSetting singleplayer = bool("singleplayer", "Also in singleplayer", false);

	private boolean confirmed;

	public LeaveConfirm() {
		super("leave_confirm", "Leave Confirmation", "Asks before you disconnect", Category.CHAT, "log-out");
		enabledByDefault = true;
	}

	/** Returns true to stop the disconnect and ask first. */
	public boolean intercept(Component message) {
		if (!isEnabled() || confirmed || !(mc.screen instanceof PauseScreen pause)) return false;
		if (mc.isLocalServer() && !singleplayer.get()) return false;
		var server = mc.getCurrentServer();
		String where = server != null ? server.name : L.tr("aether.leave_confirm.world", "this world");
		mc.setScreen(new ConfirmScreen(yes -> {
			if (yes) {
				confirmed = true;
				try {
					mc.disconnectFromWorld(message);
				} finally {
					confirmed = false;
				}
			} else {
				mc.setScreen(pause);
			}
		}, Component.literal(L.tr("aether.leave_confirm.title", "Leave %s?", where)),
			Component.literal(L.tr("aether.leave_confirm.text", "You will be disconnected from the server.")),
			Component.literal(L.tr("aether.leave_confirm.yes", "Leave")), Component.literal(L.tr("aether.leave_confirm.no", "Stay"))));
		return true;
	}
}
