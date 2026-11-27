package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.aether.arena.ArenaBot;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A player hit by a player gets the knockback sent to its client and its motion on the server put back, since a real
 * client moves itself. An arena bot moves on the server, so it keeps the knockback there.
 */
@Mixin(Player.class)
public abstract class ArenaKnockbackMixin {
	@ModifyExpressionValue(method = "causeExtraKnockback", at = @At(value = "FIELD", target = "Lnet/minecraft/world/entity/Entity;hurtMarked:Z", ordinal = 0))
	private boolean aether$keepBotKnockback(boolean hurtMarked, @Local(argsOnly = true) Entity target) {
		return hurtMarked && !(target instanceof ArenaBot);
	}
}
