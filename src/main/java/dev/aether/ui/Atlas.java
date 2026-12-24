package dev.aether.ui;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import net.minecraft.client.gui.render.TextureSetup;

/**
 * One texture for all the small pictures the interface is made of: circles and rings for rounded corners, icons, soft
 * lights, particle shapes and a white spot for plain colour. What shares a texture is drawn in one go, however many
 * pieces it has.
 */
final class Atlas {
	private static final int FIRST_SIZE = 1024, MAX_SIZE = 4096;
	/** Every picture is stored with its own edge repeated around it, so smooth filtering never reads its neighbour. */
	private static final int PAD = 1;

	/** Where a picture lies in the texture. */
	record Spot(Atlas atlas, float u1, float v1, float u2, float v2) {
	}

	private static Atlas current;
	/** The one before: this frame may still have pieces of it waiting to be drawn. */
	private static Atlas outgrown;

	final TextureSetup setup;
	private final GpuTexture texture;
	private final GpuTextureView view;
	private final int size;
	private int x, y, rowHeight;
	/** Plain white, for solid colours and gradients. */
	final Spot white;

	private Atlas(int size) {
		this.size = size;
		texture = RenderSystem.getDevice().createTexture("Aether interface", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, TextureFormat.RGBA8, size, size, 1, 1);
		view = RenderSystem.getDevice().createTextureView(texture);
		setup = TextureSetup.singleTexture(view, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
		int[] argb = new int[16];
		java.util.Arrays.fill(argb, -1);
		Spot whole = place(4, 4, argb);
		// a single point in the middle: nothing but white however far it is stretched
		float u = (whole.u1 + whole.u2) / 2, v = (whole.v1 + whole.v2) / 2;
		white = new Spot(this, u, v, u, v);
	}

	static Atlas current() {
		if (current == null) current = new Atlas(FIRST_SIZE);
		return current;
	}

	/** Puts a picture (ARGB pixels) into the current texture, starting a larger one when it is full. */
	static Spot add(int width, int height, int[] argb) {
		Atlas atlas = current();
		Spot spot = atlas.place(width, height, argb);
		if (spot != null) return spot;
		if (outgrown != null) outgrown.close();
		outgrown = atlas;
		current = new Atlas(Math.min(MAX_SIZE, atlas.size * 2));
		return current.place(width, height, argb);
	}

	/** Whether a spot is in the texture in use; one from an outgrown texture has to be made again. */
	static boolean fresh(Spot spot) {
		return spot != null && spot.atlas == current;
	}

	private Spot place(int width, int height, int[] argb) {
		int w = width + PAD * 2, h = height + PAD * 2;
		if (x + w > size) {
			x = 0;
			y += rowHeight;
			rowHeight = 0;
		}
		if (y + h > size) return null;
		try (NativeImage image = new NativeImage(w, h, false)) {
			for (int py = 0; py < h; py++) {
				int from = Math.clamp(py - PAD, 0, height - 1) * width;
				for (int px = 0; px < w; px++) image.setPixel(px, py, argb[from + Math.clamp(px - PAD, 0, width - 1)]);
			}
			CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
			encoder.writeToTexture(texture, image, 0, 0, x, y, w, h, 0, 0);
		}
		float left = x + PAD, top = y + PAD;
		x += w;
		rowHeight = Math.max(rowHeight, h);
		return new Spot(this, left / size, top / size, (left + width) / size, (top + height) / size);
	}

	private void close() {
		view.close();
		texture.close();
	}
}
