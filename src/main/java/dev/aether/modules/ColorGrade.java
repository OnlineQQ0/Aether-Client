package dev.aether.modules;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.module.ModuleManager;
import dev.aether.setting.ModeSetting;
import dev.aether.setting.NumberSetting;
import dev.aether.util.WorldPicture;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;

/**
 * Colour grading: one pass over the world and the hand, before the HUD and the menus, which keep their colours. All
 * looks are the same few steps with other numbers, so there is one shader; the numbers go to the video card only when
 * they change.
 */
public class ColorGrade extends Module {
	private static final String VALUES = "ColorGradeConfig";
	private static final RenderPipeline PIPELINE = WorldPicture.pipeline("color_grade", VALUES, false);

	private final ModeSetting look = mode("look", "Preset", "Vivid", "Vivid", "Trailer", "Cinema", "Cold");
	private final NumberSetting strength = number("strength", "Strength", 60, 0, 100, 5, "%");

	private GpuBuffer values;
	private String sentLook;
	private double sentStrength;

	public ColorGrade() {
		super("color_grade", "Color Grading", "Colors of the world", Category.RENDER, "palette");
	}

	/** At zero strength there is nothing to do, and no pass. */
	public boolean active() {
		return isEnabled() && strength.get() > 0;
	}

	@Override
	public void onDisable() {
		if (!ModuleManager.MOTION_BLUR.isEnabled()) WorldPicture.release();
	}

	public void render() {
		if (!look.get().equals(sentLook) || strength.get() != sentStrength) send();
		WorldPicture.grade(PIPELINE, VALUES, values);
	}

	private void send() {
		if (values == null) values = WorldPicture.values("Aether color grade", 64);
		sentLook = look.get();
		sentStrength = strength.get();
		float part = strength.floatValue() / 100;
		try (MemoryStack stack = MemoryStack.stackPush()) {
			ByteBuffer bytes = stack.malloc(64);
			float lift = 0;
			switch (sentLook) {
				case "Trailer" -> {
					put(bytes, 0, 0.03f, 0.1f, -0.2f, 0.08f, 0.045f, -0.045f, 1.1f, 1.03f, 1.03f, 0.98f, 1.65f);
					lift = 1.6f;
				}
				case "Cinema" -> put(bytes, -0.02f, 0.03f, 0.055f, 0.2f, 0.07f, 0.02f, -0.07f, 0, 1, 1, 1, 0.78f);
				case "Cold" -> put(bytes, -0.004f, 0.004f, 0.02f, 0.14f, 0, 0, 0, 0, 0.86f, 0.985f, 1.12f, 0.92f);
				default -> put(bytes, 0, 0, 0, 0.2f, 0, 0, 0, 0.55f, 1, 1, 1, 1.05f);
			}
			bytes.putFloat(part).putFloat(lift).putFloat(0).putFloat(0).flip();
			RenderSystem.getDevice().createCommandEncoder().writeToBuffer(values.slice(), bytes);
		}
	}

	/** Added to the shadows, contrast; added to the lights, vibrance; white point, saturation. */
	private static void put(ByteBuffer bytes, float... look) {
		for (float value : look) bytes.putFloat(value);
	}
}
