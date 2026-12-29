package dev.aether.mixin;

import dev.aether.util.ChatEntry;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** Chat+: a message carries its text for the search and its wrapped lines, so both go when the message does. */
@Mixin(GuiMessage.class)
public abstract class GuiMessageMixin implements ChatEntry {
	@Unique
	private String aether$text;
	@Unique
	private GuiMessage.Line[] aether$lines;
	@Unique
	private int aether$layout;
	@Unique
	private PlayerInfo aether$writer;

	@Shadow
	public abstract Component content();

	@Override
	public String aether$text() {
		if (aether$text == null) aether$text = ChatEntry.fold(content());
		return aether$text;
	}

	@Override
	public GuiMessage.Line[] aether$lines(int layout) {
		return aether$layout == layout ? aether$lines : null;
	}

	@Override
	public void aether$keepLines(GuiMessage.Line[] lines, int layout) {
		aether$lines = lines;
		aether$layout = layout;
	}

	@Override
	public PlayerInfo aether$writer() {
		return aether$writer;
	}

	@Override
	public void aether$writtenBy(PlayerInfo writer) {
		aether$writer = writer;
	}
}
