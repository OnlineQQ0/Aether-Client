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

	/** What happened last, for the log: connected, refused, sent, or the error Discord gave. */
	public volatile String lastEvent = "";
	private java.util.function.Consumer<String> log = s -> {
	};
	private RandomAccessFile pipe;

	public DiscordIpc log(java.util.function.Consumer<String> log) {
		this.log = log;
		return this;
	}

	private void event(String e) {
		if (e.equals(lastEvent)) return;
		lastEvent = e;
		log.accept(e);
	}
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
				event("connected to Discord (discord-ipc-" + i + ")");
				return true;
			} catch (IOException e) {
				if (i == 0) event("Discord isn't reachable: " + e.getMessage());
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
			JsonObject answer = read(pipe);
			// Discord answers a wrong request with an ERROR event instead of the activity
			if (answer.has("evt") && !answer.get("evt").isJsonNull() && "ERROR".equals(answer.get("evt").getAsString())) {
				event("Discord refused the status: " + answer.get("data"));
				nextTry = System.currentTimeMillis() + 30_000;
				return;
			}
			shown = activity;
			shownSent = true;
			event(activity == null ? "status cleared" : "status sent: " + activity.state());
		} catch (IOException e) {
			event("lost the Discord connection: " + e.getMessage());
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
