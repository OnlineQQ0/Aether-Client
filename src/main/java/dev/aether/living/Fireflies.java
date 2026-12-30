package dev.aether.living;

import dev.aether.util.Glow;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** A few points of light over the grass of a warm night. They wander on their own and go out before one reaches them. */
public final class Fireflies {
	private static final int MOST = 12, RANGE = 20, FADE = 30;
	private static final int HALO = 0xB9D455, CORE = 0xE4EE92;

	private static final class Firefly {
		double x, y, z, ox, oy, oz;
		float heading, turning, height, speed, period, phase, shown, oshown;
		int life, ground;
	}

	private final List<Firefly> flies = new ArrayList<>();
	private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
	private float night;

	public void clear() {
		flies.clear();
	}

	public boolean isEmpty() {
		return flies.isEmpty();
	}

	public void tick(ClientLevel level, Vec3 player, RandomSource random) {
		night = Minecraft.getInstance().gameRenderer.getMainCamera().attributeProbe().getValue(EnvironmentAttributes.STAR_BRIGHTNESS, 1) * 2 * (1 - level.getRainLevel(1));
		if (night > 0.6f && flies.size() < MOST && random.nextInt(6) == 0) look(level, player, random);
		for (int i = flies.size() - 1; i >= 0; i--) {
			Firefly fly = flies.get(i);
			fly(level, player, random, fly);
			if (fly.life <= 0 && fly.shown == 0 || !Light.near(player, fly.x, fly.y, fly.z, RANGE + 8)) flies.remove(i);
		}
	}

	/** One random place: grass under the open sky or a crown, sooner with water, a tree or flowers close by. */
	private void look(ClientLevel level, Vec3 player, RandomSource random) {
		int x = Mth.floor(player.x) + random.nextInt(2 * RANGE + 1) - RANGE, z = Mth.floor(player.z) + random.nextInt(2 * RANGE + 1) - RANGE;
		int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
		if (Math.abs(y - player.y) > 10 || Light.near(player, x + 0.5, player.y, z + 0.5, 6)) return;
		BlockState ground = level.getBlockState(pos.set(x, y - 1, z));
		if (!ground.is(Blocks.GRASS_BLOCK) && !ground.is(Blocks.MOSS_BLOCK) && !ground.is(Blocks.PODZOL) && !ground.is(Blocks.MUD)) return;
		var biome = level.getBiome(pos).value();
		if (biome.getBaseTemperature() < 0.5f || biome.getBaseTemperature() > 1.2f || !biome.hasPrecipitation()) return;
		boolean pleasant = random.nextInt(6) == 0;
		for (int i = 0; i < 4 && !pleasant; i++) {
			BlockState near = level.getBlockState(pos.set(x + random.nextInt(9) - 4, y + random.nextInt(6) - 1, z + random.nextInt(9) - 4));
			pleasant = near.is(BlockTags.LEAVES) || near.is(BlockTags.LOGS) || near.is(BlockTags.FLOWERS) || near.is(Blocks.TALL_GRASS) || near.getFluidState().is(FluidTags.WATER);
		}
		if (!pleasant) return;

		Firefly fly = new Firefly();
		fly.ground = y;
		fly.height = 0.45f + random.nextFloat() * 1.1f;
		fly.x = fly.ox = x + random.nextFloat();
		fly.y = fly.oy = y + fly.height;
		fly.z = fly.oz = z + random.nextFloat();
		fly.heading = random.nextFloat() * Mth.TWO_PI;
		fly.speed = 0.014f + random.nextFloat() * 0.014f;
		fly.period = 55 + random.nextInt(45);
		fly.phase = random.nextFloat() * Mth.TWO_PI;
		fly.life = 300 + random.nextInt(400);
		flies.add(fly);
	}

	private void fly(ClientLevel level, Vec3 player, RandomSource random, Firefly fly) {
		fly.ox = fly.x;
		fly.oy = fly.y;
		fly.oz = fly.z;
		fly.oshown = fly.shown;
		fly.life--;
		fly.turning = fly.turning * 0.96f + (random.nextFloat() - 0.5f) * 0.012f;
		fly.heading += fly.turning;
		fly.phase += Mth.TWO_PI / fly.period;
		fly.x += Mth.cos(fly.heading) * fly.speed;
		fly.z += Mth.sin(fly.heading) * fly.speed;
		fly.y += (fly.ground + fly.height + 0.25f * Mth.sin(fly.phase * 0.37f) - fly.y) * 0.04;
		if (fly.life % 10 == 0) {
			pos.set(fly.x, fly.y, fly.z);
			int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ());
			// it follows a slope, and doesn't climb a wall
			if (Math.abs(ground - fly.ground) <= 2) fly.ground = ground;
			else fly.life = 0;
			if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) fly.life = 0;
		}
		if (night < 0.4f || Light.near(player, fly.x, fly.y - 1, fly.z, 3.5)) fly.life = 0;
		fly.shown = Mth.clamp(fly.shown + (fly.life > 0 ? 1f / FADE : -2f / FADE), 0, 1);
	}

	public void draw(Glow glow, float partial) {
		for (Firefly fly : flies) {
			double x = Mth.lerp(partial, fly.ox, fly.x), y = Mth.lerp(partial, fly.oy, fly.y), z = Mth.lerp(partial, fly.oz, fly.z);
			float pulse = 0.5f + 0.5f * Mth.sin(fly.phase + partial * Mth.TWO_PI / fly.period);
			float shine = Mth.lerp(partial, fly.oshown, fly.shown) * (0.1f + 0.9f * pulse * pulse) * Light.near(glow.distance(x, y, z));
			if (shine <= 0.01f) continue;
			glow.light(x, y, z, 0.36f, false, Glow.tint(HALO, 0.38f * shine, 0));
			glow.light(x, y, z, 0.075f, false, Glow.tint(CORE, 0.95f * shine, 0.6f));
		}
	}
}
