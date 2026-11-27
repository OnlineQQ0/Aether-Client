package dev.aether.arena;

import dev.aether.arena.ArenaSettings.MapKind;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The arena itself: a square floor walled in at the world origin, rebuilt from scratch every round so blocks placed
 * or blown up in the last fight are gone. Above the walls an invisible barrier keeps wind charges and pearls inside.
 */
final class ArenaMaps {
	/** Half the inner width: the floor runs from -RADIUS to RADIUS. */
	static final int RADIUS = 14;
	private static final int WALL = 3, CEILING = 26;
	// no neighbour or shape updates: the arena is rebuilt whole, block by block
	private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

	private ArenaMaps() {
	}

	static AABB bounds(int floorY) {
		return new AABB(-RADIUS - 1, floorY, -RADIUS - 1, RADIUS + 2, floorY + CEILING + 1, RADIUS + 2);
	}

	static Vec3 playerSpawn(int floorY) {
		return new Vec3(0.5, floorY + 1, -RADIUS + 3.5);
	}

	/** Bots line up across the far side, facing the player. */
	static Vec3 botSpawn(int floorY, int slot) {
		int[] xs = {0, -4, 4, -8};
		return new Vec3(xs[slot % xs.length] + 0.5, floorY + 1, RADIUS - 3.5);
	}

	static void build(ServerLevel level, MapKind map, int floorY) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int x = -RADIUS - 1; x <= RADIUS + 1; x++) {
			for (int z = -RADIUS - 1; z <= RADIUS + 1; z++) {
				boolean wall = Math.abs(x) == RADIUS + 1 || Math.abs(z) == RADIUS + 1;
				set(level, pos.set(x, floorY - 1, z), Blocks.BEDROCK.defaultBlockState());
				set(level, pos.set(x, floorY, z), wall ? wallBase(map) : floor(map, x, z));
				for (int y = 1; y <= CEILING; y++) {
					BlockState state = wall ? (y <= WALL ? wallBlock(map, y) : Blocks.BARRIER.defaultBlockState()) : feature(map, x, y, z);
					set(level, pos.set(x, floorY + y, z), state);
				}
			}
		}
	}

	private static void set(ServerLevel level, BlockPos pos, BlockState state) {
		if (level.getBlockState(pos) != state) level.setBlock(pos, state, FLAGS);
	}

	private static BlockState floor(MapKind map, int x, int z) {
		boolean edge = Math.abs(x) == RADIUS || Math.abs(z) == RADIUS;
		boolean middle = Math.abs(x) <= 1 && Math.abs(z) <= 1;
		return switch (map) {
			case OBSIDIAN -> (edge ? Blocks.CRYING_OBSIDIAN : Blocks.OBSIDIAN).defaultBlockState();
			case FLAT, PILLARS, TERRACES -> {
				if (edge) yield Blocks.POLISHED_BLACKSTONE.defaultBlockState();
				if (middle && map == MapKind.FLAT) yield Blocks.AMETHYST_BLOCK.defaultBlockState();
				yield ((x + z & 3) == 0 ? Blocks.DEEPSLATE_TILES : Blocks.POLISHED_DEEPSLATE).defaultBlockState();
			}
		};
	}

	private static BlockState wallBase(MapKind map) {
		return (map == MapKind.OBSIDIAN ? Blocks.CRYING_OBSIDIAN : Blocks.POLISHED_BLACKSTONE_BRICKS).defaultBlockState();
	}

	private static BlockState wallBlock(MapKind map, int y) {
		// crystals blow glass away, so the crystal map is walled in obsidian
		if (map == MapKind.OBSIDIAN) return (y == WALL ? Blocks.CRYING_OBSIDIAN : Blocks.OBSIDIAN).defaultBlockState();
		return (y == 1 ? Blocks.POLISHED_BLACKSTONE_BRICKS : Blocks.PURPLE_STAINED_GLASS).defaultBlockState();
	}

	private static BlockState feature(MapKind map, int x, int y, int z) {
		return switch (map) {
			case PILLARS -> pillar(x, y, z);
			case TERRACES -> terrace(x, y, z);
			case FLAT, OBSIDIAN -> Blocks.AIR.defaultBlockState();
		};
	}

	/** Four 2×2 columns to break line of sight, and a low one in the middle. */
	private static BlockState pillar(int x, int y, int z) {
		int ax = Math.abs(x), az = Math.abs(z);
		boolean corner = (ax == 6 || ax == 7) && (az == 6 || az == 7);
		boolean centre = ax <= 1 && az <= 1;
		if (corner && y <= 4) return (y == 4 ? Blocks.AMETHYST_BLOCK : Blocks.POLISHED_BLACKSTONE_BRICKS).defaultBlockState();
		if (centre && y == 1) return Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
		return Blocks.AIR.defaultBlockState();
	}

	/** A stepped mound in the middle, three levels high: height to fall from with a mace. */
	private static BlockState terrace(int x, int y, int z) {
		int ring = Math.max(Math.abs(x), Math.abs(z));
		int height = ring <= 1 ? 3 : ring <= 3 ? 2 : ring <= 5 ? 1 : 0;
		if (y > height) return Blocks.AIR.defaultBlockState();
		return (y == height ? Blocks.POLISHED_DEEPSLATE : Blocks.DEEPSLATE_TILES).defaultBlockState();
	}
}
