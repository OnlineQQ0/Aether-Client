package dev.aether.util;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.WeatherEffectRenderer.ColumnInstance;
import net.minecraft.client.renderer.rendertype.OutputTarget;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.WeatherRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Rain and snow in the client's own way, over the columns the game has already found for this frame (so in the same
 * places and biomes): one square a column, like the game's, with thin streaks or soft flakes on it.
 */
public final class SoftWeather {
	private static final Identifier RAIN = Identifier.fromNamespaceAndPath("aether", "textures/sky/rain.png");
	private static final Identifier SNOW = Identifier.fromNamespaceAndPath("aether", "textures/sky/snow.png");
	private static final RenderPipeline PIPELINE = RenderPipeline.builder(RenderPipelines.WEATHER_SNIPPET)
		.withLocation(Identifier.fromNamespaceAndPath("aether", "pipeline/weather"))
		.withFragmentShader(Identifier.fromNamespaceAndPath("aether", "core/weather"))
		.withDepthWrite(false)
		.build();
	private static final RenderType RAIN_TYPE = type("aether_rain", RAIN), SNOW_TYPE = type("aether_snow", SNOW);

	private static final int RAIN_COLOR = 0xC6D3E8, SNOW_COLOR = 0xFFFFFF;
	/** Blocks per second. */
	private static final float RAIN_SPEED = 11, SNOW_SPEED = 0.75f;
	/** The pictures are four blocks high. */
	private static final float PER_BLOCK = 0.25f;

	private static double lastX, lastZ, clock;
	private static long lastFrame;
	/** How far the rain leans over per block of height: drops come toward a camera that moves. */
	private static float leanX, leanZ;

	private SoftWeather() {
	}

	private static RenderType type(String name, Identifier picture) {
		return RenderType.create(name, RenderSetup.builder(PIPELINE).withTexture("Sampler0", picture).setOutputTarget(OutputTarget.WEATHER_TARGET).useLightmap().createRenderSetup());
	}

	public static void render(MultiBufferSource buffers, Vec3 camera, WeatherRenderState state) {
		if (state.rainColumns.isEmpty() && state.snowColumns.isEmpty()) return;
		step(camera);
		// improved transparency sorts the weather by the depth it writes, so there the game's own pipeline has to do
		boolean depth = Minecraft.useShaderTransparency();
		if (!state.rainColumns.isEmpty()) rain(buffers.getBuffer(depth ? RenderTypes.weather(RAIN, true) : RAIN_TYPE), camera, state);
		if (!state.snowColumns.isEmpty()) snow(buffers.getBuffer(depth ? RenderTypes.weather(SNOW, true) : SNOW_TYPE), camera, state);
	}

	private static void step(Vec3 camera) {
		long now = System.nanoTime();
		float seconds = Math.min(0.1f, (now - lastFrame) / 1e9f);
		lastFrame = now;
		double movedX = camera.x - lastX, movedZ = camera.z - lastZ;
		lastX = camera.x;
		lastZ = camera.z;
		if (seconds <= 0 || Minecraft.getInstance().isPaused()) return;
		clock += seconds;
		float toX = (float) (movedX / seconds / RAIN_SPEED) * 0.45f, toZ = (float) (movedZ / seconds / RAIN_SPEED) * 0.45f;
		float far = Mth.sqrt(toX * toX + toZ * toZ);
		// a teleport is no movement
		if (far > 8) return;
		if (far > 0.3f) {
			toX *= 0.3f / far;
			toZ *= 0.3f / far;
		}
		float follow = 1 - (float) Math.exp(-seconds / 0.25f);
		leanX += (toX - leanX) * follow;
		leanZ += (toZ - leanZ) * follow;
	}

	private static float smooth(float t) {
		t = Mth.clamp(t, 0, 1);
		return t * t * (3 - 2 * t);
	}

	/** Thin right in front of the eyes, full from five blocks on, fading toward the edge of the weather. */
	private static float strength(float far, int radius) {
		return (0.12f + 0.88f * smooth((far - 0.8f) / 4.5f)) * (1 - 0.55f * smooth(far / radius)) * Mth.clamp((radius * 1.2f - far) / (radius * 0.2f), 0, 1);
	}

