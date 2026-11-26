package dev.aether.launcher;

import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedFrame;
import jdk.jfr.consumer.RecordedStackTrace;
import jdk.jfr.consumer.RecordingFile;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a Java Flight Recorder file made while playing and says where the time went: which mods the render thread
 * spends its frames in, which exact methods are hot, how long the garbage collector stopped the game, and who
 * creates the garbage. Run with "--analyze file.jfr".
 */
public final class Profile {
	private static final Pattern MIXIN = Pattern.compile("^(?:handler|wrapOperation|modify\\w*|redirect|wrapWithCondition|localvar|constant|args|inject\\w*)\\$[a-z0-9]+\\$([a-z0-9_\\-]+)\\$");

	private Profile() {
	}

	/** Who a stack frame belongs to: a mod (by its mixin handler name or its package), the game, or Java itself. */
	private static String owner(RecordedFrame f) {
		String cls = f.getMethod().getType().getName(), method = f.getMethod().getName();
		Matcher m = MIXIN.matcher(method);
		if (m.find()) return "мод " + m.group(1) + " (миксин)";
		if (cls.startsWith("net.minecraft.") || cls.startsWith("com.mojang.")) return "игра";
		if (cls.startsWith("java.") || cls.startsWith("jdk.") || cls.startsWith("sun.") || cls.startsWith("javax.")) return "Java";
		if (cls.startsWith("org.lwjgl.")) return "драйвер/LWJGL";
		if (cls.startsWith("org.objectweb.asm.") || cls.startsWith("org.spongepowered.")) return "Mixin (применение модов при загрузке)";
		if (cls.startsWith("net.fabricmc.")) return cls.startsWith("net.fabricmc.fabric.") ? "Fabric API" : "Fabric Loader";
		if (cls.startsWith("it.unimi.") || cls.startsWith("com.google.") || cls.startsWith("org.joml.") || cls.startsWith("io.netty.") || cls.startsWith("org.apache.") || cls.startsWith("org.slf4j.")) return "библиотеки";
		String[] p = cls.split("\\.");
		return "мод " + String.join(".", java.util.Arrays.copyOf(p, Math.min(p.length - 1, 3)));
	}

	private static String name(RecordedFrame f) {
		String cls = f.getMethod().getType().getName();
		return cls.substring(cls.lastIndexOf('.') + 1) + "." + f.getMethod().getName();
	}

	private static void top(StringBuilder out, String title, Map<String, Long> counts, long total, int limit) {
		out.append('\n').append(title).append('\n');
		List<Map.Entry<String, Long>> list = new ArrayList<>(counts.entrySet());
		list.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
		for (int i = 0; i < Math.min(limit, list.size()); i++) {
			out.append(String.format("  %5.1f%%  %s%n", 100.0 * list.get(i).getValue() / Math.max(1, total), list.get(i).getKey()));
		}
	}

