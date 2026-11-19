package dev.aether.util;

/**
 * How well the server keeps up, as far as a client can tell. The server sends its clock about once a second: how far
 * that clock moved against real time gives its ticks per second (20 when all is well). A server that stops sending
 * has frozen, and for how long is shown too. Ping is sampled once a second for a short trend line.
 */
public final class ServerLag {
	private static final char[] BARS = {'▁', '▂', '▃', '▄', '▅', '▆', '▇', '█'};
	private static final int HISTORY = 12;

	private static long lastGameTime = -1, lastAt;
	private static double tps = 20;
	private static final int[] pings = new int[HISTORY];
	private static int pingCount, ticks, clocks;

	private ServerLag() {
	}

	/** A clock from the server, on the game thread. */
	public static void onTime(long gameTime) {
		long now = System.nanoTime();
		if (lastGameTime >= 0 && gameTime > lastGameTime) {
			double seconds = (now - lastAt) / 1e9;
			if (seconds > 0.2) {
				double measured = Math.min(20, (gameTime - lastGameTime) / seconds);
				// smoothed over a few seconds, so one late packet doesn't paint the counter red
				tps = tps + (measured - tps) * 0.35;
			}
		}
		lastGameTime = gameTime;
		lastAt = now;
		clocks++;
	}

	public static void reset() {
		lastGameTime = -1;
		clocks = 0;
		tps = 20;
		pingCount = 0;
	}

	/** Seconds since the server last sent its clock, when that is long enough to mean it has stalled; 0 otherwise. */
	public static int frozenSeconds() {
		if (!known()) return 0;
		long ms = (System.nanoTime() - lastAt) / 1_000_000;
		return ms > 2500 ? (int) (ms / 1000) : 0;
	}

	public static double tps() {
		return tps;
	}

	public static boolean known() {
		// a server proves it sends its clock by doing so a few times; some (lobbies, queues, limbo servers behind a
		// proxy) never do, and a silence of more than 30 s is not a freeze either: a real one ends in a timeout by then
		return clocks >= 3 && (System.nanoTime() - lastAt) < 30_000_000_000L;
	}

	/** Once a client tick: a ping sample every second. */
	public static void tick() {
		if (++ticks % 20 != 0) return;
		System.arraycopy(pings, 1, pings, 0, HISTORY - 1);
		pings[HISTORY - 1] = NetUtil.ping();
		pingCount = Math.min(HISTORY, pingCount + 1);
	}

	/** The last few pings as a small bar line, higher is slower; empty until there are a few samples. */
	public static String pingLine() {
		if (pingCount < 3) return "";
		int max = 0;
		for (int i = HISTORY - pingCount; i < HISTORY; i++) max = Math.max(max, pings[i]);
		// no ping measured (single player, or a server that doesn't report it): a flat line says nothing
		if (max == 0) return "";
		// a quiet line stays low: the scale never goes below 150 ms
		max = Math.max(max, 150);
		StringBuilder sb = new StringBuilder();
		for (int i = HISTORY - pingCount; i < HISTORY; i++) sb.append(BARS[Math.min(BARS.length - 1, pings[i] * BARS.length / (max + 1))]);
		return sb.toString();
	}
}
