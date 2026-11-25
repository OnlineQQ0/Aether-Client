package dev.aether.mixin;

import dev.aether.util.ClientGuard;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.contents.KeybindContents;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

/**
 * While text is resolved for the server, a key that only a mod registers shows its raw name, as it would without the
 * mod. The game's own keys still show the player's binding, as in vanilla.
 */
@Mixin(KeybindContents.class)
public abstract class KeybindContentsMixin {
	@Shadow
	@Final
	private String name;

	@Inject(method = "visit(Lnet/minecraft/network/chat/FormattedText$ContentConsumer;)Ljava/util/Optional;", at = @At("HEAD"), cancellable = true)
	private <T> void aether$vanillaKey(FormattedText.ContentConsumer<T> consumer, CallbackInfoReturnable<Optional<T>> cir) {
		if (ClientGuard.resolvingAsVanilla() && !ClientGuard.isVanillaKey(name)) cir.setReturnValue(Component.translatable(name).visit(consumer));
	}
}
