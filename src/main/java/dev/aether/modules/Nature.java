package dev.aether.modules;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.ColorSetting;
import dev.aether.setting.NumberSetting;
import net.minecraft.core.SectionPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.material.FluidState;
import org.lwjgl.glfw.GLFW;

/**
 * Water, grass and leaves in colours of one's own. The colours go into the chunks while they are built, by way of the
 * game's biome colours (Sodium asks for the same ones), so a frame costs what it did; the chunks are built anew only
 * when a changed setting has been let go.
 */
public class Nature extends Module {
	private final ColorSetting water = add(new ColorSetting("water", "Water color", 0xFF14A5C6, false));
	private final NumberSetting waterStrength = number("water_strength", "Water color strength", 80, 0, 100, 5, "%");
	private final NumberSetting clarity = number("clarity", "Water transparency", 30, 0, 100, 5, "%");
	private final ColorSetting foliage = add(new ColorSetting("foliage", "Grass and leaves", 0xFF5FA85A, false));
	private final NumberSetting foliageStrength = number("foliage_strength", "Foliage color strength", 0, 0, 100, 5, "%");

	/** What the chunks are built with, or null with the module off. Swapped as a whole: several threads read it. */
	private record Look(int water, float waterStrength, float waterAlpha, int foliage, float foliageStrength) {
	}

	private static volatile Look look;

	public Nature() {
		super("nature", "Water and Foliage", "Water, grass and leaves in your colors", Category.RENDER, "droplet");
	}

	private Look wanted() {
		// even the clearest water keeps a trace of its surface
		return new Look(water.rgb(), waterStrength.floatValue() / 100, 1 - 0.85f * clarity.floatValue() / 100, foliage.rgb(), foliageStrength.floatValue() / 100);
	}

	@Override
	public void onEnable() {
		look = wanted();
		rebuild();
	}

	@Override
	public void onDisable() {
		look = null;
		rebuild();
	}

	@Override
	public void onTick() {
		Look wanted = wanted();
		if (wanted.equals(look) || GLFW.glfwGetMouseButton(mc.getWindow().handle(), InputConstants.MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS) return;
		look = wanted;
		rebuild();
	}

	/** The old chunks stay until the new ones are ready, unlike after changing the game's own graphics settings. */
	private void rebuild() {
		if (mc.level == null) return;
		int far = mc.options.getEffectiveRenderDistance() + 1;
		int x = SectionPos.blockToSectionCoord(mc.gameRenderer.getMainCamera().position().x), z = SectionPos.blockToSectionCoord(mc.gameRenderer.getMainCamera().position().z);
		mc.levelRenderer.setSectionRangeDirty(x - far, mc.level.getMinSectionY(), z - far, x + far, mc.level.getMaxSectionY(), z + far);
	}

	private static int mix(int argb, int to, float strength) {
		int r = Math.round((argb >> 16 & 255) + ((to >> 16 & 255) - (argb >> 16 & 255)) * strength);
		int g = Math.round((argb >> 8 & 255) + ((to >> 8 & 255) - (argb >> 8 & 255)) * strength);
		int b = Math.round((argb & 255) + ((to & 255) - (argb & 255)) * strength);
		return argb & 0xFF000000 | r << 16 | g << 8 | b;
	}

	public static int water(int biome) {
		Look now = look;
		return now == null ? biome : mix(biome, now.water, now.waterStrength);
	}

	public static int foliage(int biome) {
		Look now = look;
		return now == null || now.foliageStrength == 0 ? biome : mix(biome, now.foliage, now.foliageStrength);
	}

	/** What one sees from a distance under water: the water's colour with most of its light gone. */
	public static int waterFog(int biome) {
		Look now = look;
		if (now == null) return biome;
		int deep = (now.water >> 16 & 255) * 3 / 10 << 16 | (now.water >> 8 & 255) * 3 / 10 << 8 | (now.water & 255) * 3 / 10;
		return mix(biome, deep, now.waterStrength);
	}

	/** The alpha a vertex of this fluid gets; the picture of the water has one of its own on top. */
	public static float alpha(FluidState fluid) {
		Look now = look;
		return now == null || !fluid.is(FluidTags.WATER) ? 1 : now.waterAlpha;
	}

	/** The game's fluid renderer writes every vertex as opaque; here its alpha is swapped on the way into the mesh. */
	public static VertexConsumer clear(VertexConsumer mesh, FluidState fluid) {
		float alpha = alpha(fluid);
		// the renderer may be entered twice for one block, through the hook for other mods' fluids
		return alpha == 1 || mesh instanceof ClearWater ? mesh : new ClearWater(mesh, Math.round(alpha * 255));
	}

	private record ClearWater(VertexConsumer mesh, int alpha) implements VertexConsumer {
		@Override
		public VertexConsumer addVertex(float x, float y, float z) {
			mesh.addVertex(x, y, z);
			return this;
		}

		@Override
		public VertexConsumer setColor(int r, int g, int b, int a) {
			mesh.setColor(r, g, b, alpha);
			return this;
		}

		@Override
		public VertexConsumer setColor(int argb) {
			mesh.setColor(argb & 0xFFFFFF | alpha << 24);
			return this;
		}

		@Override
		public VertexConsumer setUv(float u, float v) {
			mesh.setUv(u, v);
			return this;
		}

		@Override
		public VertexConsumer setUv1(int u, int v) {
			mesh.setUv1(u, v);
			return this;
		}

		@Override
		public VertexConsumer setUv2(int u, int v) {
			mesh.setUv2(u, v);
			return this;
		}

		@Override
		public VertexConsumer setNormal(float x, float y, float z) {
			mesh.setNormal(x, y, z);
			return this;
		}

		@Override
		public VertexConsumer setLineWidth(float width) {
			mesh.setLineWidth(width);
			return this;
		}
	}
}
