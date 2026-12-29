package dev.aether.util;

import net.minecraft.client.GuiMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.ArrayListDeque;

import java.util.List;

/**
 * The chat's messages and lines while Chat+ is on. The game wraps every message again whenever something changes, which
 * is nothing with a hundred of them and a hitch with thousands. Here a message is wrapped once and keeps its lines;
 * after the chat's size has changed the first screens are wrapped at once and the rest follow over the next ticks, or
 * as soon as they are scrolled to. A search shows the found messages in place of all of them. Newest first throughout,
 * like the game's own lists.
 */
public final class ChatHistory {
	/** What the game keeps by itself. */
	public static final int VANILLA = 100;
	/** How long wrapping may take in one go. */
	private static final long WRAPPING = 2_000_000;

	/** The game's chat, as far as it's needed here. */
	public interface Chat {
		ChatHistory aether$history();

		/** The message's lines, wrapped by the game, the lowest first. */
		GuiMessage.Line[] aether$wrap(GuiMessage message);

		int aether$linesPerPage();

		/** How many lines are below the view. */
		int aether$scroll();

		/** Whether something came in below since the chat was scrolled up. */
		boolean aether$news();

		void aether$scrollTo(int lines, boolean news);

		/** A new message has these lines at the bottom; so many went away before, when it repeats the one before it. */
		void aether$arrived(int added, int gone);

		/** Wraps everything again, the game's way. */
		void aether$refresh();
	}

	/** The message at the bottom of a scrolled chat, how many of its lines are below the view, and the newest one then. */
	private record Place(GuiMessage message, int below, GuiMessage newest) {
	}

	/** The game's own lists, made so that adding and dropping takes the same time however long they are. */
	public final ArrayListDeque<GuiMessage> messages = new ArrayListDeque<>(VANILLA);
	public final ArrayListDeque<GuiMessage.Line> lines = new ArrayListDeque<>(VANILLA);
	private final Chat chat;
	/** Counts the changes of the chat's size; lines wrapped before the last one don't fit any more. */
	private int layout = 1;
	/** How many of the shown messages have their lines in the list. */
	private int listed;
	/** How many messages there were by the last count: another mod's search takes some of them out for a moment. */
	private int known;

	private String query = "";
	/** What the search has found; null while the whole chat is shown. */
	private ArrayListDeque<GuiMessage> found;
	/** Where the whole chat was scrolled to before the search. */
	private Place left;
	/** The message a search was left at to read around it. */
	private GuiMessage stop;

	public ChatHistory(Chat chat) {
		this.chat = chat;
	}

	public static ChatHistory get() {
		return ((Chat) Minecraft.getInstance().gui.getChat()).aether$history();
	}

	private ArrayListDeque<GuiMessage> shown() {
		return found == null ? messages : found;
	}

	private GuiMessage.Line[] lines(GuiMessage message) {
		ChatEntry entry = ChatEntry.of(message);
		GuiMessage.Line[] wrapped = entry.aether$lines(layout);
		if (wrapped != null) return wrapped;
		wrapped = chat.aether$wrap(message);
		entry.aether$keepLines(wrapped, layout);
		return wrapped;
	}

	/** The message's lines as they go into the list: with the found text picked out if there is any. */
	private GuiMessage.Line[] drawn(GuiMessage message) {
		GuiMessage.Line[] wrapped = lines(message);
		return found != null || message == stop ? FoundText.mark(wrapped, ChatEntry.of(message).aether$text(), query) : wrapped;
	}

	// ------------------------------------------------------------------ messages coming and going

	/** A new message; a repeat takes the place of the one before it. */
	public void add(GuiMessage message, boolean repeat) {
		int scroll = chat.aether$scroll(), gone = repeat ? dropNewest() : 0, added = -gone;
		// the game puts it among the messages right after this
		known++;
		// looked up now, one message at a time, so that a search has nothing to prepare
		String text = ChatEntry.of(message).aether$text();
		boolean shows = found == null || text.contains(query);
		if (shows) {
			if (found != null) found.addFirst(message);
			GuiMessage.Line[] fresh = drawn(message);
			for (int i = fresh.length - 1; i >= 0; i--) lines.addFirst(fresh[i]);
			listed++;
			added += fresh.length;
		}
		if (scroll == 0 && found == null) chat.aether$arrived(added + gone, gone);
		// a chat that's scrolled up stays where it is being read
		if (scroll > 0) chat.aether$scrollTo(scroll + added, shows || chat.aether$news());
	}

	/** How many lines went with it. */
	private int dropNewest() {
		if (messages.isEmpty()) return 0;
		GuiMessage newest = messages.removeFirst();
		known--;
		if (found != null && found.peekFirst() != newest) return 0;
		if (found != null) found.removeFirst();
		listed--;
		int gone = lines(newest).length;
		for (int i = 0; i < gone; i++) lines.removeFirst();
		return gone;
	}

