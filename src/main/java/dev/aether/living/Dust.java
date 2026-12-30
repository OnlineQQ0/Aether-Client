package dev.aether.living;

import dev.aether.ui.Draw;
import dev.aether.util.Glow;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Small clouds of the ground's colour where somebody lands after a fall and, much fainter, behind the feet of a sprinter. */
public final class Dust {
	private static final int MOST = 40, RANGE = 24;
	/** A jump is no fall. */
	private static final float FALL = 1.9f;
	private static final int EARTH = 0xB4A284, PALE = 0xD8D4CC;

	private static final class Cloud {
		double x, y, z, ox, oy, oz;
		float vx, vy, vz, size, alpha;
		int age, life, color;
	}

	private final List<Cloud> clouds = new ArrayList<>();
	/** Those in the air nearby: how high they were at most and a tick ago, two floats. Made anew every tick, so nobody is kept. */
	private Int2LongOpenHashMap aloft = new Int2LongOpenHashMap(), stillAloft = new Int2LongOpenHashMap();
	private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
	private int ticks;

	public void clear() {
		clouds.clear();
		aloft.clear();
	}

	public boolean isEmpty() {
		return clouds.isEmpty();
	}

	public void tick(ClientLevel level, Vec3 player, RandomSource random) {
		ticks++;
		for (int i = clouds.size() - 1; i >= 0; i--) if (!drift(clouds.get(i))) clouds.remove(i);
		stillAloft.clear();
		for (Entity entity : level.entitiesForRendering()) {
			if (entity instanceof LivingEntity walker && Light.near(player, walker.getX(), walker.getY(), walker.getZ(), RANGE)) watch(level, player, random, walker);
		}
		Int2LongOpenHashMap last = aloft;
		aloft = stillAloft;
		stillAloft = last;
	}

	private void watch(ClientLevel level, Vec3 player, RandomSource random, LivingEntity walker) {
		if (!leavesTraces(walker, player)) return;
		int id = walker.getId();
		float y = (float) walker.getY();
		boolean falling = aloft.containsKey(id);
		long heights = aloft.get(id);
		float top = falling ? Float.intBitsToFloat((int) (heights >> 32)) : y;
		// a leap of many blocks in one tick is a teleport and not a fall
		if (falling && Math.abs(y - Float.intBitsToFloat((int) heights)) > 5) top = y;
		// others glide after the server for a few ticks: told to be on the ground, they are still seen above it
		if (!walker.onGround() || falling && level.getBlockState(walker.getOnPos()).isAir()) {
			boolean flying = walker instanceof Player p && p.getAbilities().flying;
			stillAloft.put(id, (long) Float.floatToRawIntBits(flying ? y : Math.max(top, y)) << 32 | Float.floatToRawIntBits(y) & 0xFFFFFFFFL);
			return;
		}
		float fallen = top - y;
		if (fallen > FALL) land(level, random, walker, Math.min(1, (fallen - FALL) / 8));
		else if (walker instanceof Player && walker.isSprinting() && (ticks + id) % 5 == 0) step(level, random, walker);
	}

	/** Whoever can't be seen, or doesn't want to be, isn't given away. */
	private static boolean leavesTraces(LivingEntity walker, Vec3 player) {
		return !walker.isInvisible() && !walker.isSpectator() && !walker.isShiftKeyDown() && !walker.isCrouching() && !walker.isPassenger() && !walker.isInWater()
			&& !walker.isFallFlying() && !(walker instanceof ArmorStand) && walker.shouldRender(player.x, player.y, player.z);
	}

	private void land(ClientLevel level, RandomSource random, LivingEntity walker, float hard) {
		int color = ground(level, walker, false);
		if (color < 0) return;
		int count = 5 + Math.round(hard * 3);
		float from = random.nextFloat() * Mth.TWO_PI, wide = walker.getBbWidth() / 2;
		for (int i = 0; i < count; i++) {
			float way = from + i * Mth.TWO_PI / count + (random.nextFloat() - 0.5f) * 0.4f, speed = 0.05f + 0.05f * hard + random.nextFloat() * 0.02f;
			Cloud cloud = cloud(walker.getX() + Mth.cos(way) * wide * 0.7, walker.getY() + 0.08, walker.getZ() + Mth.sin(way) * wide * 0.7, color);
			if (cloud == null) return;
			cloud.vx = Mth.cos(way) * speed;
			cloud.vz = Mth.sin(way) * speed;
			cloud.vy = 0.012f + 0.012f * random.nextFloat();
			cloud.size = 0.2f + 0.1f * hard + 0.05f * random.nextFloat();
			cloud.alpha = 0.42f + 0.18f * hard;
			cloud.life = 11 + random.nextInt(5);
		}
	}

