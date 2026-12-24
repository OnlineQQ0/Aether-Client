package dev.aether.mixin;

import dev.aether.util.Landing;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Item Physics: a dropped item remembers when it came down. */
@Mixin(ItemEntity.class)
public abstract class ItemEntityMixin implements Landing {
	@Unique
	private float aether$landed = Float.NaN;

	@Override
	public float aether$landed() {
		return aether$landed;
	}

	@Override
	public void aether$landed(float age) {
		aether$landed = age;
	}
}
