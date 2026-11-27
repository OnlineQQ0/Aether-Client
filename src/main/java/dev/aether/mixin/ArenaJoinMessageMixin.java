package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.aether.arena.ArenaBot;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** No "Bot1 joined the game" in chat each time the arena brings its bots in. */
@Mixin(PlayerList.class)
public abstract class ArenaJoinMessageMixin {
	@WrapWithCondition(method = "placeNewPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"))
	private boolean aether$quietBots(PlayerList list, Component message, boolean overlay, @Local(argsOnly = true) ServerPlayer player) {
		return !(player instanceof ArenaBot);
	}
}
