package dev.aether.modules;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import dev.aether.AetherClient;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.ColorSetting;
import dev.aether.setting.NumberSetting;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Colour, brightness and speed of the glint on enchanted things. The two glint textures of the game or the resource
 * pack are dyed in place, so everything that draws a glint, other mods too, gets it for nothing. That happens once
 * after a change of the settings or the packs.
 */
public class Glint extends Module {
	private final ColorSetting color = add(new ColorSetting("color", "Color", 0xFF9A80F0, false));
	private final NumberSetting brightness = number("brightness", "Brightness", 100, 0, 200, 5, "%");
	private final NumberSetting speed = number("speed", "Speed", 100, 0, 200, 5, "%");

	private final List<Sheen> sheens = List.of(new Sheen(ItemRenderer.ENCHANTED_GLINT_ITEM), new Sheen(ItemRenderer.ENCHANTED_GLINT_ARMOR));
	private int dyedColor;
	private double dyedBrightness;

	/** The glint's own time: with a changed speed it goes on from where it is instead of jumping. */
	private double time;
	private long lastTime;

	public Glint() {
		super("glint", "Enchantment Glint", "Enchanted items and armor", Category.RENDER, "star");
	}

	@Override
	public void onTick() {
		boolean changed = color.rgb() != dyedColor || brightness.get() != dyedBrightness;
		dyedColor = color.rgb();
		dyedBrightness = brightness.get();
		for (Sheen sheen : sheens) sheen.tick(changed);
	}

	@Override
	public void onDisable() {
		sheens.forEach(Sheen::restore);
		lastTime = 0;
	}

	/** The time the glint moves by, given the real one, both in milliseconds. */
	public long time(long now) {
		if (!isEnabled()) return now;
		if (lastTime == 0) time = now;
		else time += (now - lastTime) * speed.get() / 100;
		lastTime = now;
		return (long) time;
	}

	private record Picture(int width, int height, int[] pixels) {
	}

	private static Picture read(Identifier id) {
		try (TextureContents contents = TextureContents.load(mc.getResourceManager(), id)) {
			NativeImage image = contents.image();
			return new Picture(image.getWidth(), image.getHeight(), image.getPixels());
		} catch (IOException | RuntimeException e) {
			// a broken .mcmeta beside the picture comes as the second
			AetherClient.LOG.warn("Glint: could not read {}", id, e);
			return new Picture(0, 0, new int[0]);
		}
	}

	/** One of the two textures, with the pack's own picture to dye it from. */
	private final class Sheen {
		private final Identifier id;
		/** The texture {@link #own} belongs to: loading the resources again makes a new one, with the new pack's picture. */
		private GpuTexture texture;
		private CompletableFuture<Picture> reading;
		private Picture own;

		private Sheen(Identifier id) {
			this.id = id;
		}

		private void tick(boolean changed) {
			GpuTexture now = mc.getTextureManager().getTexture(id).getTexture();
			if (now != texture) {
				texture = now;
				own = null;
				reading = CompletableFuture.supplyAsync(() -> read(id), Util.ioPool());
			}
			if (reading != null) {
				if (!reading.isDone()) return;
				own = reading.join();
				reading = null;
				changed = true;
			}
			if (changed) upload(dyed());
		}

		private void restore() {
			if (own != null) upload(own.pixels);
			texture = null;
			reading = null;
			own = null;
		}

		private void upload(int[] pixels) {
			if (texture.isClosed() || own.width == 0 || own.width != texture.getWidth(0) || own.height != texture.getHeight(0)) return;
			try (NativeImage image = new NativeImage(own.width, own.height, false)) {
				for (int i = 0; i < pixels.length; i++) image.setPixel(i % own.width, i / own.width, pixels[i]);
				RenderSystem.getDevice().createCommandEncoder().writeToTexture(texture, image);
			}
		}

		/**
		 * The pack's picture in the chosen colour. The game adds the square of what is in the texture to what lies under
		 * the glint, hence the roots. A white glint would add twice as much light as the game's violet, so at 100 % the
		 * colour is brought to the amount of light the pack's own glint adds.
		 */
		private int[] dyed() {
			double light = 0, full = 0;
			for (int pixel : own.pixels) {
				double r = square(pixel >> 16), g = square(pixel >> 8), b = square(pixel);
				light += (r + g + b) / 3;
				full += Math.max(r, Math.max(g, b));
			}
			double r = (dyedColor >> 16 & 255) / 255.0, g = (dyedColor >> 8 & 255) / 255.0, b = (dyedColor & 255) / 255.0;
			double most = Math.max(r, Math.max(g, b));
			double gain = most == 0 || full == 0 ? 0 : Math.min(light / full * 3 / (r + g + b), 1 / most) * dyedBrightness / 100;
			double red = Math.sqrt(r * gain), green = Math.sqrt(g * gain), blue = Math.sqrt(b * gain);

			int[] pixels = new int[own.pixels.length];
			for (int i = 0; i < pixels.length; i++) {
				int pixel = own.pixels[i];
				int bright = Math.max(pixel >> 16 & 255, Math.max(pixel >> 8 & 255, pixel & 255));
				pixels[i] = pixel & 0xFF000000 | part(bright * red) << 16 | part(bright * green) << 8 | part(bright * blue);
			}
			return pixels;
		}

		private static double square(int channel) {
			double value = (channel & 255) / 255.0;
			return value * value;
		}

		private static int part(double value) {
			return (int) Math.min(value + 0.5, 255);
		}
	}
}
