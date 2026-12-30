package dev.aether.ui;

import com.mojang.authlib.GameProfile;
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
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.aether.AetherClient;
import dev.aether.module.ModuleManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.state.BlitRenderState;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import org.joml.Matrix3f;
import org.joml.Matrix3x2f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryStack;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Random;
import java.util.concurrent.CompletableFuture;

/**
 * The player on a small island in front of the backdrop of the main menu. It is drawn into a picture of its own, twice as
 * large as it is seen. What doesn't change (the blocks, the skin) stays on the video card; a frame sends only where the
 * bones are, the cape and the grass.
 */
final class MenuFigure {
	/** Where the island is on the screen, from -1 to 1, and how large. */
	record Spot(float x, float y, float size) {
	}

	private static final String VALUES = "MenuFigure", TEXTURE = "Sampler0";
	private static final RenderPipeline SKIN = pipeline("skin").build();
	private static final RenderPipeline BLOCKS = pipeline("blocks").withShaderDefine("TILES").build();
	private static final RenderPipeline SHADE = pipeline("shade").withShaderDefine("SHADE").withBlend(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA).withDepthWrite(false).build();
	private static final RenderPipeline GRASS = pipeline("grass").withShaderDefine("TILES").withShaderDefine("GRASS").withBlend(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA).withDepthWrite(false).build();

	/** The number after the bones of the body, for what stands still. */
	private static final int STILL = 6, ROD = 7, BONES = 8;
	private static final int VALUES_SIZE = 64 + 6 * 16 + BONES * 64;
	private static final float RAD = Mth.DEG_TO_RAD;
	private static final float DISTANCE = 210, NEAR = 40, FAR = 420, ZOOM = 1 / (float) Math.tan(13 * RAD);
	/** The part of the screen it is drawn in, by its height. */
	private static final float WIDE = 1.3f;
	private static final float APPEARS = 0.45f, POSE_SECONDS = 0.7f, WAIT = 1.5f;

	private static final String[][] LAYERS = {{".##.", "####", ".##."}, {"....", ".##.", ".#.."}, {"....", ".#..", "...."}};
	private static final int[][] TUFTS = {{-3, -36}, {14, -37}, {33, -20}, {-17, -20}, {18, -3}};
	private static final int BLADE_PARTS = 6, CAPE_PARTS = 12;
	private static final float TILE = 1 / 8f, INSET = 0.02f / 128;
	private static final float FLOAT_X = -16, FLOAT_Z = 26, WATER = -14, FLOAT = 1.8f, SURFACE = WATER - FLOAT * 0.6f;
	private static final int LINE_PARTS = 14, RING_PARTS = 36;
	/** The fishing rod from the butt to the tip: how many units long each piece of one thickness is, and how thick. The hand is around the middle of the first. */
	private static final float[][] ROD_PIECES = {{8, 1.5f}, {3, 1}, {7, 0.8f}, {7, 0.6f}, {8, 0.42f}};
	private static final float ROD_BEHIND = 4.5f, ROD_LENGTH = 33, ROD_STEP = 3, ROD_YAW = -28, ROD_RISE = 38;
	private static final float[][] PIVOTS = {{0, 24, 0}, {0, 24, 0}, {-5, 22, 0}, {5, 22, 0}, {-2, 12, 0}, {2, 12, 0}};
	/** Where it looks by itself: across and up, in parts of the furthest turn. */
	private static final float[][] SIGHTS = {{0.05f, 0}, {0.55f, 0.10f}, {0.30f, 0.22f}, {-0.30f, 0.02f}, {0.12f, -0.30f}, {-0.05f, 0.05f}};

	private record Block(float x, float y, float z) {
	}

	private static final List<Block> ROCK = rock();

	private final Minecraft mc = Minecraft.getInstance();
	private final Random random = new Random();
	private final Shape moving = new Shape(128);
	private final Matrix4f[] bones = new Matrix4f[BONES];
	private final Pose.Stance stance = new Pose.Stance(), leaving = new Pose.Stance();
	private final Vector3f a = new Vector3f(), b = new Vector3f(), c = new Vector3f(), tip = new Vector3f(), bob = new Vector3f();

