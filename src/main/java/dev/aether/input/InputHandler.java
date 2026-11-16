package dev.aether.input;

import dev.aether.config.ConfigManager;
import dev.aether.module.Module;
import dev.aether.module.ModuleManager;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

import java.util.HashSet;
import java.util.Set;

/**
 * Receives raw key and mouse button events (from the input mixins) and routes them to module binds.
 * Binds only fire while no screen is open, so typing in chat never triggers anything.
 */
public final class InputHandler {
	private static final Set<Integer> HELD = new HashSet<>();

	private InputHandler() {
	}

	/** @return true if the event was consumed and vanilla should not see it. */
	public static boolean onKey(int key, int action) {
		if (key == GLFW.GLFW_KEY_UNKNOWN) return false;
		return dispatch(key, action);
	}

	public static boolean onMouse(int button, int action) {
		return dispatch(Bind.mouse(button), action);
	}

	public static boolean isHeld(int bind) {
		return HELD.contains(bind);
	}

	private static boolean dispatch(int bind, int action) {
		Minecraft mc = Minecraft.getInstance();
		if (action == GLFW.GLFW_RELEASE) {
			if (HELD.remove(bind)) {
				for (Module m : ModuleManager.all()) if (m.isEnabled()) m.onBindReleased(bind);
			}
			return false;
		}
		if (action != GLFW.GLFW_PRESS || mc.screen != null || mc.player == null) return false;
		HELD.add(bind);

		boolean consumed = false;
		for (Module m : ModuleManager.all()) {
			if (m.bind == bind) {
				m.toggle();
				ConfigManager.markDirty();
			}
			if (m.isEnabled() && m.onBindPressed(bind)) consumed = true;
		}
		return consumed;
	}

	/** Releases everything, e.g. when a screen opens and we stop receiving release events. */
	public static void releaseAll() {
		for (int bind : HELD.toArray(new Integer[0])) dispatch(bind, GLFW.GLFW_RELEASE);
	}
}
