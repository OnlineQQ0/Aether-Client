package dev.aether.util;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;

/** Local chat lines (never sent to the server) with the client's prefix. */
public final class Chat {
	private Chat() {
	}

	public static void info(Component text) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) return;
		mc.gui.getChat().addMessage(Component.literal("[Aether] ").withStyle(ChatFormatting.LIGHT_PURPLE).append(text));
	}

	public static void info(String text) {
		info(Component.literal(text).withStyle(ChatFormatting.GRAY));
	}

	public static void ping(SoundEvent sound, float pitch) {
		Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, 0.6f));
	}
}
