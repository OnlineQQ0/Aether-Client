package dev.aether.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.aether.module.ModuleManager;
import dev.aether.util.FlexCape;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.CapeLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.resources.model.EquipmentClientInfo;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Cosmetics: the cape drawn as bending cloth instead of one flat board. */
@Mixin(CapeLayer.class)
public abstract class CapeLayerMixin {
	@Shadow
	private boolean hasLayer(ItemStack stack, EquipmentClientInfo.LayerType type) {
		throw new AssertionError();
	}

	@Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/AvatarRenderState;FF)V",
			at = @At("HEAD"), cancellable = true)
	private void aether$flexible(PoseStack pose, SubmitNodeCollector collector, int light, AvatarRenderState s, float yaw, float pitch, CallbackInfo ci) {
		if (ModuleManager.COSMETICS == null || !ModuleManager.COSMETICS.flexible()) return;
		ci.cancel();
		if (s.isInvisible || !s.showCape || s.skin.cape() == null || hasLayer(s.chestEquipment, EquipmentClientInfo.LayerType.WINGS)) return;
		pose.pushPose();
		boolean chest = hasLayer(s.chestEquipment, EquipmentClientInfo.LayerType.HUMANOID);
		if (chest) pose.translate(0.0F, -0.053125F, 0.06875F);
		// where the game hangs its cape: on the body, two pixels behind it, with the same side lean
		@SuppressWarnings("unchecked")
		PlayerModel model = ((RenderLayer<AvatarRenderState, PlayerModel>) (Object) this).getParentModel();
		model.body.translateAndRotate(pose);
		pose.translate(0, 0, 2 / 16f);
		// leggings stick out half a pixel past the body: without a chestplate the cloth is moved just that far, so it
		// hangs over them; a chestplate already moves it further, and more would open a gap at the back
		if (!chest && !s.legsEquipment.isEmpty()) pose.translate(0, 0, 0.6f / 16f);
		FlexCape.Shape living = ModuleManager.COSMETICS.living(s);
		if (living == null) {
			pose.mulPose(Axis.ZP.rotationDegrees(s.capeLean2 / 2f));
			pose.mulPose(Axis.YP.rotationDegrees(180f - s.capeLean2 / 2f));
			pose.mulPose(Axis.YP.rotationDegrees(180f));
		} else {
			// it knows where the back is and lies against it with its lining, a pixel in front of the middle line
			pose.translate(0, 0, 1 / 16f);
		}
		FlexCape.Shape shape = living == null ? FlexCape.formula(s, ModuleManager.COSMETICS.wave()) : living;
		collector.submitCustomGeometry(pose, RenderTypes.entitySolid(s.skin.cape().texturePath()), (p, vc) -> FlexCape.draw(p, vc, light, shape));
		pose.popPose();
	}
}
