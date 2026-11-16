package dev.aether.mixin;

import dev.aether.util.Cooldowns;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemCooldowns;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Copies the local player's cooldown lengths into {@link Cooldowns} (the integrated server's are skipped). */
@Mixin(ItemCooldowns.class)
public abstract class ItemCooldownsMixin {
	private boolean aether$mine() {
		Minecraft mc = Minecraft.getInstance();
		return mc.player != null && (Object) this == mc.player.getCooldowns();
	}

	@Inject(method = "addCooldown(Lnet/minecraft/resources/Identifier;I)V", at = @At("TAIL"))
	private void aether$started(Identifier group, int ticks, CallbackInfo ci) {
		if (aether$mine()) Cooldowns.started(group, ticks);
	}

	@Inject(method = "removeCooldown", at = @At("TAIL"))
	private void aether$ended(Identifier group, CallbackInfo ci) {
		if (aether$mine()) Cooldowns.ended(group);
	}
}
