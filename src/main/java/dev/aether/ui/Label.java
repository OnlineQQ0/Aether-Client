package dev.aether.ui;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.state.GuiElementRenderState;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import org.joml.Matrix3x2f;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A line of text laid out once and drawn any number of times, anywhere and in any colour. The game lays every line out
 * again on every frame, letter by letter with an object for each, and measuring a line walks through it once more.
 */
public final class Label {
	/** Laid out in this colour: letters that come out in it take the colour of the moment, others keep their own. */
	private static final int PLAIN = 0xFFFEFDFB, PLAIN_SHADOW = ARGB.scaleRGB(PLAIN, 0.25f);
	private static final int FULL_LIGHT = 0xF000F0;
	private static final int KEEP = 2000;
	/** One map per face, with and without a shadow. */
	private static final List<Map<String, Label>> LAID_OUT = List.of(new HashMap<>(), new HashMap<>(), new HashMap<>(), new HashMap<>(), new HashMap<>(), new HashMap<>());
	private static final Map<Component, Label> FLAT = new HashMap<>(), SHADOWED = new HashMap<>();
	private static Language language;

	/** The letters of a line that lie in one font texture. */
	private static final class Run {
		final RenderPipeline pipeline;
		final GpuTextureView texture;
		private TextureSetup setup;
		float[] corners = new float[256];
		int[] colors = new int[64];
		int count;

		Run(RenderPipeline pipeline, GpuTextureView texture) {
			this.pipeline = pipeline;
			this.texture = texture;
		}

		TextureSetup setup() {
			// asked for many times while the frame is sorted; the light map is only another one after the renderer starts anew
			GpuTextureView light = Minecraft.getInstance().gameRenderer.lightTexture().getTextureView();
			if (setup == null || setup.texure2() != light) {
				setup = TextureSetup.singleTextureWithLightmap(texture, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
			}
			return setup;
		}
	}

	private final List<Run> runs = new ArrayList<>(1);
	private final float left, top, right, bottom;
	public final int width;

	private Label(Component text, boolean shadow) {
		Font font = Minecraft.getInstance().font;
		width = font.width(text);
		Font.PreparedText prepared = font.prepareText(text.getVisualOrderText(), 0, 0, PLAIN, shadow, false, 0);
		Recorder recorder = new Recorder();
		Matrix4f inPlace = new Matrix4f();
		prepared.visit(new Font.GlyphVisitor() {
			@Override
			public void acceptGlyph(TextRenderable.Styled glyph) {
				acceptEffect(glyph);
			}

			@Override
			public void acceptEffect(TextRenderable piece) {
				recorder.run = runFor(piece.guiPipeline(), piece.textureView());
				piece.render(inPlace, recorder, FULL_LIGHT, true);
			}
		});
		float l = Float.MAX_VALUE, t = Float.MAX_VALUE, r = -Float.MAX_VALUE, b = -Float.MAX_VALUE;
		for (Run run : runs) {
			for (int at = 0; at < run.count * 4; at += 4) {
				l = Math.min(l, run.corners[at]);
				r = Math.max(r, run.corners[at]);
				t = Math.min(t, run.corners[at + 1]);
				b = Math.max(b, run.corners[at + 1]);
			}
		}
		left = l;
		top = t;
		right = r;
		bottom = b;
	}

	private Run runFor(RenderPipeline pipeline, GpuTextureView texture) {
		for (Run run : runs) if (run.texture == texture && run.pipeline == pipeline) return run;
		Run run = new Run(pipeline, texture);
		runs.add(run);
		return run;
	}

	/** A line in one of the client's faces, kept for the next time it is asked for. */
	static Label of(String text, Style style, int face, boolean shadow) {
		if (Language.getInstance() != language) {
			language = Language.getInstance();
			LAID_OUT.forEach(Map::clear);
			FLAT.clear();
			SHADOWED.clear();
			Draw.forgetWraps();
		}
		Map<String, Label> known = LAID_OUT.get(shadow ? face + 3 : face);
		Label label = known.get(text);
		if (label != null && !label.stale()) return label;
		if (known.size() > KEEP) known.clear();
		label = new Label(Component.literal(text).withStyle(style), shadow);
		known.put(text, label);
		return label;
	}

