package dev.aether.mixin;

import dev.aether.util.LootScale;
import net.minecraft.client.renderer.entity.state.ItemEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(ItemEntityRenderState.class)
public class ItemEntityRenderStateMixin implements LootScale {
	@Unique
	private float aether$scale = 1;
	@Unique
	private boolean aether$resting;
	@Unique
	private float aether$facing;

	@Unique
	private float aether$landedAt = Float.NaN;

	@Override
	public float aether$landedAt() {
		return aether$landedAt;
	}

	@Override
	public void aether$landedAt(float age) {
		aether$landedAt = age;
	}

	@Override
	public float aether$lootScale() {
		return aether$scale;
	}

	@Override
	public void aether$lootScale(float scale) {
		aether$scale = scale;
	}

	@Override
	public boolean aether$resting() {
		return aether$resting;
	}

	@Override
	public float aether$facing() {
		return aether$facing;
	}

	@Override
	public void aether$pose(boolean resting, float facing) {
		aether$resting = resting;
		aether$facing = facing;
	}
}
