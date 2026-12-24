package dev.aether.modules;

import dev.aether.mixin.MinecraftAccessor;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.ModeSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.setting.StringSetting;
import net.minecraft.client.KeyMapping;

import java.util.Arrays;

/** Repeats left/right clicks on independent timers and can hold movement keys, e.g. for AFK farms. */
public class AutoInput extends Module {
	private final BoolSetting left = bool("left", "Left button", false);
	private final ModeSetting leftMode = mode("left_mode", "Left mode", "Click", "Click", "Hold").visibleWhen(left::get);
	private final NumberSetting leftDelay = number("left_delay", "Left interval", 10, 1, 200, 1, " ticks").visibleWhen(() -> left.get() && leftMode.is("Click"));
	private final BoolSetting right = bool("right", "Right button", false);
	private final ModeSetting rightMode = mode("right_mode", "Right mode", "Click", "Click", "Hold").visibleWhen(right::get);
	private final NumberSetting rightDelay = number("right_delay", "Right interval", 10, 1, 200, 1, " ticks").visibleWhen(() -> right.get() && rightMode.is("Click"));
	private final BoolSetting forward = bool("hold_w", "Hold forward (W)", false);
	private final BoolSetting leftStrafe = bool("hold_a", "Hold left (A)", false);
	private final BoolSetting back = bool("hold_s", "Hold back (S)", false);
	private final BoolSetting rightStrafe = bool("hold_d", "Hold right (D)", false);
	private final BoolSetting pauseInMenus = bool("pause_in_menus", "Pause while a menu is open", true);
	private final StringSetting skipNicks = add(new StringSetting("skip_nicks", "Off for nicknames", "", 200, "nick1, nick2"));
	private final BoolSetting hud = bool("hud", "Show status on HUD", true);

	private int leftTimer;
	private int rightTimer;
	private boolean[] heldByUs = new boolean[6];

	public AutoInput() {
		super("auto_input", "Auto Input", "Timed clicks and held keys", Category.PLAYER, "cursor");
	}

	/** The list and the nick the answer below was worked out for. */
	private String checkedList, checkedNick;
	private boolean blocked;

	public boolean blockedForThisAccount() {
		String list = skipNicks.get(), nick = mc.getUser().getName();
		if (!list.equals(checkedList) || !nick.equals(checkedNick)) {
			checkedList = list;
			checkedNick = nick;
			blocked = Arrays.stream(list.split(",")).map(String::trim).anyMatch(nick::equalsIgnoreCase);
		}
		return blocked;
	}

	private KeyMapping[] keys() {
		var o = mc.options;
		return new KeyMapping[]{o.keyUp, o.keyLeft, o.keyDown, o.keyRight, o.keyAttack, o.keyUse};
	}

	private void hold(int index, boolean want) {
		KeyMapping key = keys()[index];
		if (want) {
			key.setDown(true);
			heldByUs[index] = true;
		} else if (heldByUs[index]) {
			// hand the key back to the real keyboard/mouse state
			key.setDown(false);
			heldByUs[index] = false;
		}
	}

	@Override
	public void onTick() {
		boolean active = !blockedForThisAccount() && !(pauseInMenus.get() && mc.screen != null);
		hold(0, active && forward.get());
		hold(1, active && leftStrafe.get());
		hold(2, active && back.get());
		hold(3, active && rightStrafe.get());
		hold(4, active && left.get() && leftMode.is("Hold"));
		hold(5, active && right.get() && rightMode.is("Hold"));
		if (!active) return;

		MinecraftAccessor invoker = (MinecraftAccessor) mc;
		if (left.get() && leftMode.is("Click") && ++leftTimer >= leftDelay.intValue()) {
			leftTimer = 0;
			invoker.aether$startAttack();
		}
		if (right.get() && rightMode.is("Click") && ++rightTimer >= rightDelay.intValue() && !mc.player.isUsingItem()) {
			rightTimer = 0;
			invoker.aether$startUseItem();
		}
	}

	@Override
	public void onDisable() {
		for (int i = 0; i < heldByUs.length; i++) hold(i, false);
		leftTimer = rightTimer = 0;
	}

	public String hudText() {
		if (!isEnabled() || !hud.get()) return null;
		if (blockedForThisAccount()) return "Auto Input: off for this nick";
		StringBuilder sb = new StringBuilder("Auto Input:");
		if (left.get()) sb.append(" LMB ").append(leftMode.is("Hold") ? "hold" : leftDelay.intValue() + "t");
		if (right.get()) sb.append(" RMB ").append(rightMode.is("Hold") ? "hold" : rightDelay.intValue() + "t");
		String moves = (forward.get() ? "W" : "") + (leftStrafe.get() ? "A" : "") + (back.get() ? "S" : "") + (rightStrafe.get() ? "D" : "");
		if (!moves.isEmpty()) sb.append(" ").append(moves);
		return sb.toString();
	}
}
