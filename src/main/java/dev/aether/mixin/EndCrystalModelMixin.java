package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.object.crystal.EndCrystalModel;
import net.minecraft.client.renderer.entity.state.EndCrystalRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** End Crystals: how fast they spin, and the base under them. */
@Mixin(EndCrystalModel.class)
public abstract class EndCrystalModelMixin {
	@Shadow
	@Final
	public ModelPart base;

	@ModifyConstant(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/EndCrystalRenderState;)V", constant = @Constant(floatValue = 3.0F))
	private float aether$spin(float degreesPerTick) {
		return degreesPerTick * ModuleManager.CRYSTALS.spin();
	}

	/** The stone base belongs to the block below: it keeps its size and place while the crystal over it changes. */
	@Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/EndCrystalRenderState;)V", at = @At("TAIL"))
	private void aether$base(EndCrystalRenderState state, CallbackInfo ci) {
		float size = ModuleManager.CRYSTALS.size();
		if (size == 1 || !base.visible) return;
		base.xScale = base.yScale = base.zScale = 1 / size;
		base.y = 8 * (size - 1) / size;
	}
}