	private RenderTarget picture;
	private DynamicTexture tiles, wood;
	private GpuBuffer values, island, body, changing;
	private int islandCorners, bodyCorners;

	private GameProfile whose;
	private CompletableFuture<Optional<PlayerSkin>> loading;
	private PlayerSkin own, shown;
	private int parts;

	private float time, waited, appeared;
	private long last;
	private Pose pose;
	private float shift = 1;
	private float x, y, size;

	private float lookX, lookY, fromX, fromY, toX, toY, slow;
	private float turned = 1, turnTakes = 1, rest = 2.2f;
	private int sight;

	MenuFigure() {
		for (int i = 0; i < BONES; i++) bones[i] = new Matrix4f();
	}

	private static RenderPipeline.Builder pipeline(String part) {
		return RenderPipeline.builder()
				.withLocation(Identifier.fromNamespaceAndPath("aether", "pipeline/menu_figure_" + part))
				.withVertexShader(Identifier.fromNamespaceAndPath("aether", "core/menu_figure"))
				.withFragmentShader(Identifier.fromNamespaceAndPath("aether", "core/menu_figure"))
				.withVertexFormat(Shape.FORMAT, VertexFormat.Mode.TRIANGLES)
				.withDepthTestFunction(DepthTestFunction.LEQUAL_DEPTH_TEST)
				.withSampler(TEXTURE)
				.withUniform(VALUES, UniformType.UNIFORM_BUFFER);
	}

	private static List<Block> rock() {
		List<Block> blocks = new ArrayList<>();
		for (int layer = 0; layer < LAYERS.length; layer++) {
			for (int z = 0; z < LAYERS[layer].length; z++) {
				for (int x = 0; x < 4; x++) if (LAYERS[layer][z].charAt(x) == '#') blocks.add(new Block(x - 1, -layer, z - 2.75f));
			}
		}
		return blocks;
	}