	private void step(ClientLevel level, RandomSource random, LivingEntity walker) {
		double dx = walker.getX() - walker.xo, dz = walker.getZ() - walker.zo;
		if (dx * dx + dz * dz < 0.02 || level.isRainingAt(walker.blockPosition())) return;
		int color = ground(level, walker, true);
		if (color < 0) return;
		Cloud cloud = cloud(walker.getX() - dx + (random.nextFloat() - 0.5) * 0.3, walker.getY() + 0.06, walker.getZ() - dz + (random.nextFloat() - 0.5) * 0.3, color);
		if (cloud == null) return;
		cloud.vx = (float) dx * 0.12f;
		cloud.vz = (float) dz * 0.12f;
		cloud.vy = 0.014f;
		cloud.size = 0.27f + 0.07f * random.nextFloat();
		cloud.alpha = 0.6f;
		cloud.life = 12 + random.nextInt(5);
	}

	private Cloud cloud(double x, double y, double z, int color) {
		if (clouds.size() >= MOST) return null;
		Cloud cloud = new Cloud();
		cloud.x = cloud.ox = x;
		cloud.y = cloud.oy = y;
		cloud.z = cloud.oz = z;
		cloud.color = color;
		clouds.add(cloud);
		return cloud;
	}

	/** The colour of the dust there in the light there, or -1 where nothing is raised: only loose ground under a step. */
	private int ground(ClientLevel level, LivingEntity walker, boolean loose) {
		pos.set(walker.getOnPos());
		BlockState state = level.getBlockState(pos);
		if (state.getRenderShape() == RenderShape.INVISIBLE || !state.getFluidState().isEmpty()) return -1;
		boolean earth = state.is(BlockTags.DIRT) || state.is(Blocks.DIRT_PATH) || state.is(Blocks.FARMLAND);
		if (loose && !earth && !state.is(BlockTags.SAND) && !state.is(Blocks.GRAVEL) && !state.is(BlockTags.SNOW)) return -1;
		int map = state.getMapColor(level, pos).col;
		// paler than the ground, or darker where the ground is pale itself: on sand it couldn't be seen otherwise
		boolean pale = (map >> 8 & 255) > 190;
		int rgb = earth ? EARTH : pale ? Light.shade(map, 0.6f) : Draw.mix(map | 0xFF000000, PALE | 0xFF000000, 0.45f) & 0xFFFFFF;
		return Light.shade(rgb, Light.at(level, pos.set(walker.getX(), walker.getY() + 0.5, walker.getZ())));
	}

	private static boolean drift(Cloud cloud) {
		cloud.ox = cloud.x;
		cloud.oy = cloud.y;
		cloud.oz = cloud.z;
		cloud.x += cloud.vx;
		cloud.y += cloud.vy;
		cloud.z += cloud.vz;
		cloud.vx *= 0.8f;
		cloud.vz *= 0.8f;
		cloud.vy *= 0.9f;
		return ++cloud.age < cloud.life;
	}

	public void draw(Glow glow, float partial) {
		for (Cloud cloud : clouds) {
			double x = Mth.lerp(partial, cloud.ox, cloud.x), y = Mth.lerp(partial, cloud.oy, cloud.y), z = Mth.lerp(partial, cloud.oz, cloud.z);
			float gone = Math.min(1, (cloud.age + partial) / cloud.life), left = 1 - gone;
			float alpha = cloud.alpha * left * left * (3 - 2 * left) * Math.min(1, gone * 8) * Light.near(glow.distance(x, y, z));
			if (alpha <= 0.005f) continue;
			float size = cloud.size * (0.7f + 1.1f * (1 - left * left));
			// the ground would cut off the lower half of a cloud that faces the camera
			glow.light(x, y + size * 0.35, z, size, false, Glow.tint(cloud.color, alpha, 1));
		}
	}
}
