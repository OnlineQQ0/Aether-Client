package dev.aether.modules;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.aether.mixin.PostChainAccessor;
import dev.aether.mixin.PostPassAccessor;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.ModeSetting;
import dev.aether.setting.NumberSetting;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelTargetBundle;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.PostPass;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;
import java.util.Map;

/**
 * Motion blur: each frame of the world is blended with what was on screen before it, so fast turns leave a soft
 * trail. Done as a post effect on the world only; the HUD and menus stay sharp.
 * <p>
 * How much of the old picture stays is worked out every frame: from the frame's length, so the trail is as long at
 * 60 frames a second as at 300, and, in the "camera" mode, from how fast the view is turning.
 */
public class MotionBlur extends Module {
	private static final Identifier CHAIN = Identifier.fromNamespaceAndPath("aether", "motion_blur");
	private static final String UNIFORM = "MotionBlurConfig";

	private final NumberSetting strength = number("strength", "Strength", 5, 1, 10, 1, "");
	private final ModeSetting when = mode("when", "Blur", "Always", "Always", "When the view moves");

	/** The chain the amount buffer was put into; a resource reload makes a new one. */
	private PostChain prepared;
	private GpuBuffer amount;
	private long lastFrame;
	private int lastWidth, lastHeight;
	private float lastYaw, lastPitch, moving;
	private Vec3 lastPos = Vec3.ZERO;

	public MotionBlur() {
		super("motion_blur", "Motion Blur", "A soft trail on fast camera moves", Category.EFFECTS, "sparkles");
	}

	/** The game makes the effect's settings read-only; ours has to change every frame, so it gets a buffer of its own. */
	private boolean prepare(PostChain chain) {
		if (chain == prepared) return amount != null;
		prepared = chain;
		amount = null;
		for (PostPass pass : ((PostChainAccessor) chain).aether$passes()) {
			Map<String, GpuBuffer> uniforms = ((PostPassAccessor) pass).aether$uniforms();
			GpuBuffer old = uniforms.get(UNIFORM);
			if (old == null) continue;
			amount = RenderSystem.getDevice().createBuffer(() -> "Aether motion blur amount", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, 16);
			uniforms.put(UNIFORM, amount);
			old.close();
		}
		return amount != null;
	}

	/** Runs over the finished world picture, before the HUD is drawn on top. */
	public void render(GraphicsResourceAllocator pool) {
		PostChain chain = mc.getShaderManager().getPostChain(CHAIN, LevelTargetBundle.MAIN_TARGETS);
		if (chain == null || !prepare(chain)) return;
		var target = mc.getMainRenderTarget();
		long now = System.nanoTime();
		float seconds = (now - lastFrame) / 1e9f;
		// after a pause, or a new window size, what was kept is an old picture: start again from this frame
		boolean fresh = seconds > 0.25f || target.width != lastWidth || target.height != lastHeight;
		lastFrame = now;
		lastWidth = target.width;
		lastHeight = target.height;

		Camera camera = mc.gameRenderer.getMainCamera();
		float turned = Math.abs(net.minecraft.util.Mth.wrapDegrees(camera.yRot() - lastYaw)) + Math.abs(camera.xRot() - lastPitch);
		float moved = (float) camera.position().distanceTo(lastPos);
		lastYaw = camera.yRot();
		lastPitch = camera.xRot();
		lastPos = camera.position();
		// degrees and blocks a second: a slow look around blurs little, a flick blurs fully
		float speed = fresh ? 0 : Math.min(1, (turned / seconds) / 180f + (moved / seconds) / 30f);
		moving = fresh ? 0 : moving + (speed - moving) * Math.min(1, seconds * 12);

		// how much of the old picture is left after 1/60 of a second
		float keep = 0.30f + 0.06f * (float) Math.round(strength.get());
		if (when.get().equals("When the view moves")) keep *= moving;
		float value = fresh ? 0 : (float) Math.pow(Math.min(0.95f, keep), Math.min(seconds, 0.1f) * 60);
		try (MemoryStack stack = MemoryStack.stackPush()) {
			ByteBuffer bytes = stack.malloc(16);
			bytes.putFloat(0, value);
			RenderSystem.getDevice().createCommandEncoder().writeToBuffer(amount.slice(), bytes);
		}
		chain.process(target, pool);
	}
}
