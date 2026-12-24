package dev.aether.util;

import dev.aether.module.ModuleManager;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

/**
 * Chat meant for the player goes into the journal: private messages, and lines where someone wrote their name (found
 * the way Chat+ finds them, whether it is on or not). Lines Chat+ hides as ads or flood don't get here.
 */
final class PrivateMessages {
	/** Someone calling the player hundreds of times shouldn't fill the disk or their phone. */
	private static final int A_MINUTE = 30;

	private static long minute;
	private static int told;

	private PrivateMessages() {
	}

	static void register() {
		ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
			if (!overlay) read(message, null);
		});
		ClientReceiveMessageEvents.CHAT.register((message, signed, sender, params, time) -> read(message, sender != null ? sender.name() : params.name().getString()));
	}

	/** The sender is known for the game's own chat; plugin servers send everything as text from nobody. */
	private static void read(Component message, String sender) {
		if (!Journal.online()) return;
		String nick = Minecraft.getInstance().getUser().getName();
		if (message.getContents() instanceof TranslatableContents translatable) {
			String key = translatable.getKey();
			if (key.equals("commands.message.display.incoming")) {
				tell("whisper", argument(translatable, 0), argument(translatable, 1));
				return;
			}
			// what is left besides chat are the game's notices: joins, deaths, advancements
			if (!key.startsWith("chat.type.") || key.startsWith("chat.type.advancement")) return;
			if (sender == null) sender = argument(translatable, 0);
			String text = argument(translatable, translatable.getArgs().length - 1);
			if (text != null && !nick.equals(sender) && ModuleManager.CHAT_PLUS.mentionsMe(text)) tell("mention", sender, text);
			return;
		}
		String line = message.getString();
		// a notice drawn over several lines is the server's own
		if (line.trim().indexOf('\n') >= 0) return;
		line = Journal.plain(line);
		if (line == null) return;
		ChatLine chat = ChatLine.read(line, nick);
		if (chat.kind() == ChatLine.Kind.TO_ME) tell("whisper", chat.from(), chat.text());
		if (chat.kind() != ChatLine.Kind.ORDINARY || !ModuleManager.CHAT_PLUS.mentionsMe(line)) return;
		ChatLine written = ChatLine.written(line, PrivateMessages::isOnline);
		if (written == null || written.from().equalsIgnoreCase(nick) || !ModuleManager.CHAT_PLUS.mentionsMe(written.text())) return;
		tell("mention", written.from(), written.text());
	}

	private static String argument(TranslatableContents message, int index) {
		if (index < 0 || index >= message.getArgs().length) return null;
		return Journal.plain(message.getArgument(index).getString());
	}

	private static boolean isOnline(String name) {
		var connection = Minecraft.getInstance().getConnection();
		return connection != null && connection.getPlayerInfo(name) != null;
	}

	private static void tell(String type, String from, String text) {
		long now = System.currentTimeMillis() / 60_000;
		if (now != minute) {
			minute = now;
			told = 0;
		}
		if (++told <= A_MINUTE) Journal.add(type, "from", from, "text", text);
	}
}
