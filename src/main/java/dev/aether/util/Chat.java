package dev.aether.util;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.sounds.SoundEvent;

/** Local chat lines (never sent to the server) with the client's prefix. */
public final class Chat {
	/** Quiet colours for the client's own lines: the brand's pale violet, and a soft red for what takes something away. */
	public static final int VIOLET = 0xB9B1DA, RED = 0xDE8088;

	private Chat() {
	}

	public static MutableComponent prefix() {
		return Component.literal("[Aether] ").withColor(VIOLET);
	}

	public static void info(Component text) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) return;
		mc.gui.getChat().addMessage(prefix().append(text));
	}

	public static void info(String text) {
		info(Component.literal(text).withStyle(ChatFormatting.GRAY));
	}

	public static void ping(SoundEvent sound, float pitch) {
		Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, 0.6f));
	}
}
