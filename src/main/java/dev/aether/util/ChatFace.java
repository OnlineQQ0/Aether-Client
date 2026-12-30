package dev.aether.util;

import net.minecraft.client.GuiMessage;
import net.minecraft.client.multiplayer.PlayerInfo;

/** What a line of the chat knows of the message it was wrapped from: whose head stands beside it. */
public interface ChatFace {
	/** Null for a line without a head, whose text stays where the game puts it. */
	PlayerInfo aether$writer();

	/** Whether the head is drawn here: the first line of a message has it, the others leave its place free. */
	boolean aether$headed();

	void aether$write(PlayerInfo writer, boolean headed);

	static ChatFace of(GuiMessage.Line line) {
		return (ChatFace) (Object) line;
	}
}
