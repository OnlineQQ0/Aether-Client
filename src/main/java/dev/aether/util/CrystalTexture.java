package dev.aether.util;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.ReloadableTexture;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.IOException;

/**
 * The end crystal of the game or the resource pack in another colour: the cube takes it in full, the glass a little of
 * it, the base stays stone. Made when the colour changes and, like every texture, when the resources are loaded.
 */
public final class CrystalTexture extends ReloadableTexture {
	public static final Identifier ID = Identifier.fromNamespaceAndPath("aether", "crystal");
	private static final Identifier SOURCE = Identifier.withDefaultNamespace("textures/entity/end_crystal/end_crystal.png");

	private final int color;

	public CrystalTexture(int color) {
		super(ID);
		this.color = color;
	}

	@Override
	public TextureContents loadContents(ResourceManager resources) throws IOException {
		TextureContents contents = TextureContents.load(resources, SOURCE);
		NativeImage image = contents.image();
		int half = image.getWidth() / 2, base = image.getHeight() / 2;
		int pale = mix(0xFFFFFF, color, 0.35f);
		recolor(image, 0, half, base, pale, 1);
		recolor(image, half, image.getWidth(), base, color, 1.6f);
		return contents;
	}

	/** Every pixel becomes the colour, as dark as it was next to the lightest one; a higher contrast keeps the runes readable. */
	private static void recolor(NativeImage image, int fromX, int toX, int height, int color, float contrast) {
		float lightest = 1;
		for (int y = 0; y < height; y++) {
			for (int x = fromX; x < toX; x++) {
				int pixel = image.getPixel(x, y);
				if (pixel >>> 24 != 0) lightest = Math.max(lightest, light(pixel));
			}
		}
		for (int y = 0; y < height; y++) {
			for (int x = fromX; x < toX; x++) {
				int pixel = image.getPixel(x, y);
				if (pixel >>> 24 == 0) continue;
				image.setPixel(x, y, pixel & 0xFF000000 | mix(0, color, (float) Math.pow(light(pixel) / lightest, contrast)));
			}
		}
	}

	private static float light(int pixel) {
		return 0.299f * (pixel >> 16 & 255) + 0.587f * (pixel >> 8 & 255) + 0.114f * (pixel & 255);
	}

	private static int mix(int from, int to, float t) {
		int r = Math.round((from >> 16 & 255) + ((to >> 16 & 255) - (from >> 16 & 255)) * t);
		int g = Math.round((from >> 8 & 255) + ((to >> 8 & 255) - (from >> 8 & 255)) * t);
		int b = Math.round((from & 255) + ((to & 255) - (from & 255)) * t);
		return r << 16 | g << 8 | b;
	}
}