	private static int hash(ColumnInstance column) {
		int h = column.x() * 0x9E3779B1 ^ column.z() * 0x85EBCA6B;
		h ^= h >>> 15;
		h *= 0x2C1B3C6D;
		return h ^ h >>> 13;
	}

	private static void rain(VertexConsumer to, Vec3 camera, WeatherRenderState state) {
		for (ColumnInstance column : state.rainColumns) {
			float x = (float) (column.x() + 0.5 - camera.x), z = (float) (column.z() + 0.5 - camera.z);
			float far = Mth.sqrt(x * x + z * z);
			if (far < 0.8f) continue;
			float alpha = 0.62f * state.intensity * strength(far, state.radius);
			if (alpha < 0.01f) continue;
			int hash = hash(column);
			float own = (hash >>> 8 & 255) / 255f;
			float bottom = (float) (column.bottomY() - camera.y), top = (float) (column.topY() - camera.y);
			// it leans around the height of the eyes, where one looks; rain on a roof overhead around where it lands
			float pivot = Mth.clamp(0, bottom, top);
			float fall = (float) (clock * (RAIN_SPEED + 3 * own) * PER_BLOCK % 1) + (hash >>> 16 & 255) / 255f;
			column(to, column, hash, x, z, far, bottom, top, leanX + (own - 0.5f) * 0.03f, leanZ + (0.5f - own) * 0.03f, pivot, fall, ARGB.color((int) (alpha * 255), RAIN_COLOR));
		}
	}

	private static void snow(VertexConsumer to, Vec3 camera, WeatherRenderState state) {
		for (ColumnInstance column : state.snowColumns) {
			int hash = hash(column);
			float own = (hash >>> 8 & 255) / 255f, phase = own * Mth.TWO_PI;
			double sway = clock * (0.7 + 0.5 * own);
			float x = (float) (column.x() + 0.5 - camera.x) + 0.3f * Mth.sin(sway + phase), z = (float) (column.z() + 0.5 - camera.z) + 0.3f * Mth.sin(sway * 0.8 + phase * 2);
			float far = Mth.sqrt(x * x + z * z);
			if (far < 0.8f) continue;
			float alpha = 0.95f * state.intensity * strength(far, state.radius);
			if (alpha < 0.01f) continue;
			float fall = (float) (clock * (SNOW_SPEED + 0.5f * own) * PER_BLOCK % 1) + (hash >>> 16 & 255) / 255f;
			column(to, column, hash, x, z, far, (float) (column.bottomY() - camera.y), (float) (column.topY() - camera.y), 0, 0, 0, fall, ARGB.color((int) (alpha * 255), SNOW_COLOR));
		}
	}

	/** One square, turned toward the camera, with one of the four variants of the picture, half of them mirrored. */
	private static void column(VertexConsumer to, ColumnInstance column, int hash, float x, float z, float far, float bottom, float top, float leanX, float leanZ, float pivot, float fall, int color) {
		float sideX = -z / far / 2, sideZ = x / far / 2;
		float left = (hash & 3) * 0.25f, right = left + 0.25f;
		if ((hash & 4) != 0) {
			float was = left;
			left = right;
			right = was;
		}
		float upperX = x + (top - pivot) * leanX, upperZ = z + (top - pivot) * leanZ, lowerX = x + (bottom - pivot) * leanX, lowerZ = z + (bottom - pivot) * leanZ;
		float upperV = -column.topY() * PER_BLOCK - fall, lowerV = -column.bottomY() * PER_BLOCK - fall;
		int light = column.lightCoords();
		to.addVertex(upperX - sideX, top, upperZ - sideZ).setUv(left, upperV).setColor(color).setLight(light);
		to.addVertex(upperX + sideX, top, upperZ + sideZ).setUv(right, upperV).setColor(color).setLight(light);
		to.addVertex(lowerX + sideX, bottom, lowerZ + sideZ).setUv(right, lowerV).setColor(color).setLight(light);
		to.addVertex(lowerX - sideX, bottom, lowerZ - sideZ).setUv(left, lowerV).setColor(color).setLight(light);
	}
}
