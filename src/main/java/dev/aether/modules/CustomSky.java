package dev.aether.modules;

import dev.aether.module.Category;
import dev.aether.module.Module;
import dev.aether.setting.BoolSetting;
import dev.aether.setting.ColorSetting;
import dev.aether.setting.ModeSetting;
import dev.aether.setting.NumberSetting;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.state.SkyRenderState;
import net.minecraft.util.Util;
import net.minecraft.world.level.dimension.DimensionType;
import org.joml.Vector4f;

/**
 * The client's own sky for the Overworld. By night: a Milky Way with nebulae, an aurora over the horizon, brighter
 * and more numerous stars. By day: high thin clouds and a soft glow around the sun. Under it all, its own colours
 * for day, night and sunset; the horizon (which the game paints in the fog colour) follows them.
 */
public class CustomSky extends Module {
	/** Day top, day horizon, night top, night horizon, sunset. */
	private static final int[] AETHER = {0x4E63F2, 0xA9C4FF, 0x0C0A24, 0x2C1D5C, 0xFF6FB5};
	private static final int[] WARM = {0x3A86F0, 0xFFD9B0, 0x080C1C, 0x1D2B4D, 0xFF8A3C};
	private static final int[] DEEP = {0x2670F0, 0xBFE3FF, 0x04060F, 0x0F1C38, 0xFF7A5C};

	private final ModeSetting look = mode("look", "Look", "Aether", "Aether", "Warm", "Deep", "Custom");
	private final ColorSetting dayTop = color("day_top", "Day: overhead", 0xFF4E63F2).visibleWhen(() -> look.is("Custom"));
	private final ColorSetting dayHorizon = color("day_horizon", "Day: horizon", 0xFFA9C4FF).visibleWhen(() -> look.is("Custom"));
	private final ColorSetting nightTop = color("night_top", "Night: overhead", 0xFF0C0A24).visibleWhen(() -> look.is("Custom"));
	private final ColorSetting nightHorizon = color("night_horizon", "Night: horizon", 0xFF2C1D5C).visibleWhen(() -> look.is("Custom"));
	private final ColorSetting sunset = color("sunset", "Sunset glow", 0xFFFF6FB5).visibleWhen(() -> look.is("Custom"));
	private final BoolSetting horizon = bool("horizon", "Horizon and fog follow the sky", true);
	private final NumberSetting stars = number("stars", "Star brightness", 160, 100, 300, 10, "%");
	private final ModeSetting starCount = mode("star_count", "Number of stars", "Many", "Vanilla", "Many", "Lots");
	private final BoolSetting galaxy = bool("galaxy", "Milky Way and nebulae", true);
	private final NumberSetting galaxyStrength = number("galaxy_strength", "Milky Way brightness", 100, 20, 200, 10, "%").visibleWhen(galaxy::get);
	private final BoolSetting aurora = bool("aurora", "Aurora at night", true);
	private final BoolSetting cirrus = bool("cirrus", "High clouds by day", true);
	private final BoolSetting halo = bool("halo", "Glow around the sun and the moon", true);
	private final BoolSetting fallingStars = bool("falling_stars", "Falling stars", true);
	private final BoolSetting rainbow = bool("rainbow", "Rainbow after rain", true);
	private final ModeSetting weather = mode("weather", "Rain and snow", "Soft", "Game", "Soft");

