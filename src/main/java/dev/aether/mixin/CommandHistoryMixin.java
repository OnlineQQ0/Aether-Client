package dev.aether.mixin;

import dev.aether.modules.AutoLogin;
import net.minecraft.client.CommandHistory;
import net.minecraft.util.ArrayListDeque;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Passwords typed before Auto Login kept them out are dropped from command_history.txt when the game starts. */
@Mixin(CommandHistory.class)
public abstract class CommandHistoryMixin {
	@Shadow
	@Final
	private ArrayListDeque<String> lastCommands;

	@Shadow
	protected abstract void save();

	@Inject(method = "<init>", at = @At("TAIL"))
	private void aether$dropPasswords(CallbackInfo ci) {
		List<String> kept = lastCommands.stream().filter(command -> !(command.startsWith("/") && AutoLogin.isSecret(command.substring(1)))).toList();
		if (kept.size() == lastCommands.size()) return;
		lastCommands.clear();
		lastCommands.addAll(kept);
		save();
	}
}
