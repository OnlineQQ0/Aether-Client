package dev.aether.mixin;

import dev.aether.modules.Nature;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.world.level.FoliageColor;
import net.minecraft.world.level.block.Blocks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Water and Foliage: spruce and birch leaves have one colour in every biome, so they never ask for the biome's. */
@Mixin(BlockColors.class)
public abstract class BlockColorsMixin {
	@Inject(method = "createDefault", at = @At("RETURN"))
	private static void aether$foliage(CallbackInfoReturnable<BlockColors> cir) {
		BlockColors colors = cir.getReturnValue();
		colors.register((state, level, pos, layer) -> Nature.foliage(FoliageColor.FOLIAGE_EVERGREEN), Blocks.SPRUCE_LEAVES);
		colors.register((state, level, pos, layer) -> Nature.foliage(FoliageColor.FOLIAGE_BIRCH), Blocks.BIRCH_LEAVES);
	}
}