	private static final net.minecraft.resources.Identifier NIGHT = net.minecraft.resources.Identifier.fromNamespaceAndPath("aether", "textures/sky/night.png");
	private static final net.minecraft.resources.Identifier AURORA = net.minecraft.resources.Identifier.fromNamespaceAndPath("aether", "textures/sky/aurora.png");
	private static final net.minecraft.resources.Identifier CIRRUS = net.minecraft.resources.Identifier.fromNamespaceAndPath("aether", "textures/sky/cirrus.png");
	private static final net.minecraft.resources.Identifier GLOW = net.minecraft.resources.Identifier.fromNamespaceAndPath("aether", "textures/sky/glow.png");
	private static final net.minecraft.resources.Identifier METEOR = net.minecraft.resources.Identifier.fromNamespaceAndPath("aether", "textures/sky/meteor.png");
	private static final net.minecraft.resources.Identifier RAINBOW = net.minecraft.resources.Identifier.fromNamespaceAndPath("aether", "textures/sky/rainbow.png");
	/** The heights of the picture the aurora takes up; the rest of it is black. */
	private static final float AURORA_TOP = 0.23f, AURORA_BOTTOM = 0.47f;
	/** Seconds, and the angles the picture of the bow covers: the colours themselves lie between 40 and 43 degrees. */
	private static final float RAINBOW_LASTS = 120, RAINBOW_INNER = (float) Math.toRadians(37), RAINBOW_OUTER = (float) Math.toRadians(44);
	private boolean overworld;

	/** 0 by day, 1 in full night; and how clear the weather is. Remembered from the last sky frame for the fog. */
	private float night, clear = 1;

	/** The falling star: when it lights up and for how long (ms), where in the sky, which way and how far it goes (radians). */
	private long starAt, starLasts;
	private float starYaw, starTilt, starHeading, starPath;

	/** Whether it has been raining in this world, and when that ended (0 when there's no rainbow). */
	private boolean rained;
	private long rainbowAt;
	private int world;

	public CustomSky() {
		super("custom_sky", "Sky", "The client's own sky: Milky Way, aurora, clouds", Category.RENDER, "sun");
	}

	/** Rain that ends while the module is off is no reason for a rainbow later. */
	@Override
	public void onDisable() {
		rained = false;
		rainbowAt = 0;
	}

	private int[] palette() {
		return switch (look.get()) {
			case "Warm" -> WARM;
			case "Deep" -> DEEP;
			case "Custom" -> new int[]{dayTop.rgb(), dayHorizon.rgb(), nightTop.rgb(), nightHorizon.rgb(), sunset.rgb()};
			default -> AETHER;
		};
	}

	private static int mix(int a, int b, float t) {
		int r = Math.round((a >> 16 & 255) + ((b >> 16 & 255) - (a >> 16 & 255)) * t);
		int g = Math.round((a >> 8 & 255) + ((b >> 8 & 255) - (a >> 8 & 255)) * t);
		int bl = Math.round((a & 255) + ((b & 255) - (a & 255)) * t);
		return r << 16 | g << 8 | bl;
	}

	/** Rain and thunder take the colour out of the sky. */
	private int weather(int rgb) {
		int grey = Math.round(((rgb >> 16 & 255) + (rgb >> 8 & 255) + (rgb & 255)) / 3f * 0.55f);
		return mix(grey << 16 | grey << 8 | grey, rgb, clear);
	}

	/** Called with the sky's state for this frame, after the game has filled it in. */
	public void apply(ClientLevel level, SkyRenderState state) {
		overworld = state.skybox == DimensionType.Skybox.OVERWORLD;
		if (!isEnabled() || !overworld) return;
		// the game brings its stars up to 0.5 through dusk: that is the measure of night
		night = Math.max(0, Math.min(1, state.starBrightness * 2));
		clear = Math.max(0, Math.min(1, state.rainBrightness));
		watchRain(level);
		int[] p = palette();
		state.skyColor = 0xFF000000 | weather(mix(p[0], p[2], night));
		int glow = state.sunriseAndSunsetColor;
		if ((glow >>> 24) != 0) state.sunriseAndSunsetColor = (glow & 0xFF000000) | mix(glow & 0xFFFFFF, p[4], 0.75f);
		state.starBrightness = Math.min(1, state.starBrightness * stars.floatValue() / 100f);
	}

	/** The bow comes when the rain has all but gone; the next world hasn't seen the rain of the last one. */
	private void watchRain(ClientLevel level) {
		int now = System.identityHashCode(level);
		if (now != world) {
			world = now;
			rained = false;
			rainbowAt = 0;
		}
		if (clear < 0.4f) {
			rained = true;
			rainbowAt = 0;
		} else if (rained && clear > 0.8f) {
			rained = false;
			rainbowAt = Util.getMillis();
		}
	}

