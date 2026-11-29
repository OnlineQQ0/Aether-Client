package dev.aether.modules;

import com.mojang.blaze3d.platform.NativeImage;
import dev.aether.AetherClient;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.ui.Draw;
import dev.aether.ui.L;
import dev.aether.util.Chat;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import org.lwjgl.glfw.GLFW;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;

/**
 * After a screenshot: a preview in the corner and buttons to open, copy or delete it, both as keys while the
 * preview shows (O, C, Delete) and as clickable buttons in chat.
 */
public class Screenshots extends Module {
	private static final Identifier PREVIEW = Identifier.fromNamespaceAndPath(AetherClient.MOD_ID, "screenshot_preview");
	private static final long SHOW_MS = 7000;

	private final BoolSetting preview = bool("preview", "Preview in the corner", true);
	private final BoolSetting keys = bool("keys", "O / C / Delete while it shows", true);
	private final BoolSetting chatButtons = bool("chat_buttons", "Buttons in chat", true);

	private File file;
	private long shownAt;
	private int imageW = 16, imageH = 9;
	private DynamicTexture texture;

	public Screenshots() {
		super("screenshots", "Screenshots", "Preview, copy or delete right after taking one", Category.MISC, "camera");
		enabledByDefault = true;
	}

	/** The game's "Saved screenshot as ..." message; it links the file it saved. */
	public void onSaved(Component message) {
		if (!isEnabled()) return;
		File saved = findFile(message);
		if (saved == null) return;
		mc.execute(() -> show(saved));
	}

	private static File findFile(Component c) {
		if (c.getStyle().getClickEvent() instanceof ClickEvent.OpenFile open) return new File(open.path());
		if (c.getContents() instanceof TranslatableContents tr) {
			for (Object arg : tr.getArgs()) {
				if (arg instanceof Component inner) {
					File f = findFile(inner);
					if (f != null) return f;
				}
			}
		}
		for (Component sibling : c.getSiblings()) {
			File f = findFile(sibling);
			if (f != null) return f;
		}
		return null;
	}

	private boolean visible() {
		return file != null && System.currentTimeMillis() - shownAt < SHOW_MS;
	}

	private void show(File saved) {
		file = saved;
		shownAt = System.currentTimeMillis();
		if (preview.get()) {
			try (InputStream in = Files.newInputStream(saved.toPath())) {
				NativeImage image = NativeImage.read(in);
				imageW = image.getWidth();
				imageH = image.getHeight();
				if (texture != null) mc.getTextureManager().release(PREVIEW);
				texture = new DynamicTexture(() -> "aether screenshot preview", image);
				mc.getTextureManager().register(PREVIEW, texture);
			} catch (Exception e) {
				AetherClient.LOG.warn("Could not load screenshot preview", e);
				texture = null;
			}
		}
		if (chatButtons.get()) {
			String name = saved.getName();
			MutableComponent line = Component.literal(L.tr("aether.screenshots.saved", "Screenshot:") + " ").withStyle(ChatFormatting.GRAY);
			line.append(button(L.tr("aether.screenshots.open", "Open"), "open", name, ChatFormatting.AQUA));
			line.append(" ").append(button(L.tr("aether.screenshots.copy", "Copy"), "copy", name, ChatFormatting.GREEN));
			line.append(" ").append(button(L.tr("aether.screenshots.folder", "Folder"), "folder", name, ChatFormatting.YELLOW));
			line.append(" ").append(button(L.tr("aether.screenshots.delete", "Delete"), "delete", name, ChatFormatting.RED));
			Chat.info(line);
		}
	}

	private static Component button(String text, String action, String name, ChatFormatting color) {
		return Component.literal("[" + text + "]").withStyle(s -> s.withColor(color)
			.withClickEvent(new ClickEvent.RunCommand("aether_shot " + action + " " + name))
			.withHoverEvent(new HoverEvent.ShowText(Component.literal(name))));
	}

	private File resolve(String name) {
		File f = new File(new File(mc.gameDirectory, "screenshots"), new File(name).getName());
		return f.isFile() ? f : null;
	}

