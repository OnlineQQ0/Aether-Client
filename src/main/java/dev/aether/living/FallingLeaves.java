package dev.aether.living;

import dev.aether.util.Glow;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TintedParticleLeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;

/**
 * A leaf now and then that rocks down from a crown and lies on the ground for a while. The game drops leaves too, but it
 * finds a single tree only a few times a minute, and its leaves are gone where they land.
 */
public final class FallingLeaves {
	private static final int MOST = 12, RANGE = 18, FADE = 20;
	/** The game gives azaleas this colour without asking the biome. */
	private static final int AZALEA = 0x70922D;

	private static final class Leaf {
		double x, y, z, ox, oy, oz;
		float along, turn, phase, lean, olean, size, light;
		int color, shape, age, lies = -1;
	}

	private final List<Leaf> leaves = new ArrayList<>();
	private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
	private int wait;

	public void clear() {
		leaves.clear();
	}

	public boolean isEmpty() {
		return leaves.isEmpty();
	}

	public void tick(ClientLevel level, Vec3 player, RandomSource random) {
		if (--wait <= 0 && leaves.size() < MOST) for (int i = 0; i < 3 && wait <= 0; i++) look(level, player, random);
		for (int i = leaves.size() - 1; i >= 0; i--) {
			Leaf leaf = leaves.get(i);
			fall(level, leaf);
			if (leaf.lies == 0 || leaf.age > 600 || !Light.near(player, leaf.x, leaf.y, leaf.z, RANGE + 14)) leaves.remove(i);
		}
	}

	/** One random column: the height maps tell whether there is a crown over it before a single block is asked for. */
	private void look(ClientLevel level, Vec3 player, RandomSource random) {
		int x = Mth.floor(player.x) + random.nextInt(2 * RANGE + 1) - RANGE, z = Mth.floor(player.z) + random.nextInt(2 * RANGE + 1) - RANGE;
		int crown = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
		if (crown - ground < 3 || Math.abs(ground - player.y) > 16) return;
		int y = ground + 1;
		BlockState state = level.getBlockState(pos.set(x, y, z));
		for (int up = 0; up < 8 && state.isAir(); up++) state = level.getBlockState(pos.setY(++y));
		int color;
		if (state.getBlock() instanceof TintedParticleLeavesBlock) color = level.getClientLeafTintColor(pos);
		else if (state.is(Blocks.AZALEA_LEAVES) || state.is(Blocks.FLOWERING_AZALEA_LEAVES)) color = AZALEA;
		else return;
		if (y - ground < 2) return;

		wait = 25 + random.nextInt(45);
		Leaf leaf = new Leaf();
		leaf.x = leaf.ox = x + 0.15 + random.nextFloat() * 0.7;
		leaf.y = leaf.oy = y - 0.05;
		leaf.z = leaf.oz = z + 0.15 + random.nextFloat() * 0.7;
		leaf.along = random.nextFloat() * Mth.TWO_PI;
		leaf.turn = (random.nextFloat() - 0.5f) * 0.05f;
		leaf.phase = random.nextFloat() * Mth.TWO_PI;
		leaf.size = 0.075f + random.nextFloat() * 0.035f;
		leaf.shape = random.nextInt(2);
		leaf.color = Light.shade(color, 0.85f + random.nextFloat() * 0.15f);
		leaf.light = Light.at(level, pos.setY(y - 1));
		leaves.add(leaf);
	}

	private void fall(ClientLevel level, Leaf leaf) {
		leaf.ox = leaf.x;
		leaf.oy = leaf.y;
		leaf.oz = leaf.z;
		leaf.olean = leaf.lean;
		leaf.age++;
		if (leaf.lies >= 0) {
			leaf.lies--;
			leaf.lean *= 0.5f;
			return;
		}
		// like a pendulum: fast and sinking in the middle of a swing, almost standing still at its ends
		leaf.phase += 0.13f;
		leaf.along += leaf.turn;
		float swing = Mth.cos(leaf.phase);
		leaf.lean = 0.85f * Mth.sin(leaf.phase);
		leaf.x += Mth.cos(leaf.along) * swing * 0.055 + 0.006;
		leaf.z += Mth.sin(leaf.along) * swing * 0.055 + 0.003;
		leaf.y -= 0.022 + 0.04 * swing * swing;
		pos.set(leaf.x, leaf.y, leaf.z);
		if (leaf.age % 5 == 0) leaf.light = Light.at(level, pos);
		BlockState state = level.getBlockState(pos);
		if (state.isAir()) return;
		double top = state.getFluidState().getHeight(level, pos);
		VoxelShape shape = state.getCollisionShape(level, pos);
		if (!shape.isEmpty()) top = Math.max(top, shape.max(Direction.Axis.Y));
		if (top == 0 || leaf.y > pos.getY() + top) return;
		// against a wall it just goes out
		boolean landed = leaf.oy >= pos.getY() + top - 0.1;
		if (landed) leaf.y = pos.getY() + top + 0.015;
		leaf.lies = landed ? 90 : FADE;
	}

	public void draw(Glow glow, float partial) {
		for (Leaf leaf : leaves) {
			double x = Mth.lerp(partial, leaf.ox, leaf.x), y = Mth.lerp(partial, leaf.oy, leaf.y), z = Mth.lerp(partial, leaf.oz, leaf.z);
			float shown = Math.min(1, (leaf.age + partial) / 8) * Light.near(glow.distance(x, y, z));
			if (leaf.lies >= 0) shown *= Mth.clamp((leaf.lies - partial) / FADE, 0, 1);
			if (shown <= 0.01f) continue;
			float lean = Mth.lerp(partial, leaf.olean, leaf.lean), cos = Mth.cos(leaf.along), sin = Mth.sin(leaf.along);
			float flat = Mth.cos(lean) * leaf.size, up = Mth.sin(lean) * leaf.size;
			// lit a little more when it shows its flat side to the sky
			int color = Glow.tint(Light.shade(leaf.color, leaf.light * (0.82f + 0.18f * Mth.cos(lean))), shown, 1);
			glow.leaf(x, y, z, cos * flat, up, sin * flat, -sin * leaf.size, 0, cos * leaf.size, leaf.shape, color);
		}
	}
}
