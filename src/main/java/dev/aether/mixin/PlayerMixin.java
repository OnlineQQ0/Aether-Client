package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Name tags: friend color and star, and the totem pop count. */
@Mixin(Player.class)
public abstract class PlayerMixin {
	@Inject(method = "getDisplayName", at = @At("RETURN"), cancellable = true)
	private void aether$nameTag(CallbackInfoReturnable<Component> cir) {
		Player self = (Player) (Object) this;
		if (!self.level().isClientSide() || ModuleManager.FRIEND_HIGHLIGHT == null) return;
		Component name = ModuleManager.FRIEND_HIGHLIGHT.decorate(self, cir.getReturnValue());
		name = ModuleManager.TOTEM_POPS.decorate(self, name);
		name = ModuleManager.ENEMY_TIMERS.decorate(self, name);
		cir.setReturnValue(ModuleManager.SHIELD_INDICATOR.decorate(self, name));
	}
}