	static String analyze(Path file) throws Exception {
		Map<String, Long> threads = new HashMap<>(), ownersInclusive = new HashMap<>(), ownersSelf = new HashMap<>(), methodsSelf = new HashMap<>(),
				modMethods = new HashMap<>(), allocOwners = new HashMap<>(), nativeTop = new HashMap<>();
		long nativeRender = 0;
		long renderSamples = 0, allSamples = 0, allocTotal = 0, gcCount = 0;
		Duration gcTotal = Duration.ZERO, gcLongest = Duration.ZERO;
		List<Long> gcPausesMs = new ArrayList<>();
		java.time.Instant first = null, last = null;
		double cpuSum = 0;
		int cpuN = 0;

		try (RecordingFile recording = new RecordingFile(file)) {
			while (recording.hasMoreEvents()) {
				RecordedEvent e = recording.readEvent();
				String type = e.getEventType().getName();
				if (first == null || e.getStartTime().isBefore(first)) first = e.getStartTime();
				if (last == null || e.getStartTime().isAfter(last)) last = e.getStartTime();
				switch (type) {
					case "jdk.ExecutionSample" -> {
						RecordedStackTrace stack = e.getStackTrace();
						String thread = e.getThread("sampledThread") == null ? "?" : e.getThread("sampledThread").getJavaName();
						if (stack == null || thread == null) break;
						allSamples++;
						threads.merge(thread.replaceAll("[-#]?\\d+$", "").trim(), 1L, Long::sum);
						// the game renames its first thread to "Render thread"; the recording keeps the original name, "main"
						if (!thread.equals("Render thread") && !thread.equals("main")) break;
						renderSamples++;
						List<RecordedFrame> frames = stack.getFrames();
						if (frames.isEmpty()) break;
						ownersSelf.merge(owner(frames.get(0)), 1L, Long::sum);
						methodsSelf.merge(name(frames.get(0)) + "  [" + owner(frames.get(0)) + "]", 1L, Long::sum);
						Set<String> seen = new HashSet<>(), seenMethods = new HashSet<>();
						for (RecordedFrame f : frames) {
							String o = owner(f);
							if (seen.add(o)) ownersInclusive.merge(o, 1L, Long::sum);
							if (o.startsWith("мод") && seenMethods.add(name(f))) modMethods.merge(name(f) + "  [" + o + "]", 1L, Long::sum);
						}
					}
					case "jdk.NativeMethodSample" -> {
						// the thread is inside native code: the graphics driver, waiting for the GPU or for the display
						RecordedStackTrace stack = e.getStackTrace();
						String thread = e.getThread("sampledThread") == null ? "?" : e.getThread("sampledThread").getJavaName();
						if (stack == null || stack.getFrames().isEmpty() || !("main".equals(thread) || "Render thread".equals(thread))) break;
						nativeRender++;
						nativeTop.merge(name(stack.getFrames().get(0)), 1L, Long::sum);
					}
					case "jdk.GarbageCollection" -> {
						gcCount++;
						Duration pause = e.getDuration("sumOfPauses");
						gcTotal = gcTotal.plus(pause);
						gcPausesMs.add(pause.toMillis());
						if (e.getDuration("longestPause").compareTo(gcLongest) > 0) gcLongest = e.getDuration("longestPause");
					}
					case "jdk.ObjectAllocationSample" -> {
						RecordedStackTrace stack = e.getStackTrace();
						long weight = e.getLong("weight");
						allocTotal += weight;
						String who = "?";
						if (stack != null) {
							// the first frame that isn't Java itself is the one asking for the memory
							for (RecordedFrame f : stack.getFrames()) {
								who = owner(f);
								if (!who.equals("Java") && !who.equals("библиотеки")) break;
							}
						}
						allocOwners.merge(who, weight, Long::sum);
					}
					case "jdk.CPULoad" -> {
						cpuSum += e.getFloat("jvmUser") + e.getFloat("jvmSystem");
						cpuN++;
					}
					default -> {
					}
				}
			}
		}

		StringBuilder out = new StringBuilder();
		long seconds = first == null ? 0 : Duration.between(first, last).toSeconds();
		out.append("Профиль: ").append(file.getFileName()).append(", длительность ").append(seconds / 60).append(" мин ").append(seconds % 60).append(" с\n");
		out.append(String.format("Замеров всего: %d, из них поток отрисовки: %d. Загрузка процессора игрой в среднем: %.0f%% (от всех ядер)%n",
				allSamples, renderSamples, cpuN == 0 ? 0 : 100 * cpuSum / cpuN));
		long over50 = gcPausesMs.stream().filter(ms -> ms >= 50).count(), over16 = gcPausesMs.stream().filter(ms -> ms >= 16).count();
		out.append(String.format("Сборка мусора: %d раз, всего пауз %.1f с (%.2f%% времени), самая долгая %d мс; пауз дольше кадра (16 мс): %d, дольше 50 мс: %d%n",
				gcCount, gcTotal.toMillis() / 1000.0, seconds == 0 ? 0 : 100.0 * gcTotal.toMillis() / (seconds * 1000.0), gcLongest.toMillis(), over16, over50));
		// Java samples come every 10 ms, native ones every 20 ms (the "profile" settings)
		double javaSec = renderSamples * 0.010, nativeSec = nativeRender * 0.020;
		out.append(String.format("Поток отрисовки: в коде Java %.0f с (%.0f%% времени), в драйвере и ожидании видеокарты %.0f с (%.0f%%), остальное время спит (ограничение FPS, пауза)%n",
				javaSec, seconds == 0 ? 0 : 100 * javaSec / seconds, nativeSec, seconds == 0 ? 0 : 100 * nativeSec / seconds));
		top(out, "Поток отрисовки — где он находится в драйвере (доля замеров в драйвере):", nativeTop, nativeRender, 12);
		top(out, "Потоки по занятости (доля всех замеров):", threads, allSamples, 12);
		top(out, "Поток отрисовки — в чьём коде он находится (включая вызванное оттуда):", ownersInclusive, renderSamples, 30);
		top(out, "Поток отрисовки — чей код выполняется прямо в момент замера:", ownersSelf, renderSamples, 15);
		top(out, "Самые горячие методы потока отрисовки:", methodsSelf, renderSamples, 30);
		top(out, "Методы модов, в которых поток отрисовки проводит время (включая вызванное):", modMethods, renderSamples, 40);
		top(out, "Кто создаёт мусор (доля выделенной памяти):", allocOwners, allocTotal, 15);
		return out.toString();
	}
}
