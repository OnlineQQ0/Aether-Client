package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.aether.module.ModuleManager;
import dev.aether.util.LootScale;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.client.renderer.entity.state.ItemClusterRenderState;
import net.minecraft.client.renderer.entity.state.ItemEntityRenderState;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import org.joml.Quaternionfc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Loot Highlight: chosen dropped items are drawn larger.
 * Item Physics: dropped items lie flat where they landed and tumble while they fall, instead of hovering and spinning.
 */
@Mixin(ItemEntityRenderer.class)
public abstract class ItemEntityRendererMixin {
	private static final String SUBMIT = "submit(Lnet/minecraft/client/renderer/entity/state/ItemEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V";

	/** Flat pictures (most items) lie down; things with real depth (blocks, 3D models) stay upright. */
	private static boolean aether$flat(AABB box) {
		// thin compared with its face counts as flat too: the pack's 3D swords are a few pixels thick
		return box.getZsize() <= 0.0625f || box.getZsize() < 0.3 * Math.max(box.getXsize(), box.getYsize());
	}

	/** Ticks an item takes to settle onto the ground after touching it. */
	private static final float SETTLE = 7;
	/** When each falling item touched the ground: -1 while it is still in the air. Items first seen lying aren't here. */
	private static final java.util.Map<ItemEntity, Float> LANDINGS = new java.util.WeakHashMap<>();

	/** 0 at the touch, 1 once the item has settled; eased so it slows into place. */
	private static float aether$settled(ItemEntityRenderState state) {
		float landed = ((LootScale) state).aether$landedAt();
		if (Float.isNaN(landed)) return 1;
		float t = Math.min(1, Math.max(0, (state.ageInTicks - landed) / SETTLE)), inv = 1 - t;
		return 1 - inv * inv * inv;
	}

	/** How far a falling item has turned over at an age. */
	private static float aether$tumble(float age, boolean flat, float facing) {
		return ModuleManager.ITEM_PHYSICS.tumbles() ? age * (flat ? 0.45f : 0.25f) + facing : 0;
	}

	/** Turns the item over. A thing with depth turns around its middle, or a block would swing into the ground. */
	private static void aether$turnOver(PoseStack pose, AABB box, boolean flat, float angle) {
		float middle = flat ? 0 : (float) (box.minY + box.maxY) / 2;
		pose.translate(0, middle, 0);
		pose.mulPose(Axis.XP.rotation(angle));
		pose.translate(0, -middle, 0);
	}

	private static boolean aether$physics() {
		return ModuleManager.ITEM_PHYSICS != null && ModuleManager.ITEM_PHYSICS.isEnabled();
	}

	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/client/renderer/entity/state/ItemEntityRenderState;F)V", at = @At("TAIL"))
	private void aether$lootScale(ItemEntity entity, ItemEntityRenderState state, float partial, CallbackInfo ci) {
		LootScale extra = (LootScale) state;
		extra.aether$lootScale(ModuleManager.LOOT_HIGHLIGHT == null ? 1 : ModuleManager.LOOT_HIGHLIGHT.scaleFor(entity.getItem()));
		// in water an item keeps floating: it only rests on solid ground
		boolean resting = entity.onGround() && !entity.isInWater();
		extra.aether$pose(resting, (entity.getId() * 2654435761L >>> 8 & 0xFFFF) / 65535f * (float) (Math.PI * 2));
		if (!resting) {
			LANDINGS.put(entity, -1f);
			extra.aether$landedAt(Float.NaN);
		} else {
			Float landed = LANDINGS.get(entity);
			if (landed != null && landed < 0) LANDINGS.put(entity, landed = state.ageInTicks);
			extra.aether$landedAt(landed == null ? Float.NaN : landed);
		}
	}

	/** Where the item sits: no hovering and bobbing with Item Physics. */
	@WrapOperation(method = SUBMIT, at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V"))
	private void aether$place(PoseStack pose, float x, float y, float z, Operation<Void> original, @Local(argsOnly = true) ItemEntityRenderState state, @Local AABB box) {
		if (!aether$physics()) {
			original.call(pose, x, y, z);
			return;
		}
		LootScale extra = (LootScale) state;
		float air = -(float) box.minY + 0.12f;
		if (!extra.aether$resting()) {
			original.call(pose, 0f, air, 0f);
			return;
		}
		float ground = aether$flat(box) ? (float) box.getZsize() / 2 * extra.aether$lootScale() + 0.015f : -(float) box.minY;
		original.call(pose, 0f, air + (ground - air) * aether$settled(state), 0f);
	}

	/** How the item is turned: lying flat, facing a fixed way, or tumbling in the air. */
	@WrapOperation(method = SUBMIT, at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;mulPose(Lorg/joml/Quaternionfc;)V"))
	private void aether$turn(PoseStack pose, Quaternionfc spin, Operation<Void> original, @Local(argsOnly = true) ItemEntityRenderState state, @Local AABB box) {
		if (!aether$physics()) {
			original.call(pose, spin);
			return;
		}
		LootScale extra = (LootScale) state;
		boolean flat = aether$flat(box);
		if (extra.aether$resting()) {
			float landed = extra.aether$landedAt();
			if (Float.isNaN(landed)) {
				original.call(pose, Axis.YP.rotation(extra.aether$facing()));
				if (flat) pose.mulPose(Axis.XP.rotationDegrees(90));
				return;
			}
			// it keeps the heading it landed with and turns over to the nearest way of lying, slowing as it gets there
			original.call(pose, Axis.YP.rotation(extra.aether$facing() + landed * 0.12f));
			float from = aether$tumble(landed, flat, extra.aether$facing());
			float step = (float) (flat ? Math.PI : Math.PI / 2), base = flat ? (float) (Math.PI / 2) : 0;
			float to = base + Math.round((from - base) / step) * step;
			aether$turnOver(pose, box, flat, from + (to - from) * aether$settled(state));
		} else {
			float age = state.ageInTicks;
			original.call(pose, Axis.YP.rotation(extra.aether$facing() + age * 0.12f));
			if (ModuleManager.ITEM_PHYSICS.tumbles()) aether$turnOver(pose, box, flat, aether$tumble(age, flat, extra.aether$facing()));
		}
	}

	@WrapOperation(method = SUBMIT,
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/ItemEntityRenderer;submitMultipleFromCount(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/ItemClusterRenderState;Lnet/minecraft/util/RandomSource;Lnet/minecraft/world/phys/AABB;)V"))
	private void aether$drawLarger(PoseStack pose, SubmitNodeCollector collector, int light, ItemClusterRenderState state, RandomSource random, AABB box, Operation<Void> original) {
		float scale = state instanceof LootScale loot ? loot.aether$lootScale() : 1;
		if (scale != 1) {
			// grow upward from the ground, not around the middle; an item lying flat was already lifted by its thickness
			boolean lying = aether$physics() && ((LootScale) state).aether$resting() && aether$flat(box);
			if (!lying) pose.translate(0, -(float) box.minY * (scale - 1), 0);
			pose.scale(scale, scale, scale);
		}
		original.call(pose, collector, light, state, random, box);
	}
}
