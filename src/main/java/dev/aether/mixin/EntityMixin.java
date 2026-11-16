package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Friend Highlight: friends glow (client side only) in the friend color. */
@Mixin(Entity.class)
public abstract class EntityMixin {
	@Inject(method = "isCurrentlyGlowing", at = @At("HEAD"), cancellable = true)
	private void aether$friendGlow(CallbackInfoReturnable<Boolean> cir) {
		Entity self = (Entity) (Object) this;
		if (self.level().isClientSide() && ModuleManager.FRIEND_HIGHLIGHT != null && ModuleManager.FRIEND_HIGHLIGHT.glows(self)) cir.setReturnValue(true);
	}

	@Inject(method = "getTeamColor", at = @At("HEAD"), cancellable = true)
	private void aether$friendColor(CallbackInfoReturnable<Integer> cir) {
		Entity self = (Entity) (Object) this;
		if (self.level().isClientSide() && ModuleManager.FRIEND_HIGHLIGHT != null && ModuleManager.FRIEND_HIGHLIGHT.glows(self)) cir.setReturnValue(ModuleManager.FRIEND_HIGHLIGHT.outlineColor());
	}
}
