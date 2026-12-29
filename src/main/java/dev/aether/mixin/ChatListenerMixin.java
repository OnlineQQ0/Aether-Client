package dev.aether.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.authlib.GameProfile;
import dev.aether.util.ChatWriter;
import net.minecraft.client.multiplayer.chat.ChatListener;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.PlayerChatMessage;
import org.spongepowered.asm.mixin.Mixin;

import java.time.Instant;

/** Chat+ heads: a signed message names its sender, whatever its text looks like. */
@Mixin(ChatListener.class)
public abstract class ChatListenerMixin {
	@WrapMethod(method = "showMessageToPlayer")
	private boolean aether$signed(ChatType.Bound bound, PlayerChatMessage message, Component decorated, GameProfile sender, boolean secureOnly, Instant at, Operation<Boolean> original) {
		ChatWriter.signed(sender.id());
		try {
			return original.call(bound, message, decorated, sender, secureOnly, at);
		} finally {
			ChatWriter.signed(null);
		}
	}
}
