package dev.aether.launcher;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * A status in Discord ("Rich Presence") through the channel the Discord app opens on this computer
 * (the named pipe discord-ipc-0..9 on Windows). Nothing goes over the network from here: Discord itself shows the status.
 * Every call is made from one background thread; when Discord isn't running, it quietly tries again later.
 */
public final class DiscordIpc {
	public static final String APP_ID = "1571888870146965554";
	private static final int HANDSHAKE = 0, FRAME = 1;

	/** What to show; null clears the status. */
	public record Activity(String details, String state, long startSeconds, String largeText) {
	}

	private RandomAccessFile pipe;
	private long nextTry;
	private Activity shown;
	private boolean shownSent;

	private boolean connect() {
		if (pipe != null) return true;
		if (System.currentTimeMillis() < nextTry) return false;
		nextTry = System.currentTimeMillis() + 15_000;
		for (int i = 0; i < 10; i++) {
			try {
				RandomAccessFile p = new RandomAccessFile("\\\\.\\pipe\\discord-ipc-" + i, "rw");
				JsonObject hello = new JsonObject();
				hello.addProperty("v", 1);
				hello.addProperty("client_id", APP_ID);
				write(p, HANDSHAKE, hello);
				read(p);
				pipe = p;
				shownSent = false;
				return true;
			} catch (IOException ignored) {
			}
		}
		return false;
	}

	private static void write(RandomAccessFile p, int op, JsonObject body) throws IOException {
		byte[] json = body.toString().getBytes(StandardCharsets.UTF_8);
		ByteBuffer frame = ByteBuffer.allocate(8 + json.length).order(ByteOrder.LITTLE_ENDIAN);
		frame.putInt(op).putInt(json.length).put(json);
		p.write(frame.array());
	}

	private static JsonObject read(RandomAccessFile p) throws IOException {
		byte[] head = new byte[8];
		p.readFully(head);
		int len = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN).getInt(4);
		if (len < 0 || len > 1 << 20) throw new IOException("bad frame");
		byte[] body = new byte[len];
		p.readFully(body);
		return JsonParser.parseString(new String(body, StandardCharsets.UTF_8)).getAsJsonObject();
	}

	/** Shows the activity if it differs from what Discord shows now. Call it again and again: it reconnects as needed. */
	public synchronized void show(Activity activity) {
		if (shownSent && java.util.Objects.equals(activity, shown)) return;
		if (!connect()) return;
		JsonObject args = new JsonObject();
		args.addProperty("pid", ProcessHandle.current().pid());
		if (activity != null) {
			JsonObject a = new JsonObject();
			if (activity.details() != null) a.addProperty("details", activity.details());
			if (activity.state() != null) a.addProperty("state", activity.state());
			if (activity.startSeconds() > 0) {
				JsonObject t = new JsonObject();
				t.addProperty("start", activity.startSeconds());
				a.add("timestamps", t);
			}
			JsonObject assets = new JsonObject();
			assets.addProperty("large_image", "logo");
			assets.addProperty("large_text", activity.largeText());
			a.add("assets", assets);
			args.add("activity", a);
		}
		JsonObject cmd = new JsonObject();
		cmd.addProperty("cmd", "SET_ACTIVITY");
		cmd.add("args", args);
		cmd.addProperty("nonce", UUID.randomUUID().toString());
		try {
			write(pipe, FRAME, cmd);
			read(pipe);
			shown = activity;
			shownSent = true;
		} catch (IOException e) {
			close();
		}
	}

	public synchronized void close() {
		try {
			if (pipe != null) pipe.close();
		} catch (IOException ignored) {
		}
		pipe = null;
		shownSent = false;
	}
}
