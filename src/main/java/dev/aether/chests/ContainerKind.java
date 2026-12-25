package dev.aether.chests;

import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

import java.util.Locale;

/** The blocks whose contents are remembered. A trapped or copper chest is a chest here, a dropper is a dispenser. */
public enum ContainerKind {
	CHEST, BARREL, SHULKER_BOX, HOPPER, DISPENSER, ENDER_CHEST;

	final String id = name().toLowerCase(Locale.ROOT);

	/** Null for any other block. */
	public static ContainerKind of(BlockState state) {
		return switch (state.getBlock()) {
			case ChestBlock chest -> CHEST;
			case BarrelBlock barrel -> BARREL;
			case ShulkerBoxBlock box -> SHULKER_BOX;
			case HopperBlock hopper -> HOPPER;
			case DispenserBlock dispenser -> DISPENSER;
			case EnderChestBlock ender -> ENDER_CHEST;
			default -> null;
		};
	}

	static boolean isDouble(BlockState state) {
		return state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE;
	}

	/** Whether a menu with so many slots of its own can belong to this block. */
	boolean fits(BlockState state, int slots) {
		return switch (this) {
			case CHEST -> slots == (isDouble(state) ? 54 : 27);
			case BARREL, SHULKER_BOX -> slots == 27;
			case HOPPER -> slots == 5;
			case DISPENSER -> slots == 9;
			// some servers give everyone six rows
			case ENDER_CHEST -> slots == 27 || slots == 54;
		};
	}
}
