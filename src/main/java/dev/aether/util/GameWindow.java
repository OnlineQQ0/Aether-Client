package dev.aether.util;

import com.mojang.blaze3d.platform.NativeImage;
import dev.aether.AetherClient;
import com.mojang.blaze3d.platform.Window;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.Kernel32Util;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.Win32Exception;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.ptr.IntByReference;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The game window's name and icon. The name carries the nick and the launcher profile, so two games running side by
 * side can be told apart in the taskbar and Alt+Tab. The nick is read from the current session, which an account
 * switcher replaces in game, and the title follows it.
 * <p>
 * Fullscreen, the window stays up while a screenshot tool is in front: GLFW minimizes a fullscreen window as soon as it
 * loses focus, so Print Screen used to hide the game under the snipping overlay. Its own minimizing is turned off, and
 * the game minimizes itself when anything other than such a tool comes to the front (Alt+Tab).
 */
public final class GameWindow {
	private static final String PROFILE = System.getProperty("aether.instance", "");
	private static final int[] ICON_SIZES = {16, 32, 48, 128, 256};
	private static final Set<String> CAPTURE_TOOLS = Set.of("screenclippinghost.exe", "snippingtool.exe", "screensketch.exe",
			"gamebar.exe", "sharex.exe", "lightshot.exe", "greenshot.exe", "flameshot.exe");
	private static String shownTitle, shownNick;
	private static boolean minimizesItself;
	private static WinDef.HWND checkedFront;
	private static boolean frontIsCaptureTool;
	private static boolean wasActive = true;

	private GameWindow() {
	}

	public static String title() {
		String nick = Minecraft.getInstance().getUser().getName();
		String title = PROFILE.isEmpty() ? "Aether · " + nick : "Aether · " + nick + " · " + PROFILE;
		return EcoMode.active() ? title + " · " + dev.aether.ui.L.tr("aether.window.eco", "eco") : title;
	}

	public static void retitle(Minecraft mc) {
		shownTitle = null;
		tick(mc);
	}

	public static void tick(Minecraft mc) {
		String nick = mc.getUser().getName();
		if (shownTitle == null || !nick.equals(shownNick)) {
			shownNick = nick;
			shownTitle = title();
			// the window's setTitle is redirected to title(), whoever calls it
			mc.getWindow().setTitle(shownTitle);
		}
		Window window = mc.getWindow();
		boolean active = mc.isWindowActive();
		if (minimizesItself && window.isFullscreen() && wasActive && !active) {
			// written down so a report of the game hiding or not hiding can be traced to who did it
			AetherClient.LOG.info("Aether window: focus lost in fullscreen, minimized already {}, in front {}", window.isMinimized(), frontName());
		}
		wasActive = active;
		if (!minimizesItself || !window.isFullscreen() || active || window.isMinimized()) {
			return;
		}
		if (captureToolInFront()) return;
		AetherClient.LOG.info("Aether window: minimizing, in front {}", frontName());
		GLFW.glfwIconifyWindow(window.handle());
	}

	private static String frontName() {
		WinDef.HWND front = User32.INSTANCE.GetForegroundWindow();
		return front == null ? "nothing" : processName(front);
	}

	public static void keepUpForScreenshots(long window) {
		if (Util.getPlatform() != Util.OS.WINDOWS) return;
		GLFW.glfwSetWindowAttrib(window, GLFW.GLFW_AUTO_ICONIFY, GLFW.GLFW_FALSE);
		minimizesItself = true;
	}

	private static boolean captureToolInFront() {
		WinDef.HWND front = User32.INSTANCE.GetForegroundWindow();
		// nothing in front for a moment while focus moves: decide on a later tick
		if (front == null) return true;
		if (front.equals(checkedFront)) return frontIsCaptureTool;
		checkedFront = front;
		frontIsCaptureTool = CAPTURE_TOOLS.contains(processName(front));
		return frontIsCaptureTool;
	}

	private static String processName(WinDef.HWND window) {
		IntByReference pid = new IntByReference();
		User32.INSTANCE.GetWindowThreadProcessId(window, pid);
		WinNT.HANDLE process = Kernel32.INSTANCE.OpenProcess(WinNT.PROCESS_QUERY_LIMITED_INFORMATION, false, pid.getValue());
		if (process == null) return "";
		try {
			String path = Kernel32Util.QueryFullProcessImageName(process, 0);
			return path.substring(path.lastIndexOf('\\') + 1).toLowerCase(Locale.ROOT);
		} catch (Win32Exception e) {
			return "";
		} finally {
			Kernel32.INSTANCE.CloseHandle(process);
		}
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
