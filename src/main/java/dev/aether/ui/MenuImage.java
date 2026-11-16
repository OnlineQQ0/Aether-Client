package dev.aether.ui;

import dev.aether.AetherClient;
import dev.aether.config.ConfigManager;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** The player's own picture behind the menus. Kept as a copy in the client's config folder. */
public final class MenuImage {
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("aether").resolve("background.png");
	private static final int MAX_SIDE = 2560;

	private static Identifier texture;
	private static int width, height;
	private static boolean loading, tried;

	private MenuImage() {
	}

	/** Draws the picture over the whole screen, cropped to fit; false when there isn't one (yet). */
	static boolean draw(GuiGraphics g, int w, int h) {
		if (texture == null) {
			if (!tried && !loading) load();
			return false;
		}
		float scale = Math.max(w / (float) width, h / (float) height);
		int dw = Math.round(width * scale), dh = Math.round(height * scale);
		g.blit(RenderPipelines.GUI_TEXTURED, texture, (w - dw) / 2, (h - dh) / 2, 0, 0, dw, dh, width, height, width, height, 0xFFFFFFFF);
		return true;
	}

	/** Reads and shrinks the picture off the render thread, then uploads it on it. */
	private static void load() {
		loading = true;
		tried = true;
		Thread thread = new Thread(() -> {
			try {
				BufferedImage image = Files.exists(FILE) ? ImageIO.read(FILE.toFile()) : null;
				if (image != null) upload(image);
			} catch (IOException | RuntimeException e) {
				AetherClient.LOG.warn("Could not read the menu picture", e);
			}
			loading = false;
		}, "Aether menu picture");
		thread.setDaemon(true);
		thread.start();
	}

	private static BufferedImage fit(BufferedImage image) {
		float scale = Math.min(1, MAX_SIDE / (float) Math.max(image.getWidth(), image.getHeight()));
		int w = Math.max(1, Math.round(image.getWidth() * scale)), h = Math.max(1, Math.round(image.getHeight() * scale));
		BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = out.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		g.drawImage(image, 0, 0, w, h, null);
		g.dispose();
		return out;
	}

	private static void upload(BufferedImage image) {
		BufferedImage fitted = fit(image);
		int w = fitted.getWidth(), h = fitted.getHeight();
		int[] pixels = fitted.getRGB(0, 0, w, h, null, 0, w);
		Minecraft.getInstance().execute(() -> {
			texture = Tex.picture("menu_image", w, h, pixels);
			width = w;
			height = h;
		});
	}

	/** Asks for a picture in the system's file dialog, off the render thread so the game keeps running. */
	public static void choose(Runnable onChosen) {
		Thread thread = new Thread(() -> {
			String path;
			try (MemoryStack stack = MemoryStack.stackPush()) {
				PointerBuffer filters = stack.mallocPointer(3);
				filters.put(stack.UTF8("*.png")).put(stack.UTF8("*.jpg")).put(stack.UTF8("*.jpeg")).flip();
				path = TinyFileDialogs.tinyfd_openFileDialog("Aether", "", filters, "PNG, JPG", false);
			}
			if (path == null) return;
			try {
				BufferedImage image = ImageIO.read(new File(path));
				if (image == null) return;
				BufferedImage fitted = fit(image);
				Files.createDirectories(FILE.getParent());
				ImageIO.write(fitted, "png", FILE.toFile());
				upload(fitted);
				Minecraft.getInstance().execute(() -> {
					ConfigManager.THEME.menuImage = true;
					ConfigManager.markDirty();
					onChosen.run();
				});
			} catch (IOException | RuntimeException e) {
				AetherClient.LOG.warn("Could not use the menu picture {}", path, e);
			}
		}, "Aether picture dialog");
		thread.setDaemon(true);
		thread.start();
	}

	public static boolean exists() {
		return texture != null || Files.exists(FILE);
	}
}
