package dev.aether.ui;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.state.GuiElementRenderState;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.util.Mth;
import org.joml.Matrix3x2f;

import java.util.Arrays;

/**
 * Any number of quads of one texture as a single element of the GUI. The game compares every element with all the others
 * to find it a layer, and sorts and draws each run of a texture on its own; a plate of forty pieces paid for that forty
 * times. Here the pieces go out together, in the order they were added.
 */
public final class Quads implements GuiElementRenderState {
	private final TextureSetup texture;
	private final ScreenRectangle scissor;
	private final Matrix3x2f pose;
	/** x, y, u, v of each corner, four corners a quad: top left, bottom left, bottom right, top right. */
	private float[] corners;
	private int[] colors;
	private int count;
	private float left = Float.MAX_VALUE, top = Float.MAX_VALUE, right = -Float.MAX_VALUE, bottom = -Float.MAX_VALUE;
	private ScreenRectangle bounds;

	public Quads(GuiGraphics g, TextureSetup texture, int expected) {
		this.texture = texture;
		this.scissor = g.scissorStack.peek();
		this.pose = g.pose();
		corners = new float[expected * 16];
		colors = new int[expected * 4];
	}

	public void add(float x1, float y1, float x2, float y2, float u1, float v1, float u2, float v2, int color) {
		add(x1, y1, x2, y2, u1, v1, u2, v2, color, color, color, color);
	}

	/** Colours of the four corners in the order of the corners. */
	public void add(float x1, float y1, float x2, float y2, float u1, float v1, float u2, float v2, int topLeft, int bottomLeft, int bottomRight, int topRight) {
		reserve();
		corner(x1, y1, u1, v1, topLeft);
		corner(x1, y2, u1, v2, bottomLeft);
		corner(x2, y2, u2, v2, bottomRight);
		corner(x2, y1, u2, v1, topRight);
	}

	/** A quad around its middle, turned by an angle in radians. */
	public void addTurned(float cx, float cy, float width, float height, float angle, float u1, float v1, float u2, float v2, int color) {
		if (angle == 0) {
			add(cx - width / 2, cy - height / 2, cx + width / 2, cy + height / 2, u1, v1, u2, v2, color);
			return;
		}
		reserve();
		float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle), w = width / 2, h = height / 2;
		corner(cx - w * cos + h * sin, cy - w * sin - h * cos, u1, v1, color);
		corner(cx - w * cos - h * sin, cy - w * sin + h * cos, u1, v2, color);
		corner(cx + w * cos - h * sin, cy + w * sin + h * cos, u2, v2, color);
		corner(cx + w * cos + h * sin, cy + w * sin - h * cos, u2, v1, color);
	}

	/** A quad of any shape in plain colour: its corners one after the other against the clock, and a colour for the first two and one for the last two. */
	void addFree(Atlas.Spot white, float ax, float ay, float bx, float by, float cx, float cy, float dx, float dy, int first, int second) {
		reserve();
		corner(ax, ay, white.u1(), white.v1(), first);
		corner(bx, by, white.u1(), white.v1(), first);
		corner(cx, cy, white.u1(), white.v1(), second);
		corner(dx, dy, white.u1(), white.v1(), second);
	}

	private void reserve() {
		if (count * 4 + 16 <= corners.length) return;
		corners = Arrays.copyOf(corners, Math.max(64, corners.length * 2));
		colors = Arrays.copyOf(colors, Math.max(16, colors.length * 2));
	}

	private void corner(float x, float y, float u, float v, int color) {
		// placed right away: the pose the quads are drawn in may change before they go out
		float px = pose.m00 * x + pose.m10 * y + pose.m20, py = pose.m01 * x + pose.m11 * y + pose.m21;
		int at = count * 4;
		corners[at] = px;
		corners[at + 1] = py;
		corners[at + 2] = u;
		corners[at + 3] = v;
		colors[count++] = color;
		if (px < left) left = px;
		if (px > right) right = px;
		if (py < top) top = py;
		if (py > bottom) bottom = py;
	}

	public void submit(GuiGraphics g) {
		if (count == 0) return;
		int x = Mth.floor(left), y = Mth.floor(top);
		ScreenRectangle all = new ScreenRectangle(x, y, Mth.ceil(right) - x, Mth.ceil(bottom) - y);
		bounds = scissor == null ? all : scissor.intersection(all);
		g.guiRenderState.submitGuiElement(this);
	}

	@Override
	public void buildVertices(VertexConsumer vertices) {
		for (int i = 0, at = 0; i < count; i++, at += 4) {
			vertices.addVertex(corners[at], corners[at + 1], 0).setUv(corners[at + 2], corners[at + 3]).setColor(colors[i]);
		}
	}

	@Override
	public RenderPipeline pipeline() {
		return RenderPipelines.GUI_TEXTURED;
	}

	@Override
	public TextureSetup textureSetup() {
		return texture;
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
