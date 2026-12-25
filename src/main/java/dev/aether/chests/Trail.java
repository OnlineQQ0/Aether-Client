package dev.aether.chests;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The way to a thing that was picked in the search: its nearest places are marked for a minute. */
public final class Trail {
	public static final int MOST = 12;
	private static final int TICKS = 60 * 20, FADE = 10, LOOK_EVERY = 10;

	public static final class Mark {
		private final Place place;
		private final int count;
		/** The block's own outline, both halves of a double chest in one, from the first block's corner. */
		private VoxelShape shape;
		private int metres = -1;
		private String label;

		private Mark(Place place, int count) {
			this.place = place;
			this.count = count;
		}

		public BlockPos corner() {
			return place.blocks.getFirst();
		}

		public VoxelShape shape() {
			return shape;
		}

		public String label() {
			return label;
		}

		/** Above the middle of it, where the label goes. */
		public Vec3 top() {
			return place.middle().add(0, 0.75, 0);
		}

		private void look(ClientLevel level) {
			VoxelShape standing = Shapes.empty(), whole = Shapes.empty();
			for (BlockPos pos : place.blocks) {
				BlockState state = level.getBlockState(pos);
				BlockPos from = pos.subtract(corner());
				boolean there = ContainerKind.of(state) == place.kind;
				if (there) standing = Shapes.or(standing, state.getShape(level, pos).move(from.getX(), from.getY(), from.getZ()));
				whole = Shapes.or(whole, Shapes.block().move(from.getX(), from.getY(), from.getZ()));
			}
			// too far away to be loaded, or not shown by the server from here
			shape = standing.isEmpty() ? whole : standing;
		}

		private void measure(Vec3 player) {
			int now = (int) Math.round(Math.sqrt(place.middle().distanceToSqr(player)));
			if (now == metres) return;
			metres = now;
			label = "×" + count + " · " + Find.metres(now);
		}
	}

	private final Find find;
	/** The nearest first. */
	private final List<Mark> marks = new ArrayList<>();
	private int left = TICKS;
	/** The last marked place was opened. */
	private boolean followed;

	public Trail(Find find, ClientLevel level, Vec3 player) {
		this.find = find;
		mark(level, player);
	}

	/** Chooses the places again, in another dimension of the same world. */
	public void mark(ClientLevel level, Vec3 player) {
		marks.clear();
		for (Map.Entry<Place, Integer> place : find.nearest(Place.dimension(level), player, MOST)) marks.add(new Mark(place.getKey(), place.getValue()));
		for (Mark mark : marks) {
			mark.look(level);
			mark.measure(player);
		}
	}

	public List<Mark> marks() {
		return marks;
	}

	/** The thing itself or a box with it. */
	public boolean leadsTo(ItemStack stack) {
		return Stacks.has(stack, find.stack);
	}

	/** From 1 to 0 at the end. */
	public float strength() {
		return Mth.clamp(left / (float) FADE, 0, 1);
	}

	public boolean isOver() {
		return left <= 0 || followed;
	}

	/** One of the places was opened. */
	public void visit(List<BlockPos> blocks) {
		boolean removed = marks.removeIf(mark -> mark.place.blocks.stream().anyMatch(blocks::contains));
		followed |= removed && marks.isEmpty();
	}

	public void tick(ClientLevel level, Vec3 player, WorldMemory memory) {
		left--;
		if (left % LOOK_EVERY == 0) {
			marks.removeIf(mark -> {
				if (!mark.place.isGone(level, player)) return false;
				memory.forget(mark.place);
				return true;
			});
			for (Mark mark : marks) mark.look(level);
		}
		for (Mark mark : marks) mark.measure(player);
	}
}
