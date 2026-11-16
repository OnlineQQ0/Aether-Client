package dev.aether.input;

import com.mojang.blaze3d.platform.InputConstants;

/**
 * A bind is a single int: GLFW key codes for the keyboard, {@link #MOUSE_OFFSET} + button for the mouse.
 */
public final class Bind {
	public static final int NONE = -1;
	public static final int MOUSE_OFFSET = 1000;

	private Bind() {
	}

	public static int mouse(int button) {
		return MOUSE_OFFSET + button;
	}

	public static boolean isMouse(int bind) {
		return bind >= MOUSE_OFFSET;
	}

	public static String name(int bind) {
		if (bind == NONE) return "NONE";
		if (isMouse(bind)) {
			int button = bind - MOUSE_OFFSET;
			return switch (button) {
				case 0 -> "LMB";
				case 1 -> "RMB";
				case 2 -> "MMB";
				default -> "MOUSE" + (button + 1);
			};
		}
		String name = InputConstants.Type.KEYSYM.getOrCreate(bind).getDisplayName().getString();
		return name.length() > 10 ? name.substring(0, 10) : name.toUpperCase();
	}
}