	/** The oldest message was just dropped from the history. */
	public void forget(GuiMessage oldest) {
		known--;
		if (found != null && found.peekLast() != oldest) return;
		if (found != null) found.removeLast();
		if (listed <= shown().size()) return;
		listed--;
		for (int i = lines(oldest).length; i > 0; i--) lines.removeLast();
		if (chat.aether$scroll() > 0) chat.aether$scrollTo(chat.aether$scroll(), chat.aether$news());
	}

	/** The chat was wiped. */
	public void cleared() {
		listed = 0;
		known = 0;
		left = null;
		stop = null;
		if (found != null) found.clear();
	}

	// ------------------------------------------------------------------ the list of lines

	/** The size of the chat has changed. */
	public void resized() {
		layout++;
	}

	/** Messages were changed or replaced by the game: the list is made anew around the same place. */
	public void refresh() {
		Place place = place();
		if (found != null) found = matching(messages, query);
		relist();
		returnTo(place);
	}

	private void relist() {
		lines.clear();
		listed = 0;
		known = messages.size();
		list(3 * chat.aether$linesPerPage(), WRAPPING);
	}

	/** Adds older messages to the list: until it has so many lines, and then for as long as there is time. */
	private void list(int enough, long nanos) {
		ArrayListDeque<GuiMessage> shown = shown();
		long started = System.nanoTime();
		while (listed < shown.size() && (lines.size() < enough || System.nanoTime() - started < nanos)) {
			for (GuiMessage.Line line : drawn(shown.get(listed++))) lines.addLast(line);
		}
	}

	public void tick() {
		if (unlisted()) list(0, WRAPPING);
	}

	/** Whether there are older messages to add. After others put back what they had taken out, the list stays as they made it. */
	private boolean unlisted() {
		return listed < shown().size() && (found != null || known == messages.size());
	}

	/** The chat is about to be scrolled this far. */
	public void reach(int scroll) {
		if (unlisted()) list(scroll + 2 * chat.aether$linesPerPage(), 0);
	}

	private Place place() {
		int scroll = Math.min(chat.aether$scroll(), lines.size() - 1);
		if (scroll <= 0) return null;
		int message = -1, below = 0;
		for (int i = 0; i <= scroll; i++, below++) {
			if (!lines.get(i).endOfEntry()) continue;
			message++;
			below = 0;
		}
		if (message < 0 || message >= shown().size()) return null;
		return new Place(shown().get(message), below - 1, chat.aether$news() ? null : messages.getFirst());
	}

	private void returnTo(Place place) {
		int under = place == null ? -1 : under(place.message);
		if (under < 0) {
			chat.aether$scrollTo(0, false);
			return;
		}
		reach(under + place.below);
		chat.aether$scrollTo(under + place.below, messages.getFirst() != place.newest);
	}

	/** How many lines are below a message; -1 if it isn't shown. */
	private int under(GuiMessage message) {
		int under = 0;
		for (GuiMessage newer : shown()) {
			if (newer == message) return under;
			under += lines(newer).length;
		}
		return -1;
	}

	// ------------------------------------------------------------------ search

	/** How many messages were found; -1 while nothing is searched for. */
	public int count() {
		return found == null ? -1 : found.size();
	}

	/** Whether some of the lines have found text in them to pick out. */
	public boolean picksOut() {
		return found != null || stop != null;
	}

	/** Shows only the messages with this text, or all of them for an empty one. */
	public void search(String text) {
		String wanted = text.isBlank() ? "" : ChatEntry.fold(FormattedText.of(text));
		if (wanted.equals(found == null ? "" : query)) return;
		if (wanted.isEmpty()) {
			found = null;
			relist();
			returnTo(left);
			return;
		}
		if (found == null) left = place();
		// a longer text can only be in what was already found
		found = matching(found != null && wanted.contains(query) ? found : messages, wanted);
		query = wanted;
		int under = stop == null ? 0 : Math.max(0, under(stop));
		stop = null;
		relist();
		reach(under);
		chat.aether$scrollTo(under, false);
	}

	private static ArrayListDeque<GuiMessage> matching(List<GuiMessage> among, String wanted) {
		ArrayListDeque<GuiMessage> matching = new ArrayListDeque<>(VANILLA);
		for (GuiMessage message : among) if (ChatEntry.of(message).aether$text().contains(wanted)) matching.addLast(message);
		return matching;
	}

	/** Back to the whole chat, with the lowest message on the screen in the middle of it. */
	public void stopHere() {
		if (found == null || found.isEmpty()) {
			search("");
			return;
		}
		Place place = place();
		stop = place == null ? found.getFirst() : place.message;
		found = null;
		relist();
		int under = Math.max(0, under(stop) - (chat.aether$linesPerPage() - lines(stop).length) / 2);
		reach(under);
		chat.aether$scrollTo(under, false);
	}

	/** The chat was closed: nothing of the search stays. */
	public void endSearch() {
		if (found == null && stop == null) return;
		found = null;
		stop = null;
		left = null;
		relist();
		chat.aether$scrollTo(0, false);
	}

	// ------------------------------------------------------------------ Chat+ switched on and off

	public void takeOver() {
		relist();
	}

	public void handBack() {
		found = null;
		stop = null;
		left = null;
		while (messages.size() > VANILLA) messages.removeLast();
		chat.aether$refresh();
	}
}
