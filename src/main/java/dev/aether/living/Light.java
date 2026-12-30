package dev.aether.living;

import dev.aether.module.ModuleManager;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;

/** What the small things of the living world share: how bright it is where they are, and how they go out near the eye. */
final class Light {
	private Light() {
	}

	/** How bright something without a light of its own looks there, from 0 to 1. */
	static float at(ClientLevel level, BlockPos pos) {
		if (ModuleManager.FULLBRIGHT.isEnabled()) return 1;
		int sky = level.getBrightness(LightLayer.SKY, pos) - level.getSkyDarken(), block = level.getBrightness(LightLayer.BLOCK, pos);
		return 0.12f + 0.88f * LightTexture.getBrightness(level.dimensionType(), Mth.clamp(Math.max(sky, block), 0, 15));
	}

	/** Nothing passes right in front of the eyes. */
	static float near(double distance) {
		return Mth.clamp((float) (distance - 2) / 1.5f, 0, 1);
	}

	static int shade(int rgb, float light) {
		return Math.round((rgb >> 16 & 255) * light) << 16 | Math.round((rgb >> 8 & 255) * light) << 8 | Math.round((rgb & 255) * light);
	}

	static boolean near(Vec3 a, double x, double y, double z, double range) {
		return a.distanceToSqr(x, y, z) < range * range;
	}
}
