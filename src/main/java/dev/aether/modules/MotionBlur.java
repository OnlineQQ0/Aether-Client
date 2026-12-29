package dev.aether.modules;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.module.ModuleManager;
import dev.aether.setting.NumberSetting;
import dev.aether.util.WorldPicture;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;

/**
 * Motion blur along the camera's movement. Each pixel is traced back to where it was on screen in the previous frame
 * (from the depth and both frames' camera matrices) and smeared along that path. Nothing from older frames is mixed
 * in, so the picture never lags behind the view; frame blending did, and read as a low frame rate.
 * <p>
 * Runs right after the world is drawn, while the depth buffer still holds the world: the hand, HUD and menus come
 * later and stay sharp.
 */
public class MotionBlur extends Module {
	private static final String VALUES = "MotionBlurConfig";
	private static final RenderPipeline PIPELINE = WorldPicture.pipeline("motion_blur", VALUES, true);
	private static final int VALUES_SIZE = 80;
	/** Exposure per strength step: the blur covers the camera's movement over strength * 2.5 ms. */
	private static final float SECONDS_PER_STEP = 0.0025f;

	private final NumberSetting strength = number("strength", "Strength", 5, 1, 10, 1, "");

	private GpuBuffer values;
	private final Matrix4f lastViewProjection = new Matrix4f();
	private Vec3 lastPosition;
	private long lastFrame;

	public MotionBlur() {
		super("motion_blur", "Motion Blur", "Smooth blur while the camera moves", Category.EFFECTS, "sparkles");
	}

	@Override
	public void onDisable() {
		lastPosition = null;
		if (!ModuleManager.COLOR_GRADE.isEnabled()) WorldPicture.release();
	}

	/**
	 * Blurs the world picture. The view matrix holds only the camera's rotation: the world is drawn relative to the
	 * camera, so the camera's own movement between frames is added from its positions.
	 */
	public void render(Matrix4fc projection, Matrix4fc view, Vec3 position) {
		long now = System.nanoTime();
		float seconds = (now - lastFrame) / 1e9f;
		lastFrame = now;
		Matrix4f viewProjection = projection.mul(view, new Matrix4f());
		// standing still there is nothing to blur, and a pass over the whole screen would only copy it
		if (position.equals(lastPosition) && viewProjection.equals(lastViewProjection, 1.0E-6f)) return;
		// after a pause or a teleport the previous frame says nothing about this one's motion
		boolean fresh = lastPosition == null || seconds > 0.25f || position.distanceToSqr(lastPosition) > 64;

		Matrix4f reproject = new Matrix4f();
		float exposure = 0;
		if (!fresh) {
			Vec3 moved = position.subtract(lastPosition);
			reproject.set(lastViewProjection)
					.translate((float) moved.x, (float) moved.y, (float) moved.z)
					.mul(new Matrix4f(viewProjection).invert());
			// the screen motion measured is one frame's worth; scaling by exposure over frame time keeps the trail
			// the same length at any frame rate
			exposure = (float) Math.round(strength.get()) * SECONDS_PER_STEP / Math.max(seconds, 0.001f);
		}
		lastViewProjection.set(viewProjection);
		lastPosition = position;
		if (fresh) return;
		if (values == null) values = WorldPicture.values("Aether motion blur", VALUES_SIZE);
		try (MemoryStack stack = MemoryStack.stackPush()) {
			ByteBuffer bytes = stack.calloc(VALUES_SIZE);
			reproject.get(0, bytes);
			bytes.putFloat(64, exposure);
			RenderSystem.getDevice().createCommandEncoder().writeToBuffer(values.slice(), bytes);
		}
		WorldPicture.change(PIPELINE, VALUES, values, ModuleManager.COLOR_GRADE.active());
	}
}
