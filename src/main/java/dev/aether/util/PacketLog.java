package dev.aether.util;

import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.BundlePacket;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.common.ClientboundTransferPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandSignedPacket;
import net.minecraft.network.protocol.game.ServerboundChatPacket;
import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Every packet of the client's connection, both ways, kept in memory for the menu's packet page. Chat and commands
 * have a ring of their own so a burst of movement packets can't push them out.
 */
public final class PacketLog {
	public record Entry(long at, boolean outgoing, String type, String detail, boolean chat) {
		public String line() {
			String time = TIME.format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()));
			return time + (outgoing ? "  >> " : "  << ") + type + (detail.isEmpty() ? "" : "  " + detail);
		}
	}

	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");
	private static final int ALL_LIMIT = 4000, CHAT_LIMIT = 600, DETAIL_LIMIT = 300;

	/** Types that arrive many times a second and drown everything else. */
	public static final Set<String> FREQUENT = Set.of(
			"move_entity_pos", "move_entity_pos_rot", "move_entity_rot", "rotate_head", "set_entity_motion", "entity_position_sync",
			"teleport_entity", "set_entity_data", "update_attributes", "move_player_pos", "move_player_pos_rot", "move_player_rot",
			"move_player_status_only", "client_tick_end", "keep_alive", "ping", "pong", "ping_request", "pong_response", "set_time",
			"bundle_delimiter", "level_chunk_with_light", "forget_level_chunk", "light_update", "chunk_batch_start", "chunk_batch_finished",
			"chunk_batch_received", "chunks_biomes", "block_update", "section_blocks_update", "sound", "sound_entity", "level_particles",
			"level_event", "animate", "block_destruction", "set_equipment", "add_entity", "remove_entities", "player_info_update",
			"swing", "accept_teleportation", "player_position", "set_chunk_cache_center", "player_input", "player_loaded");

	private static final Object LOCK = new Object();
	private static final ArrayDeque<Entry> ALL = new ArrayDeque<>(ALL_LIMIT);
	private static final ArrayDeque<Entry> CHAT = new ArrayDeque<>(CHAT_LIMIT);
	private static volatile boolean paused;
	/** Goes up with every entry, so a reader can tell whether anything came since. */
	private static volatile int version;
	private static long rateSecond;
	private static int inCount, outCount, inRate, outRate;

	private PacketLog() {
	}

	public static void record(Packet<?> packet, boolean outgoing) {
		if (packet instanceof BundlePacket<?> bundle) {
			for (Packet<?> part : bundle.subPackets()) record(part, outgoing);
			return;
		}
		long now = System.currentTimeMillis();
		String detail = paused ? "" : detail(packet);
		boolean chat = isChat(packet);
		Entry entry = new Entry(now, outgoing, packet.type().id().getPath(), detail.length() > DETAIL_LIMIT ? detail.substring(0, DETAIL_LIMIT) + "…" : detail, chat);
		synchronized (LOCK) {
			countRate(now, outgoing);
			if (paused) return;
			push(ALL, entry, ALL_LIMIT);
			if (chat) push(CHAT, entry, CHAT_LIMIT);
			version++;
		}
	}

	public static int version() {
		return version;
	}

	private static void push(ArrayDeque<Entry> ring, Entry entry, int limit) {
		if (ring.size() >= limit) ring.pollFirst();
		ring.addLast(entry);
	}

	private static void countRate(long now, boolean outgoing) {
		long second = now / 1000;
		if (second != rateSecond) {
			// a gap of more than a second means nothing came in the last one
			boolean adjacent = second == rateSecond + 1;
			inRate = adjacent ? inCount : 0;
			outRate = adjacent ? outCount : 0;
			inCount = outCount = 0;
			rateSecond = second;
		}
		if (outgoing) outCount++;
		else inCount++;
	}

	/** Packets per second the last full second, incoming then outgoing. */
	public static int[] rates() {
		synchronized (LOCK) {
			long second = System.currentTimeMillis() / 1000;
			if (second > rateSecond + 1) return new int[]{0, 0};
			if (second == rateSecond + 1) return new int[]{inCount, outCount};
			return new int[]{inRate, outRate};
		}
	}

	public static boolean paused() {
		return paused;
	}

	public static void setPaused(boolean value) {
		paused = value;
	}

	public static void clear() {
		synchronized (LOCK) {
			ALL.clear();
			CHAT.clear();
		}
	}

	public static int size() {
		synchronized (LOCK) {
			return ALL.size();
		}
	}

	/** Matching entries, newest first. Chat-only reads its own ring, which reaches further back. */
	public static List<Entry> newestFirst(boolean chatOnly, Predicate<Entry> filter) {
		synchronized (LOCK) {
			ArrayDeque<Entry> ring = chatOnly ? CHAT : ALL;
			List<Entry> found = new ArrayList<>();
			var it = ring.descendingIterator();
			while (it.hasNext()) {
				Entry entry = it.next();
				if (filter.test(entry)) found.add(entry);
			}
			return found;
		}
	}

	/** Writes the whole log to logs/aether-packets-<time>.txt in the game folder and returns the file. */
	public static Path save(Path gameDir) throws IOException {
		List<String> lines = new ArrayList<>();
		synchronized (LOCK) {
			for (Entry entry : ALL) lines.add(entry.line());
		}
		Path file = gameDir.resolve("logs").resolve("aether-packets-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) + ".txt");
		Files.createDirectories(file.getParent());
		Files.write(file, lines, StandardCharsets.UTF_8);
		return file;
	}

	private static boolean isChat(Packet<?> packet) {
		return packet instanceof ServerboundChatPacket || packet instanceof ServerboundChatCommandPacket || packet instanceof ServerboundChatCommandSignedPacket
				|| packet instanceof ClientboundSystemChatPacket || packet instanceof ClientboundPlayerChatPacket || packet instanceof ClientboundDisguisedChatPacket;
	}

	private static String detail(Packet<?> packet) {
		return switch (packet) {
			case ServerboundChatPacket p -> p.message();
			// a password typed in /login never reaches the log, the screen or the saved file
			case ServerboundChatCommandPacket p -> dev.aether.modules.AutoLogin.masked("/" + p.command());
			case ServerboundChatCommandSignedPacket p -> dev.aether.modules.AutoLogin.masked("/" + p.command());
			case ServerboundCommandSuggestionPacket p -> dev.aether.modules.AutoLogin.masked(p.getCommand());
			case ClientboundSystemChatPacket p -> text(p.content());
			case ClientboundPlayerChatPacket p -> p.unsignedContent() != null ? text(p.unsignedContent()) : p.body().content();
			case ClientboundDisguisedChatPacket p -> text(p.message());
			case ClientboundDisconnectPacket p -> text(p.reason());
			case ClientboundSetTitleTextPacket p -> text(p.text());
			case ClientboundSetSubtitleTextPacket p -> text(p.text());
			case ClientboundSetActionBarTextPacket p -> text(p.text());
			case ClientboundOpenScreenPacket p -> text(p.getTitle());
			case ClientboundTransferPacket p -> p.host() + ":" + p.port();
			case ClientboundCustomPayloadPacket p -> p.payload().type().id().toString();
			case ServerboundCustomPayloadPacket p -> p.payload().type().id().toString();
			default -> "";
		};
	}

	private static String text(Component component) {
		return component.getString().replace('\n', ' ');
	}
}
