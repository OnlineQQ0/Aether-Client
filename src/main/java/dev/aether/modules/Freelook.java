package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BindSetting;
import dev.aether.setting.ModeSetting;
import net.minecraft.client.CameraType;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

/**
 * Look around without turning: while the key is held (or toggled) the mouse moves a third-person camera and
 * the player keeps facing where it was, so movement and aim are untouched.
 */
public class Freelook extends Module {
	private final BindSetting key = bindSetting("key", "Freelook key", GLFW.GLFW_KEY_LEFT_ALT);
	private final ModeSetting mode = mode("mode", "Mode", "Hold", "Hold", "Toggle");

	private boolean active;
	private float yaw, pitch;
	private CameraType before;

	public Freelook() {
		super("freelook", "Freelook", "Look around while running straight", Category.PLAYER, "move");
	}

	public boolean active() {
		return active && isEnabled() && mc.player != null;
	}

	private void start() {
		if (mc.player == null || active) return;
		active = true;
		yaw = mc.player.getYRot();
		pitch = mc.player.getXRot();
		before = mc.options.getCameraType();
		if (before.isFirstPerson()) mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
	}

	private void stop() {
		if (!active) return;
		active = false;
		if (before != null) mc.options.setCameraType(before);
	}

	@Override
	public boolean onBindPressed(int bind) {
		if (bind != key.get()) return false;
		if (mode.is("Toggle") && active) stop();
		else start();
		return false;
	}

	@Override
	public void onBindReleased(int bind) {
		if (bind == key.get() && mode.is("Hold")) stop();
	}

	@Override
	public void onDisable() {
		stop();
	}

	@Override
	public void onTick() {
		// a screen opening (inventory, chat) ends a held freelook, since the release would be missed
		if (active && mode.is("Hold") && mc.screen != null) stop();
	}

	/** Mouse movement while active: same sensitivity as Entity.turn. */
	public void turn(double dx, double dy) {
		yaw += (float) dx * 0.15f;
		pitch = Mth.clamp(pitch + (float) dy * 0.15f, -90, 90);
	}

	public float yaw() {
		return yaw;
	}

	public float pitch() {
		return pitch;
	}
}
