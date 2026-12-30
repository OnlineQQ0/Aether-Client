package dev.aether.ui;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.aether.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.state.BlitRenderState;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import org.joml.Matrix3x2f;
import org.lwjgl.system.MemoryStack;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.OptionalInt;
import java.util.Random;

/**
 * The living backdrops of the menus: a lake under the northern lights, a flight above the clouds, a valley that goes
 * through its day. A shader draws them out of nothing, which is far too much work for every pixel of every frame, so the
 * picture is kept: its camera stands still, each frame draws one upright band of it anew and mixes that into what is
 * there. The mouse moves the finished picture.
 */
public final class LiveBackdrop {
	enum Scene {LAKE, CLOUDS, VALLEY}

	enum Detail {HIGH, LOW, STILL}

	private static final String VALUES = "MenuScene", NOISE = "Noise", LAND = "Land", PEAKS = "Peaks";
	private static final RenderPipeline[] SCENES = {
			pipeline(0).withSampler(NOISE).withSampler(PEAKS).withUniform(VALUES, UniformType.UNIFORM_BUFFER).build(),
			pipeline(1).withSampler(NOISE).withUniform(VALUES, UniformType.UNIFORM_BUFFER).build(),
			pipeline(2).withSampler(NOISE).withSampler(LAND).withUniform(VALUES, UniformType.UNIFORM_BUFFER).build()};
	private static final RenderPipeline BAKE = pipeline(3).withoutBlend().build();

	/** Larger than the screen by that much, to have something to move. */
	private static final float COVER = 1.035f;
	private static final int MOST_PIXELS = 1920 * 1080;
	private static final int STILL_ROUNDS = 48;
	private static final float CHANGE_SECONDS = 1.1f;
	private static final long UNUSED = 5_000_000_000L;

	private static DynamicTexture noise, land;
	private static RenderTarget peaks, kept, before;
	private static GpuBuffer values;

	private static Scene scene;
	private static Detail detail;
	/** Seconds the menus have been open. */
	private static float clock, roundTime;
	private static long last;
	/** Rounds drawn since the picture was begun; one round is every band once. */
	private static int round, band;
	private static final long[] drawn = new long[4];
	private static float lookX, lookY, changing;

	private LiveBackdrop() {
	}

