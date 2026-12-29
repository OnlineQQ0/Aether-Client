package dev.aether.modules;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.aether.mixin.MultiPlayerGameModeAccessor;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.ColorSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.util.RenderTypes3D;
import dev.aether.util.Shaders;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Arrays;

/**
 * The outline of the block one looks at: soft-edged lines of a chosen thickness, a thin fill, a glide from block to
 * block, and the fill rising instead of cracks while one mines.
 * <p>
 * The game decides whether there is an outline and when it is drawn; only the drawing is replaced, with one draw call
 * like the game's own.
 */
public class BlockOutline extends Module {
	/** How soon the outline is there: after 100 ms a thirtieth of the way is left. */
	private static final double GLIDE_SECONDS = 0.03;
	/** The progress comes in steps, one a tick. */
	private static final double PROGRESS_SECONDS = 0.05;
	/** Between blocks farther apart than this (their middles, squared) a glide would be a swoop across the view. */
	private static final double FAR = 6.5;
	private static final float MINED_ALPHA = 0.25f;

	private final ColorSetting color = color("color", "Color", 0xCCE2E4EC);
	private final NumberSetting thickness = number("thickness", "Thickness", 2, 1, 5, 0.5, "px");
	private final NumberSetting fill = number("fill", "Fill", 10, 0, 50, 1, "%");
	private final BoolSetting smooth = bool("smooth", "Smooth", true);
	private final BoolSetting mining = bool("mining", "Mining fill", true);

	/**
	 * A shape as shares of its bounding box, so that it can be drawn into any other box: six numbers for an edge (from,
	 * to) and for a box (least, greatest corner).
	 */
	private record Mesh(float[] edges, float[] boxes) {
		static Mesh of(VoxelShape shape, AABB bounds) {
			FloatArrayList edges = new FloatArrayList(72), boxes = new FloatArrayList(6);
			shape.forAllEdges((x0, y0, z0, x1, y1, z1) -> add(edges, bounds, x0, y0, z0, x1, y1, z1));
			shape.forAllBoxes((x0, y0, z0, x1, y1, z1) -> add(boxes, bounds, x0, y0, z0, x1, y1, z1));
			return new Mesh(edges.toFloatArray(), boxes.toFloatArray());
		}

		private static void add(FloatArrayList to, AABB in, double x0, double y0, double z0, double x1, double y1, double z1) {
			to.add(share(x0, in.minX, in.maxX));
			to.add(share(y0, in.minY, in.maxY));
			to.add(share(z0, in.minZ, in.maxZ));
			to.add(share(x1, in.minX, in.maxX));
			to.add(share(y1, in.minY, in.maxY));
			to.add(share(z1, in.minZ, in.maxZ));
		}

		private static float share(double at, double min, double max) {
			return max > min ? (float) ((at - min) / (max - min)) : 0;
		}

		boolean same(Mesh other) {
			return this == other || Arrays.equals(edges, other.edges) && Arrays.equals(boxes, other.boxes);
		}
	}

	/** The shape {@link #mesh} was made of; most blocks give the same one every time. */
	private VoxelShape shape;
	private AABB bounds;
	private Mesh mesh;
	/** What the outline was before, fading out while {@link #arrived} goes from 0 to 1. */
	private Mesh before;
	private double arrived = 1;

	private BlockPos pos;
	/** Where the outline is now, in the world: least corner, greatest corner. */
	private final double[] box = new double[6];
	private final double[] goal = new double[6];
	private long lastFrame;
	private double mined;

	private VertexConsumer out;
	private PoseStack.Pose pose;
	private float x, y, z, w, h, d;

	private boolean shaders;

	public BlockOutline() {
		super("block_outline", "Block Outline", "The block you look at", Category.RENDER, "scan");
	}

	@Override
	public void onDisable() {
		forget();
		shape = null;
		mesh = before = null;
	}

	/** Nothing is looked at: the next outline appears where it belongs. */
	public void forget() {
		pos = null;
	}