	/** Any text with the styles it carries; the same text is laid out once, whoever asks. */
	public static Label of(Component text, boolean shadow) {
		Map<Component, Label> known = shadow ? SHADOWED : FLAT;
		Label label = known.get(text);
		if (label != null && !label.stale()) return label;
		if (known.size() > KEEP) known.clear();
		label = new Label(text, shadow);
		known.put(text, label);
		return label;
	}

	/** The font was loaded again since: the letters are somewhere else now. */
	public boolean stale() {
		for (Run run : runs) if (run.texture.isClosed()) return true;
		return false;
	}

	public void draw(GuiGraphics g, float x, float y, int color) {
		if ((color >>> 24) == 0) return;
		for (Run run : runs) {
			Drawn drawn = new Drawn(run, new Matrix3x2f(g.pose()).translate(x, y), color, g.scissorStack.peek());
			drawn.place(this);
			g.guiRenderState.submitGuiElement(drawn);
		}
	}

	/** One run on the screen. */
	private static final class Drawn implements GuiElementRenderState {
		private final Run run;
		private final Matrix3x2f pose;
		private final int color;
		private final ScreenRectangle scissor;
		private ScreenRectangle bounds;

		Drawn(Run run, Matrix3x2f pose, int color, ScreenRectangle scissor) {
			this.run = run;
			this.pose = pose;
			this.color = color;
			this.scissor = scissor;
		}

		void place(Label label) {
			// text is never turned on the screen, only moved and scaled
			float x1 = pose.m00 * label.left + pose.m20, x2 = pose.m00 * label.right + pose.m20;
			float y1 = pose.m11 * label.top + pose.m21, y2 = pose.m11 * label.bottom + pose.m21;
			int x = Mth.floor(x1), y = Mth.floor(y1);
			ScreenRectangle all = new ScreenRectangle(x, y, Mth.ceil(x2) - x, Mth.ceil(y2) - y);
			bounds = scissor == null ? all : scissor.intersection(all);
		}

		@Override
		public void buildVertices(VertexConsumer vertices) {
			int alpha = color >>> 24, shadow = ARGB.scaleRGB(color, 0.25f);
			float[] corners = run.corners;
			for (int i = 0, at = 0; i < run.count; i++, at += 4) {
				float x = corners[at], y = corners[at + 1];
				int own = run.colors[i];
				int c = own == PLAIN ? color : own == PLAIN_SHADOW ? shadow : alpha == 255 ? own : ARGB.color((own >>> 24) * alpha / 255, own);
				vertices.addVertex(pose.m00 * x + pose.m10 * y + pose.m20, pose.m01 * x + pose.m11 * y + pose.m21, 0)
						.setColor(c).setUv(corners[at + 2], corners[at + 3]).setLight(FULL_LIGHT);
			}
		}

		@Override
		public RenderPipeline pipeline() {
			return run.pipeline;
		}

		@Override
		public TextureSetup textureSetup() {
			return run.setup();
		}

		@Override
		public ScreenRectangle scissorArea() {
			return scissor;
		}

		@Override
		public ScreenRectangle bounds() {
			return bounds;
		}
	}

	/** Takes down the corners a letter would be drawn with. */
	private static final class Recorder implements VertexConsumer {
		Run run;

		@Override
		public VertexConsumer addVertex(float x, float y, float z) {
			if (run.count * 4 == run.corners.length) {
				run.corners = Arrays.copyOf(run.corners, run.corners.length * 2);
				run.colors = Arrays.copyOf(run.colors, run.colors.length * 2);
			}
			run.corners[run.count * 4] = x;
			run.corners[run.count * 4 + 1] = y;
			run.count++;
			return this;
		}

		@Override
		public VertexConsumer setColor(int color) {
			run.colors[run.count - 1] = color;
			return this;
		}

		@Override
		public VertexConsumer setColor(int red, int green, int blue, int alpha) {
			return setColor(ARGB.color(alpha, red, green, blue));
		}

		@Override
		public VertexConsumer setUv(float u, float v) {
			run.corners[run.count * 4 - 2] = u;
			run.corners[run.count * 4 - 1] = v;
			return this;
		}

		@Override
		public VertexConsumer setUv1(int u, int v) {
			return this;
		}

		@Override
		public VertexConsumer setUv2(int u, int v) {
			return this;
		}

		@Override
		public VertexConsumer setNormal(float x, float y, float z) {
			return this;
		}

		@Override
		public VertexConsumer setLineWidth(float width) {
			return this;
		}
	}
}