	private static RenderPipeline.Builder pipeline(int scene) {
		return RenderPipeline.builder()
				.withLocation(Identifier.fromNamespaceAndPath("aether", "pipeline/menu_scene_" + scene))
				.withVertexShader("core/screenquad")
				.withFragmentShader(Identifier.fromNamespaceAndPath("aether", "post/menu_scene"))
				.withShaderDefine("SCENE", scene)
				.withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES)
				.withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
				.withDepthWrite(false)
				.withBlend(BlendFunction.TRANSLUCENT);
	}

	/** The time of the scene, for the light on whoever stands in front of it. */
	static float time() {
		return roundTime;
	}

	static float lookX() {
		return lookX;
	}

	static float lookY() {
		return lookY;
	}

	static void render(GuiGraphics g, int width, int height, Scene wanted, Detail wantedDetail) {
		Minecraft mc = Minecraft.getInstance();
		long now = System.nanoTime();
		float passed = last == 0 ? 0 : Math.min(0.1f, (now - last) / 1e9f);
		last = now;
		clock += passed;
		follow(mc, passed);
		prepare(mc, wanted, wantedDetail);
		draw(mc, now);

		if (before != null) {
			changing += passed / CHANGE_SECONDS;
			if (changing >= 1) {
				before.destroyBuffers();
				before = null;
			}
		}
		show(g, width, height, kept, 1);
		if (before != null) show(g, width, height, before, 1 - (float) Mth.smoothstep(changing));
	}

	private static void follow(Minecraft mc, float passed) {
		float x = 0, y = 0;
		// outside of the window (alt-tab) the cursor can be anywhere, so the picture eases back to the middle
		if (mc.isWindowActive()) {
			x = Mth.clamp((float) (mc.mouseHandler.xpos() / Math.max(1, mc.getWindow().getScreenWidth())) * 2 - 1, -1, 1);
			y = Mth.clamp(1 - (float) (mc.mouseHandler.ypos() / Math.max(1, mc.getWindow().getScreenHeight())) * 2, -1, 1);
		}
		float k = 1 - (float) Math.exp(-passed * 2.6f);
		lookX += (x - lookX) * k;
		lookY += (y - lookY) * k;
	}

	private static void prepare(Minecraft mc, Scene wanted, Detail wantedDetail) {
		if (noise == null) noise = noise();
		if (wanted == Scene.VALLEY && land == null) land = land();
		if (wanted == Scene.LAKE && peaks == null) bake();
		if (values == null) values = RenderSystem.getDevice().createBuffer(() -> "Aether menu scene", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, 32);

		int w = mc.getWindow().getWidth(), h = mc.getWindow().getHeight();
		float part = (float) Math.min(1, Math.sqrt(MOST_PIXELS / (double) (w * h))) * (wantedDetail == Detail.LOW ? 0.5f : 1);
		w = Math.max(16, Math.round(w * part));
		h = Math.max(16, Math.round(h * part));
		boolean resized = kept == null || kept.width != w || kept.height != h;
		if (!resized && scene == wanted && detail == wantedDetail) return;
		if (kept != null && scene != wanted) {
			if (before != null) before.destroyBuffers();
			before = kept;
			changing = 0;
			kept = null;
		}
		if (kept == null) kept = new TextureTarget("Aether menu backdrop", w, h, false);
		else if (resized) kept.resize(w, h);
		scene = wanted;
		detail = wantedDetail;
		round = band = 0;
	}

	private static void draw(Minecraft mc, long now) {
		boolean still = detail == Detail.STILL;
		if (still && round > STILL_ROUNDS) return;
		// the first pictures are drawn whole, each of them counting as much as those before it
		boolean whole = round < 3;
		int bands = mc.isWindowActive() ? Mth.clamp(Math.round(ModuleManager.TITLE_MENU.menuFrames(260) / 35f), 1, drawn.length) : 3;
		if (whole || band >= bands) band = 0;
		if (band == 0 && (!still || round == 0)) roundTime = clock + 20;
		float share = whole ? 1f / (round + 1) : 1 - (float) Math.exp(-Math.min(1e9, now - drawn[band]) / 1e9 * 11);
		int from = whole ? 0 : kept.width * band / bands, to = whole ? kept.width : kept.width * (band + 1) / bands;

		var encoder = RenderSystem.getDevice().createCommandEncoder();
		try (MemoryStack stack = MemoryStack.stackPush()) {
			encoder.writeToBuffer(values.slice(), Std140Builder.onStack(stack, 32)
					.putVec2(kept.width, kept.height)
					.putVec2(halton(round % 16 + 1, 2), halton(round % 16 + 1, 3))
					.putFloat(roundTime).putFloat(Math.max(share, 0.15f)).putInt(detail == Detail.LOW ? 0 : 1).get());
		}
		try (RenderPass pass = encoder.createRenderPass(() -> "Aether menu backdrop", kept.getColorTextureView(), OptionalInt.empty())) {
			pass.setPipeline(SCENES[scene.ordinal()]);
			pass.setUniform(VALUES, values);
			pass.bindTexture(NOISE, noise.getTextureView(), RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR));
			if (scene == Scene.LAKE) pass.bindTexture(PEAKS, peaks.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
			if (scene == Scene.VALLEY) pass.bindTexture(LAND, land.getTextureView(), RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST));
			pass.enableScissor(from, 0, to - from, kept.height);
			pass.draw(0, 3);
		}
		if (whole) java.util.Arrays.fill(drawn, now);
		else drawn[band] = now;
		if (whole || ++band >= bands) {
			band = 0;
			round++;
		}
	}

	private static void show(GuiGraphics g, int width, int height, RenderTarget picture, float alpha) {
		GpuTextureView view = picture.getColorTextureView();
		Matrix3x2f place = new Matrix3x2f(g.pose())
				.translate(width * (0.5f - COVER / 2 - lookX * 0.006f), height * (0.5f - COVER / 2 + lookY * 0.0045f))
				.scale(COVER);
		var texture = TextureSetup.singleTexture(view, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
		g.guiRenderState.submitGuiElement(new BlitRenderState(RenderPipelines.GUI_TEXTURED, texture, place, 0, 0, width, height, 0, 1, 1, 0, ARGB.white(alpha), g.scissorStack.peek()));
	}

	private static float halton(int i, int base) {
		float f = 1, sum = 0;
		for (; i > 0; i /= base) {
			f /= base;
			sum += f * (i % base);
		}
		return sum - 0.5f;
	}

	/** Two layers of one noise in red and green, one of them moved, so a single look at it gives both ends of a step in depth. */
	private static DynamicTexture noise() {
		byte[] grain = new byte[65536];
		new Random(20261229).nextBytes(grain);
		NativeImage image = new NativeImage(256, 256, false);
		for (int y = 0; y < 256; y++) {
			for (int x = 0; x < 256; x++) image.setPixel(x, y, ARGB.color(255, grain[((y + 239) & 255) * 256 + ((x + 37) & 255)] & 255, grain[y * 256 + x] & 255, 0));
		}
		return new DynamicTexture(() -> "Aether menu noise", image);
	}

	private static DynamicTexture land() {
		try (InputStream file = LiveBackdrop.class.getResourceAsStream("/assets/aether/textures/menu/land.png")) {
			return new DynamicTexture(() -> "Aether menu valley", NativeImage.read(file));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static void bake() {
		peaks = new TextureTarget("Aether menu mountains", 2048, 1024, false);
		try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "Aether menu mountains", peaks.getColorTextureView(), OptionalInt.empty())) {
			pass.setPipeline(BAKE);
			pass.draw(0, 3);
		}
	}

	/** In a world nothing of it is needed; called now and then. */
	public static void releaseUnused() {
		if (kept == null || System.nanoTime() - last < UNUSED) return;
		for (RenderTarget target : new RenderTarget[]{peaks, kept, before}) if (target != null) target.destroyBuffers();
		for (DynamicTexture texture : new DynamicTexture[]{noise, land}) if (texture != null) texture.close();
		values.close();
		peaks = kept = before = null;
		noise = land = null;
		values = null;
		last = 0;
	}
}
