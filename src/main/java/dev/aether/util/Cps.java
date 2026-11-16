package dev.aether.util;

import java.util.ArrayDeque;
import java.util.Deque;

/** Clicks per second of the left and right mouse buttons over the last second. */
public final class Cps {
	private static final Deque<Long> LEFT = new ArrayDeque<>(), RIGHT = new ArrayDeque<>();

	private Cps() {
	}

	public static void click(int button) {
		if (button == 0) LEFT.addLast(System.currentTimeMillis());
		else if (button == 1) RIGHT.addLast(System.currentTimeMillis());
	}

	private static int count(Deque<Long> clicks) {
		long now = System.currentTimeMillis();
		while (!clicks.isEmpty() && now - clicks.peekFirst() > 1000) clicks.pollFirst();
		return clicks.size();
	}

	public static int left() {
		return count(LEFT);
	}

	public static int right() {
		return count(RIGHT);
	}
}