	/** /aether_shot open|copy|folder|delete <file> from the chat buttons. */
	public void run(String action, String name) {
		File f = resolve(name);
		if (f == null && !action.equals("folder")) {
			dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.CAPTURE, L.tr("aether.screenshots.missing", "That screenshot is gone"));
			return;
		}
		switch (action) {
			case "open" -> Util.getPlatform().openFile(f);
			case "folder" -> Util.getPlatform().openFile(new File(mc.gameDirectory, "screenshots"));
			case "copy" -> copy(f);
			case "delete" -> delete(f);
			default -> {
			}
		}
	}

	/** The image itself onto the clipboard (Windows), so it pastes into Discord, Telegram or Paint. */
	private void copy(File f) {
		if (Util.getPlatform() != Util.OS.WINDOWS) {
			mc.keyboardHandler.setClipboard(f.getAbsolutePath());
			dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.CAPTURE, L.tr("aether.screenshots.copied_path", "Copied the file path"));
			return;
		}
		Util.ioPool().execute(() -> {
			try {
				ProcessBuilder pb = new ProcessBuilder("powershell", "-NoProfile", "-STA", "-Command",
					"Add-Type -AssemblyName System.Windows.Forms,System.Drawing; $i=[System.Drawing.Image]::FromFile($env:AETHER_SHOT); [System.Windows.Forms.Clipboard]::SetImage($i); $i.Dispose()");
				// the path goes in through the environment, never into the command text
				pb.environment().put("AETHER_SHOT", f.getAbsolutePath());
				int code = pb.start().waitFor();
				mc.execute(() -> dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.CAPTURE, code == 0 ? L.tr("aether.screenshots.copied", "Screenshot copied, paste it anywhere") : L.tr("aether.screenshots.copy_failed", "Could not copy the screenshot")));
			} catch (Exception e) {
				AetherClient.LOG.warn("Could not copy screenshot", e);
			}
		});
	}

	private void delete(File f) {
		try {
			Files.deleteIfExists(f.toPath());
			if (f.equals(file)) file = null;
			dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.CAPTURE, L.tr("aether.screenshots.deleted", "Screenshot deleted"));
		} catch (Exception e) {
			dev.aether.util.Notify.show(dev.aether.util.Notify.Kind.CAPTURE, L.tr("aether.screenshots.delete_failed", "Could not delete the screenshot"));
		}
	}

	/** O, C and Delete act on the screenshot while its preview shows. */
	public boolean onKey(int key) {
		if (!isEnabled() || !keys.get() || !visible() || mc.screen != null) return false;
		switch (key) {
			case GLFW.GLFW_KEY_O -> Util.getPlatform().openFile(file);
			case GLFW.GLFW_KEY_C -> copy(file);
			case GLFW.GLFW_KEY_DELETE -> delete(file);
			default -> {
				return false;
			}
		}
		shownAt = 0;
		return true;
	}

	public void renderHud(GuiGraphics g) {
		if (!isEnabled() || !preview.get() || !visible() || texture == null) return;
		long age = System.currentTimeMillis() - shownAt;
		// slide in, stay, fade out
		float in = Math.min(1, age / 250f), out = Math.min(1, (SHOW_MS - age) / 400f);
		float e = 1 - (1 - in) * (1 - in) * (1 - in);
		int tw = 132, th = Math.max(20, Math.round(tw * imageH / (float) imageW));
		// bottom right, above the hotbar row, clear of the chat; slides in from the edge
		int x = g.guiWidth() - tw - 8 + Math.round((1 - e) * (tw + 14)), y = g.guiHeight() - th - 64;
		Draw.fade = out;
		Draw.round(g, x - 3, y - 3, x + tw + 3, y + th + 26, 4, 0xD00B0D14);
		Draw.outline(g, x - 3, y - 3, x + tw + 3, y + th + 26, 4, dev.aether.config.ConfigManager.THEME.accent(0xB0));
		g.blit(RenderPipelines.GUI_TEXTURED, PREVIEW, x, y, 0, 0, tw, th, imageW, imageH, imageW, imageH, Draw.fa(0xFFFFFFFF));
		Draw.scaled(g, L.tr("aether.screenshots.saved_short", "Screenshot saved"), x, y + th + 4, 0.8f, 0xFFFFFFFF, false);
		if (keys.get()) Draw.scaled(g, L.tr("aether.screenshots.keys", "O open  •  C copy  •  Del delete"), x, y + th + 14, 0.7f, 0xFF8A8F9C, false);
		Draw.fade = 1;
	}
}
