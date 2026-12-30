package dev.aether.util;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.UUID;

/** Who wrote a chat message, for the head beside it. Only somebody in the player list, and nobody when it isn't sure. */
public final class ChatWriter {
	/** The sender of the signed message the game is showing right now. */
	private static UUID signed;

	private ChatWriter() {
	}

	public static void signed(UUID sender) {
		signed = sender;
	}

	public static PlayerInfo of(Component message) {
		var connection = Minecraft.getInstance().getConnection();
		if (connection == null) return null;
		if (signed != null) return connection.getPlayerInfo(signed);
		String name = message.getContents() instanceof TranslatableContents known ? named(known) : read(message.getString());
		return name == null ? null : connection.getPlayerInfo(name);
	}

	/** The game's own lines say who speaks by what they are. */
	private static String named(TranslatableContents message) {
		String key = message.getKey();
		if (key.equals("commands.message.display.outgoing")) return Minecraft.getInstance().getUser().getName();
		boolean spoken = key.equals("commands.message.display.incoming") || key.startsWith("chat.type.") && !key.startsWith("chat.type.advancement");
		if (!spoken || message.getArgs().length == 0) return null;
		// a team may have put a tag around the name; what a click on it would type is the name alone
		String bare = message.getArgs()[0] instanceof Component writer ? writer.getStyle().getInsertion() : null;
		return bare != null ? bare : message.getArgument(0).getString();
	}

	private static String read(String text) {
		if (text.startsWith("[Aether]") || text.trim().indexOf('\n') >= 0) return null;
		String line = Journal.plain(text);
		if (line == null) return null;
		String nick = Minecraft.getInstance().getUser().getName();
		ChatLine chat = ChatLine.read(line, nick);
		return switch (chat.kind()) {
			case TO_ME -> chat.from();
			case BY_ME -> nick;
			case ORDINARY -> ChatLine.writer(line, PrivateMessages::isOnline);
		};
	}
}
