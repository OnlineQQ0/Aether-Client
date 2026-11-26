package dev.aether.util;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * The game window's name and icon. The name carries the nick and the launcher profile, so two games running side by
 * side can be told apart in the taskbar and Alt+Tab. The nick is read from the current session, which an account
 * switcher replaces in game, and the title follows it.
 */
public final class GameWindow {
	private static final String PROFILE = System.getProperty("aether.instance", "");
	private static final int[] ICON_SIZES = {16, 32, 48, 128, 256};
	private static String titledNick;

	private GameWindow() {
	}

	public static String title() {
		String nick = Minecraft.getInstance().getUser().getName();
		return PROFILE.isEmpty() ? "Aether · " + nick : "Aether · " + nick + " · " + PROFILE;
	}

	public static void tick(Minecraft mc) {
		String nick = mc.getUser().getName();
		if (nick.equals(titledNick)) return;
		titledNick = nick;
		// the window's setTitle is redirected to title(), whoever calls it
		mc.getWindow().setTitle(title());
	}

	public static void setIcon(long window) throws IOException {
		List<ByteBuffer> pixels = new ArrayList<>(ICON_SIZES.length);
		try (MemoryStack stack = MemoryStack.stackPush()) {
			GLFWImage.Buffer icons = GLFWImage.malloc(ICON_SIZES.length, stack);
			for (int i = 0; i < ICON_SIZES.length; i++) {
				String path = "/assets/aether/textures/window/icon_" + ICON_SIZES[i] + ".png";
				try (InputStream in = GameWindow.class.getResourceAsStream(path)) {
					if (in == null) throw new IOException(path + " is missing from the jar");
					try (NativeImage image = NativeImage.read(in)) {
						ByteBuffer buffer = MemoryUtil.memAlloc(image.getWidth() * image.getHeight() * 4);
						pixels.add(buffer);
						buffer.asIntBuffer().put(image.getPixelsABGR());
						icons.position(i).width(image.getWidth()).height(image.getHeight()).pixels(buffer);
					}
				}
			}
			GLFW.glfwSetWindowIcon(window, icons.position(0));
		} finally {
			pixels.forEach(MemoryUtil::memFree);
		}
	}
}