	/** Draws it over the whole screen; {@code shown} is how much of the menu is there yet. */
	void draw(GuiGraphics g, Pose wanted, Spot spot, LiveBackdrop.Scene scene, boolean simple, float shown) {
		long now = System.nanoTime();
		float passed = last == 0 ? 0 : Math.min(0.1f, (now - last) / 1e9f);
		last = now;
		if (!skin(passed)) return;
		time += passed;
		appeared = Math.min(1, appeared + passed / APPEARS);
		look(passed);
		stand(wanted, passed);
		move(spot, pose.lower, passed);

		int screenW = mc.getWindow().getWidth(), screenH = mc.getWindow().getHeight();
		int width = Math.min(screenW, Math.round(screenH * WIDE)), left = Mth.clamp(Math.round((x + 1) / 2 * screenW - width / 2f), 0, screenW - width);
		// smooth edges cost memory, and on a dense screen they need less help
		float over = simple ? 1 : screenH < 1300 ? 2 : 1.35f;
		int w = Math.round(width * over), h = Math.round(screenH * over);
		if (picture == null) picture = new TextureTarget("Aether menu figure", w, h, true);
		else if (picture.width != w || picture.height != h) picture.resize(w, h);
		paint(scene, ((x + 1) * screenW / 2 - left) * 2 / width - 1, screenH / (float) width);

		float alpha = shown * (1 - (1 - appeared) * (1 - appeared));
		int light = Math.round(255 * alpha);
		float unit = 1f / mc.getWindow().getGuiScale();
		var texture = TextureSetup.singleTexture(picture.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
		g.guiRenderState.submitGuiElement(new BlitRenderState(RenderPipelines.GUI_TEXTURED_PREMULTIPLIED_ALPHA, texture, new Matrix3x2f().scale(unit),
				left, 0, left + width, screenH, 0, 1, 1, 0, ARGB.color(light, light, light, light), g.scissorStack.peek()));
	}

	/** Glances at something on the screen for a moment; {@code height} from 0 at the top to 1. */
	void glance(float height) {
		turn(-0.5f, Mth.clamp(0.35f - height, -0.35f, 0.35f), 1.6f);
	}

	private void turn(float x, float y, float rest) {
		fromX = lookX;
		fromY = lookY;
		toX = x;
		toY = y;
		turned = 0;
		this.rest = rest;
		turnTakes = 0.5f + 0.6f * Math.min(1, (float) Math.hypot(x - lookX, y - lookY));
	}

	private void look(float passed) {
		if (turned < 1) {
			turned = Math.min(1, turned + passed / turnTakes);
			float e = (float) Mth.smoothstep(turned);
			lookX = Mth.lerp(e, fromX, toX);
			lookY = Mth.lerp(e, fromY, toY);
		} else if ((rest -= passed) < 0) {
			sight = (sight + 1 + random.nextInt(SIGHTS.length - 1)) % SIGHTS.length;
			turn(SIGHTS[sight][0], SIGHTS[sight][1], 2.5f + random.nextFloat() * 4.5f);
		}
		slow += (lookX - slow) * (1 - (float) Math.exp(-passed * 2));
	}

	private void stand(Pose wanted, float passed) {
		if (wanted != pose) {
			if (pose != null) {
				leaving.copy(stance);
				shift = 0;
			}
			pose = wanted;
		}
		stance.clear();
		pose.take(stance, time);
		if (shift >= 1) return;
		shift = Math.min(1, shift + passed / POSE_SECONDS);
		stance.from(leaving, shift * shift * (3 - 2 * shift));
	}

	private void move(Spot spot, float lower, float passed) {
		float k = size == 0 ? 1 : 1 - (float) Math.exp(-passed * 5);
		x += (spot.x - x) * k;
		y += (spot.y + lower - y) * k;
		size += (spot.size - size) * k;
	}

	/** Looks for the skin of who is playing now; true once somebody can be shown. */
	private boolean skin(float passed) {
		GameProfile playing = mc.getGameProfile();
		if (!playing.equals(whose)) {
			whose = playing;
			own = null;
			waited = 0;
			loading = mc.getSkinManager().get(playing).exceptionally(failed -> Optional.empty());
		}
		if (loading != null && loading.isDone()) {
			own = loading.join().orElse(null);
			loading = null;
		}
		PlayerSkin chosen = ModuleManager.SKIN.worn();
		if (chosen == null) chosen = own;
		if (chosen == null) {
			// without a connection it isn't coming at all: somebody stands there anyway
			if (loading != null && (waited += passed) < WAIT) return shown != null;
			chosen = DefaultPlayerSkin.get(whose);
		}
		int worn = 0;
		for (PlayerModelPart part : PlayerModelPart.values()) if (mc.options.isModelPartEnabled(part)) worn |= part.getMask();
		if (shown == null || !chosen.body().equals(shown.body()) || chosen.model() != shown.model() || worn != parts) dress(chosen, worn);
		shown = ModuleManager.COSMETICS.dress(chosen);
		return true;
	}

	private void dress(PlayerSkin skin, int worn) {
		parts = worn;
		AbstractTexture texture = mc.getTextureManager().getTexture(skin.body().texturePath());
		Shape shape;
		if (texture instanceof DynamicTexture dynamic && dynamic.getPixels() != null) {
			shape = SkinShape.of(dynamic.getPixels(), skin.model() == PlayerModelType.SLIM, part -> (worn & part.getMask()) != 0);
		} else {
			try (InputStream file = mc.getResourceManager().open(skin.body().texturePath()); NativeImage image = NativeImage.read(file)) {
				shape = SkinShape.of(image, skin.model() == PlayerModelType.SLIM, part -> (worn & part.getMask()) != 0);
			} catch (IOException e) {
				AetherClient.LOG.warn("The skin in the main menu couldn't be read", e);
				return;
			}
		}
		if (body != null) body.close();
		body = upload("skin", shape);
		bodyCorners = shape.vertices();
	}

	private static GpuBuffer upload(String what, Shape shape) {
		return RenderSystem.getDevice().createBuffer(() -> "Aether menu " + what, GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, shape.written());
	}

	private static Shape island() {
		Shape shape = new Shape(80);
		int[][] toward = {{0, 0, 1}, {0, 0, -1}, {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}};
		for (Block block : ROCK) {
			Vector3f[][] sides = Shape.sides(block.x * 16 - 8, block.y * 16 - 16, block.z * 16, 16, 16, 16);
			for (int i = 0; i < 6; i++) {
				if (ROCK.contains(new Block(block.x + toward[i][0], block.y + toward[i][1], block.z + toward[i][2]))) continue;
				int tile = block.y == 0 ? i == 4 ? 0 : 1 : i == 4 ? 2 : block.y == -1 && (int) (block.x + block.z * 3) % 2 != 0 ? 2 : 3;
				tile(shape, sides[i], tile);
			}
		}
		for (Vector3f[] side : Shape.sides(13, 0, -22, 8, 8, 8)) tile(shape, side, 4);
		return shape;
	}

	private static DynamicTexture own(String name) {
		try (InputStream file = MenuFigure.class.getResourceAsStream("/assets/aether/textures/menu/" + name + ".png")) {
			return new DynamicTexture(() -> "Aether menu " + name, NativeImage.read(file));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static void tile(Shape shape, Vector3f[] side, int tile) {
		shape.add(STILL, side[0], side[1], side[2], tile * TILE + INSET, 0.001f, TILE - 2 * INSET, 0.998f);
	}

	private void paint(LiveBackdrop.Scene scene, float placeX, float slender) {
		if (values == null) {
			values = RenderSystem.getDevice().createBuffer(() -> "Aether menu figure", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, VALUES_SIZE);
			changing = RenderSystem.getDevice().createBuffer(() -> "Aether menu cape and grass", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, 1 << 17);
			Shape blocks = island();
			island = upload("island", blocks);
			islandCorners = blocks.vertices();
			tiles = own("island");
			wood = own("rod");
		}
		float sway = 1.1f * Mth.sin(time * 0.5f);
		Matrix3f camera = new Matrix3f().rotationX((11 - LiveBackdrop.lookY() * 0.6f) * RAD)
				.rotateY((-30 + LiveBackdrop.lookX() * 1.1f + 1.5f * Mth.sin(time * 0.21f)) * RAD).rotateZ(0.8f * Mth.sin(time * 0.37f) * RAD);
		Vector3f middle = camera.transform(new Vector3f(0, 4 - sway, 6));
		Matrix4f view = new Matrix4f().zero();
		view.m00(ZOOM * size * slender).m11(ZOOM * size).m22((NEAR + FAR) / (NEAR - FAR)).m32(2 * NEAR * FAR / (NEAR - FAR)).m23(-1);
		view.mul(new Matrix4f().translation(-middle.x, -middle.y, -middle.z - DISTANCE).mul(new Matrix4f().set(camera)));
		skeleton();

		boolean fishing = stance.rod > 0.01f;
		boolean cape = shown.cape() != null && (parts & PlayerModelPart.CAPE.getMask()) != 0;
		moving.clear();
		if (cape) cape();
		int rodFrom = moving.vertices();
		if (fishing) rod();
		int floatFrom = moving.vertices();
		if (fishing) floating();
		int shadeFrom = moving.vertices();
		shade();
		int grassFrom = moving.vertices();
		grass(camera);
		if (fishing) line(camera);
		if (fishing && scene != LiveBackdrop.Scene.CLOUDS) rings();
		int end = moving.vertices();

		// a picture that isn't there yet is loaded here: nothing may be sent once the pass has begun
		var textures = mc.getTextureManager();
		AbstractTexture skin = textures.getTexture(shown.body().texturePath()), cloth = cape ? textures.getTexture(shown.cape().texturePath()) : null;
		var encoder = RenderSystem.getDevice().createCommandEncoder();
		encoder.writeToBuffer(changing.slice(0, (long) end * Shape.FORMAT.getVertexSize()), moving.written());
		send(view, camera.transpose(), scene, placeX);
		try (RenderPass pass = encoder.createRenderPass(() -> "Aether menu figure", picture.getColorTextureView(), OptionalInt.of(0), picture.getDepthTextureView(), OptionalDouble.of(1))) {
			layer(pass, BLOCKS, tiles, island, 0, islandCorners);
			if (fishing) layer(pass, BLOCKS, tiles, changing, floatFrom, shadeFrom - floatFrom);
			layer(pass, SHADE, tiles, changing, shadeFrom, grassFrom - shadeFrom);
			if (body != null) layer(pass, SKIN, skin, body, 0, bodyCorners);
			if (cape) layer(pass, SKIN, cloth, changing, 0, rodFrom);
			if (fishing) layer(pass, SKIN, wood, changing, rodFrom, floatFrom - rodFrom);
			layer(pass, GRASS, tiles, changing, grassFrom, end - grassFrom);
		}
	}

	private void layer(RenderPass pass, RenderPipeline pipeline, AbstractTexture texture, GpuBuffer corners, int from, int count) {
		pass.setPipeline(pipeline);
		pass.setUniform(VALUES, values);
		pass.bindTexture(TEXTURE, texture.getTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
		pass.setVertexBuffer(0, corners);
		pass.draw(from, count);
	}

	private void send(Matrix4f view, Matrix3f toIsland, LiveBackdrop.Scene scene, float placeX) {
		float[] light = light(scene);
		Vector3f sun = toIsland.transform(new Vector3f(light[0], light[1], light[2]).normalize());
		try (MemoryStack stack = MemoryStack.stackPush()) {
			Std140Builder block = Std140Builder.onStack(stack, VALUES_SIZE).putMat4f(view)
					.putVec4(sun.x, sun.y, sun.z, 0)
					.putVec4(light[3], light[4], light[5], 0).putVec4(light[6], light[7], light[8], 0).putVec4(light[9], light[10], light[11], 0)
					.putVec4(placeX, y, 0, 0)
					.putVec4(stance.bend(2) * RAD, stance.bend(3) * RAD, stance.bend(4) * RAD, stance.bend(5) * RAD);
			for (Matrix4f bone : bones) block.putMat4f(bone);
			RenderSystem.getDevice().createCommandEncoder().writeToBuffer(values.slice(), block.get());
		}
	}

	/** Where the light of the backdrop comes from, its colour, the light around and the one from the viewer. */
	private static float[] light(LiveBackdrop.Scene scene) {
		if (scene == LiveBackdrop.Scene.CLOUDS) return new float[]{-0.75f, 0.35f, 0.05f, 1.7f, 0.92f, 0.56f, 0.25f, 0.25f, 0.38f, 0.36f, 0.30f, 0.37f};
		if (scene != LiveBackdrop.Scene.VALLEY) return new float[]{-0.55f, 0.6f, 0.1f, 0.62f, 0.76f, 1.05f, 0.20f, 0.34f, 0.42f, 0.42f, 0.44f, 0.60f};
		// the same sun as in the shader
		float at = LiveBackdrop.time() * 0.028f - 0.42f, up = Mth.sin(at);
		if (up <= 0) return new float[]{Mth.cos(at) * 0.85f, 0.6f, 0.1f, 0.30f, 0.38f, 0.62f, 0.15f, 0.19f, 0.32f, 0.34f, 0.36f, 0.48f};
		float day = Mth.clamp((up + 0.1f) / 0.38f, 0, 1), gold = (float) Math.exp(-Mth.square((up - 0.04f) / 0.17f)), low = Math.min(1, up * 8);
		return new float[]{-Mth.cos(at) * 0.85f, Math.max(0.25f, up), 0.15f,
				1.4f * low, (0.85f + 0.45f * day) * low, (0.44f + 0.7f * day) * low,
				0.12f + 0.22f * day + 0.07f * gold, 0.14f + 0.27f * day, 0.2f + 0.28f * day, 0.27f, 0.28f, 0.31f};
	}

	private void skeleton() {
		for (int bone = 0; bone < STILL; bone++) {
			float[] pivot = PIVOTS[bone];
			float turnX = stance.turn(bone, 0), turnY = stance.turn(bone, 1);
			if (bone == 0) {
				turnX -= lookY * 26;
				turnY += lookX * 42 - stance.yaw * 0.5f;
			}
			root(bones[bone]);
			// everything above the hips leans with the body
			if (bone < 4) bones[bone].translate(0, 12, 0).rotateX(stance.lean() * RAD).translate(0, -12, 0);
			bones[bone].translate(pivot[0], pivot[1], pivot[2])
					.rotateYXZ(turnY * RAD, turnX * RAD, stance.turn(bone, 2) * RAD).rotateY(stance.twist(bone) * RAD).translate(-pivot[0], -pivot[1], -pivot[2]);
		}
	}

	/** In the right hand, but at its own angle, so that it points at the water however the arm is held; it grows out of the hand when the pose begins. */
	private void rod() {
		float pull = Pose.pull(time), sunk = Pose.sunk(time);
		bones[2].translate(shown.model() == PlayerModelType.SLIM ? -5.5f : -6, 18, 0, bones[ROD]).rotateX(stance.bend(2) * RAD).translate(0, -4.5f, 0.2f).getTranslation(a);
		bones[ROD].translation(a).rotateY((ROD_YAW + stance.yaw + slow * 5) * RAD).rotateX((-ROD_RISE - 24 * pull + 0.6f * Mth.sin(time * 1.5f)) * RAD).scale(stance.rod);

		// it hangs a little by itself and more with something on the hook, most of it towards the tip
		float weight = 9 + 7 * sunk + 26 * pull, y = 0, z = -ROD_BEHIND, at = 0;
		for (int piece = 0; piece < ROD_PIECES.length; piece++) {
			float left = ROD_PIECES[piece][0], half = ROD_PIECES[piece][1] / 2;
			while (left > 0.01f) {
				float step = Math.min(left, ROD_STEP), along = Math.max(0, at + step / 2 - ROD_BEHIND * 2) / (ROD_LENGTH - ROD_BEHIND * 2);
				float down = weight * along * along * RAD, dy = -Mth.sin(down), dz = Mth.cos(down);
				stick(y, z, dy, dz, step, half, at);
				y += dy * step;
				z += dz * step;
				at += step;
				left -= step;
			}
		}
		tip.set(0, y, z);
		bones[ROD].transformPosition(tip);
		reel();

		bob.set(FLOAT_X + 0.8f * Mth.sin(time * 0.43f), WATER + 0.45f * Mth.sin(time * 1.7f) - 1.8f * sunk + 15 * pull, FLOAT_Z + 0.6f * Mth.sin(time * 0.31f));
		bob.lerp(tip, 1 - stance.rod);
	}

	/** A piece of the rod from a point in its plane along a direction; its picture has one pixel for a unit of the length, {@code at} from the butt. */
	private void stick(float y, float z, float dy, float dz, float length, float half, float at) {
		float ey = y + dy * length, ez = z + dz * length, u = at / ROD_LENGTH, w = length / ROD_LENGTH, up = dz * half, back = -dy * half;
		moving.add(ROD, a.set(-half, y + up, z + back), b.set(-half, ey + up, ez + back), c.set(-half, y - up, z - back), u, 0, w, 0.5f);
		moving.add(ROD, a.set(half, ey + up, ez + back), b.set(half, y + up, z + back), c.set(half, ey - up, ez - back), u + w, 0, -w, 0.5f);
		moving.add(ROD, a.set(half, y + up, z + back), b.set(half, ey + up, ez + back), c.set(-half, y + up, z + back), u, 0, w, 0.5f);
		moving.add(ROD, a.set(-half, y - up, z - back), b.set(-half, ey - up, ez - back), c.set(half, y - up, z - back), u, 0, w, 0.5f);
		moving.add(ROD, a.set(-half, ey + up, ez + back), b.set(half, ey + up, ez + back), c.set(-half, ey - up, ez - back), u + w * 0.9f, 0.1f, 0, 0);
		if (at == 0) moving.add(ROD, a.set(half, y + up, z + back), b.set(-half, y + up, z + back), c.set(half, y - up, z - back), 0.01f, 0.1f, 0, 0);
	}

	/** Under the rod right before the hand: the foot, the spool with the line on it, and the crank, which turns while something is pulled up. */
	private void reel() {
		reel(-0.3f, -1.3f, 4.2f, 0.6f, 0.9f, 0.9f, 0);
		reel(-0.6f, -2.5f, 3.9f, 1.2f, 1.3f, 1.5f, 1);
		reel(-0.95f, -2.8f, 3.6f, 0.35f, 1.8f, 2.1f, 0);
		reel(0.6f, -2.8f, 3.6f, 0.35f, 1.8f, 2.1f, 0);
		float turned = -7 * Pose.pull(time);
		reel(-1.8f, -2.1f + 0.7f * Mth.cos(turned), 4.4f + 0.7f * Mth.sin(turned), 0.9f, 0.5f, 0.5f, 2);
	}

	private void reel(float x, float y, float z, float w, float h, float d, int color) {
		for (Vector3f[] side : Shape.sides(x, y, z, w, h, d)) moving.add(ROD, side[0], side[1], side[2], (color + 0.5f) / ROD_LENGTH, 0.75f, 0, 0);
	}

	private void floating() {
		// only what is above the water
		float low = Math.max(bob.y - FLOAT, SURFACE), high = bob.y - low;
		if (high <= 0) return;
		Vector3f[][] sides = Shape.sides(bob.x - FLOAT / 2, low, bob.z - FLOAT / 2, FLOAT, high, FLOAT);
		for (int i = 0; i < 5; i++) moving.add(STILL, sides[i][0], sides[i][1], sides[i][2], 7 * TILE + INSET, 0.001f, TILE - 2 * INSET, i == 4 ? 0.4f : 0.998f * high / FLOAT);
	}

	/** From the tip of the rod to the float: a thin strip that always faces the viewer, a little slack and moved by the wind. */
	private void line(Matrix3f camera) {
		float slack = 3 * stance.rod * (1 - 0.8f * Pose.pull(time)), wind = 0.8f * Mth.sin(time * 0.8f);
		for (int i = 0; i < LINE_PARTS; i++) {
			along(i / (float) LINE_PARTS, slack, wind, a);
			along((i + 1f) / LINE_PARTS, slack, wind, c);
			// across the line as it is seen, turned back into the world
			camera.transform(c.sub(a, b));
			b.set(-b.y, b.x, 0).normalize(0.07f);
			camera.transformTranspose(b);
			a.sub(b);
			c.sub(b);
			b.mul(2).add(a);
			moving.add(STILL, a, b, c, TILE * 7.5f, 0.75f, 0, 0);
		}
	}

	/** On the water around the float, one after another; when something bites they are clearer. */
	private void rings() {
		float strength = Math.min(1, 0.45f + Pose.sunk(time) + 2 * Pose.pull(time)) * stance.rod * stance.rod;
		for (int i = 0; i < 3; i++) {
			float age = Mth.frac(time * 0.22f + i / 3f), in = 1 + 5.5f * age, out = in + 0.22f;
			int bone = Shape.faint(STILL, 1 - 0.5f * strength * (1 - age) * Math.min(1, age * 6));
			for (int part = 0; part < RING_PARTS; part++) {
				float from = part * Mth.TWO_PI / RING_PARTS, to = (part + 1) * Mth.TWO_PI / RING_PARTS;
				onWater(from, in, a);
				onWater(from, out, b);
				onWater(to, in, c);
				moving.add(bone, a, b, c, TILE * 7.5f, 0.75f, 0, 0);
			}
		}
	}

	private static void onWater(float angle, float radius, Vector3f into) {
		into.set(FLOAT_X + Mth.cos(angle) * radius, SURFACE, FLOAT_Z + Mth.sin(angle) * radius);
	}

	private void along(float part, float slack, float wind, Vector3f into) {
		float sag = 4 * part * (1 - part);
		tip.lerp(bob, part, into).add(wind * sag, 0, -slack * sag);
	}

	/** The whole body turns around its hips. */
	private Matrix4f root(Matrix4f into) {
		return into.translation(0, stance.up + 14, stance.back).rotateYXZ((stance.yaw + slow * 5) * RAD, stance.pitch * RAD, 0).translate(0, -14, 0);
	}

	/** Hangs from the shoulders in strips, each a little further out than the one above it, with a wave running down. */
	private void cape() {
		float y = 24, z = -2.75f, length = 16f / CAPE_PARTS;
		for (int i = 0; i < CAPE_PARTS; i++) {
			float bend = (stance.cape + i * 0.9f + (2 + stance.cape * 0.1f) * i / CAPE_PARTS * Mth.sin(time * 2.1f - i * 0.5f) * 1.6f) * RAD;
			float nextY = y - length * Mth.cos(bend), nextZ = z - length * Mth.sin(bend), v = (1 + i * length) / 32;
			moving.add(1, a.set(5, y, z), b.set(-5, y, z), c.set(5, nextY, nextZ), 1 / 64f, v, 10 / 64f, length / 32);
			moving.add(1, a.set(-5, y, z + 0.3f), b.set(5, y, z + 0.3f), c.set(-5, nextY, nextZ + 0.3f), 12 / 64f, v, 10 / 64f, length / 32);
			y = nextY;
			z = nextZ;
		}
	}

	/** A soft round shadow, only on the blocks and not in the air beside them. */
	private void shade() {
		float r = 13 * stance.shadow + 4, side = 2 * r, front = stance.back - r;
		for (Block block : ROCK) {
			if (block.y != 0) continue;
			float x0 = Math.max(-r, block.x * 16 - 8), x1 = Math.min(r, block.x * 16 + 8), z0 = Math.max(front, block.z * 16), z1 = Math.min(front + side, block.z * 16 + 16);
			if (x1 <= x0 || z1 <= z0) continue;
			moving.add(STILL, a.set(x0, 0.15f, z0), b.set(x1, 0.15f, z0), c.set(x0, 0.15f, z1),
					TILE * 6 + (x0 + r) / side * TILE, (z0 - front) / side, (x1 - x0) / side * TILE, (z1 - z0) / side);
		}
	}

	/** Two crossed planes a tuft, the furthest tuft first, at angles that never show them edge-on, bent by a slow wind. */
	private void grass(Matrix3f camera) {
		for (int[] tuft : sorted(camera)) {
			float wind = 0.75f * Mth.sin(time * 0.8f + tuft[0] * 0.09f + tuft[1] * 0.05f) + 0.3f * Mth.sin(time * 1.7f + tuft[0] * 0.21f - tuft[1] * 0.13f);
			for (int angle = 65; angle >= -5; angle -= 70) {
				float dx = Mth.cos(angle * RAD) * 7, dz = -Mth.sin(angle * RAD) * 7;
				for (int j = 0; j < BLADE_PARTS; j++) {
					float up = 1 - j / (float) BLADE_PARTS, down = 1 - (j + 1) / (float) BLADE_PARTS, bent = wind * up * up, lessBent = wind * down * down;
					moving.add(STILL, a.set(tuft[0] - dx + bent, up * 9.5f, tuft[1] - dz), b.set(tuft[0] + dx + bent, up * 9.5f, tuft[1] + dz), c.set(tuft[0] - dx + lessBent, down * 9.5f, tuft[1] - dz),
							TILE * 5 + INSET, j / (float) BLADE_PARTS, TILE - 3 * INSET, 1f / BLADE_PARTS);
				}
			}
		}
	}

	private static int[][] sorted(Matrix3f camera) {
		int[][] tufts = TUFTS.clone();
		java.util.Arrays.sort(tufts, java.util.Comparator.comparingDouble(t -> camera.m02 * t[0] + camera.m22 * t[1]));
		return tufts;
	}

	/** Everything it keeps on the video card. */
	void close() {
		if (picture != null) picture.destroyBuffers();
		if (tiles != null) tiles.close();
		if (wood != null) wood.close();
		for (GpuBuffer buffer : new GpuBuffer[]{values, island, body, changing}) if (buffer != null) buffer.close();
		picture = null;
		tiles = wood = null;
		values = island = body = changing = null;
		shown = null;
	}
}
