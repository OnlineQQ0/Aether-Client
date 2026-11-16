package dev.aether.mixin;

import dev.aether.module.ModuleManager;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Time & Weather: the client world reports the chosen rain and thunder (server worlds are untouched). */
@Mixin(Level.class)
public abstract class LevelMixin {
	@Inject(method = "getRainLevel", at = @At("HEAD"), cancellable = true)
	private void aether$rain(float partial, CallbackInfoReturnable<Float> cir) {
		if (!((Object) this instanceof ClientLevel) || ModuleManager.CLIENT_WORLD == null) return;
		float v = ModuleManager.CLIENT_WORLD.rain();
		if (v >= 0) cir.setReturnValue(v);
	}

	@Inject(method = "getThunderLevel", at = @At("HEAD"), cancellable = true)
	private void aether$thunder(float partial, CallbackInfoReturnable<Float> cir) {
		if (!((Object) this instanceof ClientLevel) || ModuleManager.CLIENT_WORLD == null) return;
		float v = ModuleManager.CLIENT_WORLD.thunder();
		if (v >= 0) cir.setReturnValue(v);
	}
}
