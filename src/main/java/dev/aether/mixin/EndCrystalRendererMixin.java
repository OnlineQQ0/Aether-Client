package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.aether.module.ModuleManager;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EndCrystalRenderer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EndCrystalRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * End Crystals: colour, size and bobbing. The size grows from the entity's own place, the middle of the block's top.
 * Applied late: Entity Texture Features puts a texture of its own in the same place, and the last one counts.
 */
@Mixin(value = EndCrystalRenderer.class, priority = 1500)
public abstract class EndCrystalRendererMixin extends EntityRenderer<EndCrystal, EndCrystalRenderState> {
	private EndCrystalRendererMixin(EntityRendererProvider.Context context) {
		super(context);
	}

	@Inject(method = "submit(Lnet/minecraft/client/renderer/entity/state/EndCrystalRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V",
		at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V", shift = At.Shift.AFTER))
	private void aether$size(EndCrystalRenderState state, PoseStack pose, SubmitNodeCollector nodes, CameraRenderState camera, CallbackInfo ci) {
		float size = ModuleManager.CRYSTALS.size();
		if (size != 1) pose.scale(size, size, size);
	}

	@ModifyArg(method = "submit(Lnet/minecraft/client/renderer/entity/state/EndCrystalRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IIILnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V"))
	private RenderType aether$color(RenderType vanilla) {
		return ModuleManager.CRYSTALS.renderType(vanilla);
	}

	@ModifyExpressionValue(method = "submit(Lnet/minecraft/client/renderer/entity/state/EndCrystalRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/EndCrystalRenderer;getY(F)F"))
	private float aether$beam(float height) {
		return ModuleManager.CRYSTALS.beam(height);
	}

	@ModifyReturnValue(method = "getY", at = @At("RETURN"))
	private static float aether$bob(float height) {
		return ModuleManager.CRYSTALS.height(height);
	}

	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/boss/enderdragon/EndCrystal;Lnet/minecraft/client/renderer/entity/state/EndCrystalRenderState;F)V", at = @At("HEAD"))
	private void aether$shadow(EndCrystal crystal, EndCrystalRenderState state, float partial, CallbackInfo ci) {
		shadowRadius = 0.5f * ModuleManager.CRYSTALS.size();
	}

	/** A larger crystal reaches out of its box: with only the box out of sight it would vanish while its top is still in view. */
	@ModifyReturnValue(method = "shouldRender(Lnet/minecraft/world/entity/boss/enderdragon/EndCrystal;Lnet/minecraft/client/renderer/culling/Frustum;DDD)Z", at = @At("RETURN"))
	private boolean aether$inSight(boolean seen, EndCrystal crystal, Frustum frustum, double x, double y, double z) {
		if (seen || ModuleManager.CRYSTALS.size() <= 1) return seen;
		return crystal.shouldRender(x, y, z) && frustum.isVisible(getBoundingBoxForCulling(crystal).inflate(0.8).expandTowards(0, 1, 0));
	}
}