	/**
	 * The fog (and with it the band at the horizon) in the sky's horizon colour. The game's own brightness is
	 * kept, so darkness from the void, the time of day or an effect still shows.
	 */
	public void tintFog(ClientLevel level, Vector4f color) {
		if (!isEnabled() || !horizon.get() || level.dimensionType().skybox() != DimensionType.Skybox.OVERWORLD) return;
		int[] p = palette();
		int target = weather(mix(p[1], p[3], night));
		float tr = (target >> 16 & 255) / 255f, tg = (target >> 8 & 255) / 255f, tb = (target & 255) / 255f;
		float had = 0.299f * color.x + 0.587f * color.y + 0.114f * color.z;
		float want = 0.299f * tr + 0.587f * tg + 0.114f * tb;
		// never brighter than the look intends, but as dark as the game made it
		float k = want <= 0.001f ? 0 : Math.min(1, had / want * (1 + night * 2.5f));
		color.set(tr * k, tg * k, tb * k, color.w);
	}

	/**
	 * The pictures on the sky, drawn right after the game's sun, moon and stars. The pose is the sky's own
	 * (before the game turns it toward the sun); angles are in radians.
	 */
	public void draw(com.mojang.blaze3d.vertex.PoseStack pose, float sunAngle, float moonAngle, float starAngle) {
		if (!isEnabled() || !overworld) return;
		float day = 1 - night;
		double seconds = (System.currentTimeMillis() % 3_600_000L) / 1000.0;
		int[] p = palette();
		if (galaxy.get()) {
			// turns with the stars
			pose.pushPose();
			pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(-90));
			pose.mulPose(com.mojang.math.Axis.XP.rotation(starAngle));
			dev.aether.util.SkyDome.dome(pose, NIGHT, 1, 1, 1, night * night * clear * galaxyStrength.floatValue() / 100f);
			pose.popPose();
		}
		if (aurora.get()) {
			// two copies drifting against each other and breathing: the curtains seem to move
			float breathe = 0.75f + 0.25f * (float) Math.sin(seconds * 0.35);
			// only once it is properly dark: not over the sunset
			float dark = Math.max(0, Math.min(1, (night - 0.6f) / 0.4f));
			dark = dark * dark * (3 - 2 * dark);
			pose.pushPose();
			pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees((float) (seconds * 0.35 % 360)));
			dev.aether.util.SkyDome.dome(pose, AURORA, AURORA_TOP, AURORA_BOTTOM, 1, 1, 1, dark * clear * 0.7f * breathe);
			pose.popPose();
			pose.pushPose();
			pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees((float) (137 - seconds * 0.22 % 360)));
			dev.aether.util.SkyDome.dome(pose, AURORA, AURORA_TOP, AURORA_BOTTOM, 0.8f, 1, 1, dark * clear * 0.5f * (1.5f - breathe));
			pose.popPose();
		}
		if (cirrus.get()) {
			// drifts slowly; warmed by the sunset colour as the day ends
			int tint = mix(0xFFFFFF, p[4], Math.min(1, night * 1.6f));
			pose.pushPose();
			pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees((float) (seconds * 0.12 % 360)));
			dev.aether.util.SkyDome.dome(pose, CIRRUS, 0, 0.5f, (tint >> 16 & 255) / 255f, (tint >> 8 & 255) / 255f, (tint & 255) / 255f, day * clear * 0.9f);
			pose.popPose();
		}
		if (halo.get()) {
			pose.pushPose();
			pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(-90));
			pose.pushPose();
			pose.mulPose(com.mojang.math.Axis.XP.rotation(sunAngle));
			int warm = mix(0xFFF1D0, p[4], Math.min(1, night * 2));
			dev.aether.util.SkyDome.glow(pose, GLOW, 95, (warm >> 16 & 255) / 255f, (warm >> 8 & 255) / 255f, (warm & 255) / 255f, clear * 0.5f);
			pose.popPose();
			pose.pushPose();
			pose.mulPose(com.mojang.math.Axis.XP.rotation(moonAngle));
			dev.aether.util.SkyDome.glow(pose, GLOW, 60, 0.72f, 0.80f, 1f, clear * night * 0.42f);
			pose.popPose();
			pose.popPose();
		}
		if (rainbow.get() && rainbowAt != 0) rainbow(pose, sunAngle);
		if (fallingStars.get()) fallingStar(pose);
		dev.aether.util.SkyDome.draw();
	}

	private static float smooth(float t) {
		t = Math.max(0, Math.min(1, t));
		return t * t * (3 - 2 * t);
	}

	/** 42 degrees around the point opposite the sun: the lower the sun, the higher the bow, and none while it's higher than that. */
	private void rainbow(com.mojang.blaze3d.vertex.PoseStack pose, float sunAngle) {
		float age = (Util.getMillis() - rainbowAt) / 1000f;
		if (age > RAINBOW_LASTS) {
			rainbowAt = 0;
			return;
		}
		// it goes with the setting sun, and stands out more the darker the sky behind it is
		float shown = smooth(age / 5) * smooth((RAINBOW_LASTS - age) / 12) * clear * smooth((float) Math.cos(sunAngle) * 9) * (1 - 0.4f * night);
		if (shown <= 0) return;
		pose.pushPose();
		pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(-90));
		pose.mulPose(com.mojang.math.Axis.XP.rotation(sunAngle + (float) Math.PI));
		dev.aether.util.SkyDome.bow(pose, RAINBOW, sunAngle + (float) Math.PI, RAINBOW_INNER, RAINBOW_OUTER, shown * 0.36f);
		pose.popPose();
	}

	private void fallingStar(com.mojang.blaze3d.vertex.PoseStack pose) {
		float dark = smooth((night - 0.7f) / 0.3f) * clear;
		if (dark < 0.05f) {
			starAt = 0;
			return;
		}
		long now = Util.getMillis();
		if (starAt == 0 || now > starAt + starLasts) {
			nextStar(now);
			return;
		}
		if (now < starAt) return;
		float t = (now - starAt) / (float) starLasts;
		// it flares up fast and burns out slowly, and the tail grows out of it
		float light = smooth(t / 0.18f) * smooth((1 - t) / 0.55f);
		float length = 15 * smooth(t / 0.35f) * (1 - 0.35f * t) + 2;
		pose.pushPose();
		pose.mulPose(com.mojang.math.Axis.YP.rotation(starYaw));
		pose.mulPose(com.mojang.math.Axis.XP.rotation(starTilt));
		pose.mulPose(com.mojang.math.Axis.YP.rotation(starHeading));
		pose.mulPose(com.mojang.math.Axis.ZP.rotation((0.5f - t) * starPath));
		dev.aether.util.SkyDome.glow(pose, METEOR, length, 0.9f, 1, 1, 1, light * dark * 0.9f);
		pose.popPose();
	}

	/** Mostly where one looks, between the horizon and the point overhead, going sideways and down. */
	private void nextStar(long now) {
		java.util.concurrent.ThreadLocalRandom random = java.util.concurrent.ThreadLocalRandom.current();
		starAt = now + random.nextLong(8_000, 25_000);
		starLasts = random.nextLong(400, 900);
		starYaw = (float) Math.toRadians(random.nextDouble(-75, 75) - mc.gameRenderer.getMainCamera().yRot());
		starTilt = (float) Math.toRadians(random.nextDouble(40, 62));
		double down = Math.toRadians(random.nextDouble(12, 42));
		starHeading = (float) Math.atan2(-Math.sin(down), random.nextBoolean() ? Math.cos(down) : -Math.cos(down));
		starPath = (float) Math.toRadians(random.nextDouble(14, 26));
	}

	/** Whether the rain and snow are the client's own. */
	public boolean softWeather() {
		return isEnabled() && weather.is("Soft");
	}

	/** How many stars the sky is built with. */
	public int starCount(int vanilla) {
		if (!isEnabled()) return vanilla;
		return starCount.is("Lots") ? 7000 : starCount.is("Many") ? 3500 : vanilla;
	}
}