	@Override
	public void onTick() {
		shaders = Shaders.on();
	}

	/** With a shader pack ours would be painted over, so the game's outline and cracks stay. */
	public boolean draws() {
		return isEnabled() && !shaders;
	}

	/** Whether the fill stands for the cracks. Without a HUD there is no outline either, and the cracks stay. */
	public boolean replacesCracks() {
		return draws() && mining.get() && !mc.options.hideGui;
	}

	public void render(PoseStack.Pose pose, MultiBufferSource buffers, BlockPos at, VoxelShape now, Vec3 camera) {
		if (now.isEmpty()) return;
		follow(at, now);
		this.pose = pose;
		out = buffers.getBuffer(RenderTypes3D.BLOCK_OUTLINE);
		x = (float) (box[0] - camera.x);
		y = (float) (box[1] - camera.y);
		z = (float) (box[2] - camera.z);
		w = (float) (box[3] - box[0]);
		h = (float) (box[4] - box[1]);
		d = (float) (box[5] - box[2]);
		if (before == null) {
			draw(mesh, 1, true);
			return;
		}
		draw(before, 1 - (float) arrived, false);
		draw(mesh, (float) arrived, true);
	}

	private void follow(BlockPos at, VoxelShape now) {
		long nanos = Util.getNanos();
		double seconds = (nanos - lastFrame) / 1e9;
		lastFrame = nanos;
		boolean appears = pos == null || seconds > 0.25 || !smooth.get();

		if (now != shape) {
			shape = now;
			bounds = now.bounds();
			Mesh next = Mesh.of(now, bounds);
			if (mesh != null && !mesh.same(next)) {
				// swept over in the middle of a change: the one that is seen better is the one that goes
				if (before == null || arrived > 0.5) before = mesh;
				arrived = 0;
			}
			mesh = next;
		}
		goal[0] = at.getX() + bounds.minX;
		goal[1] = at.getY() + bounds.minY;
		goal[2] = at.getZ() + bounds.minZ;
		goal[3] = at.getX() + bounds.maxX;
		goal[4] = at.getY() + bounds.maxY;
		goal[5] = at.getZ() + bounds.maxZ;

		boolean moved = !at.equals(pos);
		if (moved) pos = at.immutable();
		mined(moved, seconds);
		if (appears || away() > FAR) {
			System.arraycopy(goal, 0, box, 0, 6);
			before = null;
			return;
		}
		double step = 1 - Math.exp(-seconds / GLIDE_SECONDS);
		for (int i = 0; i < 6; i++) box[i] = Math.abs(goal[i] - box[i]) < 0.001 ? goal[i] : Mth.lerp(step, box[i], goal[i]);
		if (before == null) return;
		arrived = Mth.lerp(step, arrived, 1);
		if (arrived > 0.98) before = null;
	}

	private double away() {
		double sum = 0;
		for (int i = 0; i < 3; i++) sum += Mth.square((goal[i] + goal[i + 3] - box[i] - box[i + 3]) / 2);
		return sum;
	}

	private void mined(boolean moved, double seconds) {
		MultiPlayerGameModeAccessor game = (MultiPlayerGameModeAccessor) mc.gameMode;
		double progress = mining.get() && mc.gameMode.isDestroying() && pos.equals(game.aether$destroyPos()) ? Math.min(game.aether$destroyProgress(), 1) : 0;
		if (moved) mined = 0;
		mined = Mth.lerp(1 - Math.exp(-seconds / PROGRESS_SECONDS), mined, progress);
		if (mined < 0.002) mined = 0;
	}

	private void draw(Mesh mesh, float share, boolean over) {
		float base = fill.floatValue() / 100;
		int still = tint(base, share, over), dug = tint(base + MINED_ALPHA, share, over);
		// from above only the top is seen, so it thickens while the sides fill from the ground up
		int level = tint(base + MINED_ALPHA * (float) mined, share, over);
		if (level >>> 24 != 0) {
			float[] boxes = mesh.boxes;
			for (int i = 0; i < boxes.length; i += 6) faces(x + boxes[i] * w, y + boxes[i + 1] * h, z + boxes[i + 2] * d, x + boxes[i + 3] * w, y + boxes[i + 4] * h, z + boxes[i + 5] * d, still, dug, level);
		}
		int line = tint(color.a() / 255f, share, over);
		if (line >>> 24 == 0) return;
		float[] edges = mesh.edges;
		for (int i = 0; i < edges.length; i += 6) line(x + edges[i] * w, y + edges[i + 1] * h, z + edges[i + 2] * d, x + edges[i + 3] * w, y + edges[i + 4] * h, z + edges[i + 5] * d, line);
	}

	/**
	 * The colour of a shape that is there by this share. The one coming in lies over the one going out and gets just as
	 * much as is lacking, so what both have in common, such as the edges of a block and of stairs, doesn't dim meanwhile.
	 */
	private int tint(float alpha, float share, boolean over) {
		float part = over ? 1 - (1 - alpha) / (1 - alpha * (1 - share)) : alpha * share;
		return Math.round(part * 255) << 24 | color.rgb();
	}

	/** The faces turned to the camera, which is at zero; the others would show through glass and grass. */
	private void faces(float x0, float y0, float z0, float x1, float y1, float z1, int still, int dug, int level) {
		if (y1 < 0) flat(x0, z0, x1, z1, y1, level);
		else if (y0 > 0) flat(x0, z0, x1, z1, y0, level);
		float top = Mth.clamp(y + h * (float) mined, y0, y1);
		if (x1 < 0) side(x1, z0, x1, z1, y0, top, y1, still, dug);
		else if (x0 > 0) side(x0, z0, x0, z1, y0, top, y1, still, dug);
		if (z1 < 0) side(x0, z1, x1, z1, y0, top, y1, still, dug);
		else if (z0 > 0) side(x0, z0, x1, z0, y0, top, y1, still, dug);
	}

	private void flat(float x0, float z0, float x1, float z1, float at, int argb) {
		face(x0, at, z0, argb);
		face(x0, at, z1, argb);
		face(x1, at, z1, argb);
		face(x1, at, z0, argb);
	}

	private void side(float x0, float z0, float x1, float z1, float y0, float top, float y1, int still, int dug) {
		if (top > y0) wall(x0, z0, x1, z1, y0, top, dug);
		if (top < y1 && still >>> 24 != 0) wall(x0, z0, x1, z1, top, y1, still);
	}

	private void wall(float x0, float z0, float x1, float z1, float from, float to, int argb) {
		face(x0, from, z0, argb);
		face(x1, from, z1, argb);
		face(x1, to, z1, argb);
		face(x0, to, z0, argb);
	}

	private void face(float x, float y, float z, int argb) {
		out.addVertex(pose, x, y, z).setColor(argb).setUv(0, 0).setNormal(pose, 0, 1, 0);
	}

	private void line(float x0, float y0, float z0, float x1, float y1, float z1, int argb) {
		float dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
		float length = Mth.sqrt(dx * dx + dy * dy + dz * dz);
		if (length == 0) return;
		dx /= length;
		dy /= length;
		dz /= length;
		float width = thickness.floatValue();
		out.addVertex(pose, x0, y0, z0).setColor(argb).setUv(width, length).setNormal(pose, dx, dy, dz);
		out.addVertex(pose, x0, y0, z0).setColor(argb).setUv(-width, length).setNormal(pose, dx, dy, dz);
		out.addVertex(pose, x1, y1, z1).setColor(argb).setUv(width, length).setNormal(pose, -dx, -dy, -dz);
		out.addVertex(pose, x1, y1, z1).setColor(argb).setUv(-width, length).setNormal(pose, -dx, -dy, -dz);
	}
}
