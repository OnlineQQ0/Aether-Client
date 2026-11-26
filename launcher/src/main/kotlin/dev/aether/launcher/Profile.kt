package dev.aether.launcher

import jdk.jfr.consumer.RecordedFrame
import jdk.jfr.consumer.RecordingFile
import java.nio.file.Path
import java.time.Duration
import java.time.Instant

/**
 * Reads a Java Flight Recorder file made while playing and says where the time went: which mods the render thread
 * spends its frames in, which exact methods are hot, how long the garbage collector stopped the game, and who creates
 * the garbage. Run with "--analyze file.jfr".
 */
object Profile {
	private val mixin = Regex("^(?:handler|wrapOperation|modify\\w*|redirect|wrapWithCondition|localvar|constant|args|inject\\w*)\\$[a-z0-9]+\\$([a-z0-9_\\-]+)\\$")
	private val libraries = listOf("it.unimi.", "com.google.", "org.joml.", "io.netty.", "org.apache.", "org.slf4j.")

	/** Who a stack frame belongs to: a mod (by its mixin handler name or its package), the game, or Java itself. */
	private fun owner(frame: RecordedFrame): String {
		val type = frame.method.type.name
		mixin.find(frame.method.name)?.let { return "мод ${it.groupValues[1]} (миксин)" }
		return when {
			type.startsWith("net.minecraft.") || type.startsWith("com.mojang.") -> "игра"
			listOf("java.", "jdk.", "sun.", "javax.").any { type.startsWith(it) } -> "Java"
			type.startsWith("org.lwjgl.") -> "драйвер/LWJGL"
			type.startsWith("org.objectweb.asm.") || type.startsWith("org.spongepowered.") -> "Mixin (применение модов при загрузке)"
			type.startsWith("net.fabricmc.") -> if (type.startsWith("net.fabricmc.fabric.")) "Fabric API" else "Fabric Loader"
			libraries.any { type.startsWith(it) } -> "библиотеки"
			else -> "мод " + type.split('.').let { it.take(minOf(it.size - 1, 3)) }.joinToString(".")
		}
	}

	private fun name(frame: RecordedFrame) = frame.method.type.name.substringAfterLast('.') + "." + frame.method.name

	private fun StringBuilder.top(title: String, counts: Map<String, Long>, total: Long, limit: Int) {
		append('\n').append(title).append('\n')
		counts.entries.sortedByDescending { it.value }.take(limit).forEach {
			append(String.format("  %5.1f%%  %s%n", 100.0 * it.value / maxOf(1, total), it.key))
		}
	}

	private fun MutableMap<String, Long>.add(key: String, amount: Long = 1) = merge(key, amount, Long::plus)

	fun analyze(file: Path): String {
		val threads = HashMap<String, Long>()
		val ownersInclusive = HashMap<String, Long>()
		val ownersSelf = HashMap<String, Long>()
		val methodsSelf = HashMap<String, Long>()
		val modMethods = HashMap<String, Long>()
		val allocOwners = HashMap<String, Long>()
		val nativeTop = HashMap<String, Long>()
		var nativeRender = 0L
		var renderSamples = 0L
		var allSamples = 0L
		var allocTotal = 0L
		var gcCount = 0L
		var gcTotal = Duration.ZERO
		var gcLongest = Duration.ZERO
		val gcPausesMs = mutableListOf<Long>()
		var first: Instant? = null
		var last: Instant? = null
		var cpuSum = 0.0
		var cpuN = 0

		RecordingFile(file).use { recording ->
			while (recording.hasMoreEvents()) {
				val event = recording.readEvent()
				if (first == null || event.startTime.isBefore(first)) first = event.startTime
				if (last == null || event.startTime.isAfter(last)) last = event.startTime
				val thread = event.takeIf { it.hasField("sampledThread") }?.getThread("sampledThread")?.javaName ?: "?"
				when (event.eventType.name) {
					"jdk.ExecutionSample" -> {
						val frames = event.stackTrace?.frames ?: continue
						allSamples++
						threads.add(thread.replace(Regex("[-#]?\\d+$"), "").trim())
						// the game renames its first thread to "Render thread"; the recording keeps the original name, "main"
						if (thread != "Render thread" && thread != "main" || frames.isEmpty()) continue
						renderSamples++
						ownersSelf.add(owner(frames[0]))
						methodsSelf.add("${name(frames[0])}  [${owner(frames[0])}]")
						val seen = HashSet<String>()
						val seenMethods = HashSet<String>()
						for (frame in frames) {
							val who = owner(frame)
							if (seen.add(who)) ownersInclusive.add(who)
							if (who.startsWith("мод") && seenMethods.add(name(frame))) modMethods.add("${name(frame)}  [$who]")
						}
					}
					"jdk.NativeMethodSample" -> {
						// the thread is inside native code: the graphics driver, waiting for the GPU or for the display
						val frames = event.stackTrace?.frames ?: continue
						if (frames.isEmpty() || (thread != "main" && thread != "Render thread")) continue
						nativeRender++
						nativeTop.add(name(frames[0]))
					}
					"jdk.GarbageCollection" -> {
						gcCount++
						val pause = event.getDuration("sumOfPauses")
						gcTotal += pause
						gcPausesMs.add(pause.toMillis())
						val longest = event.getDuration("longestPause")
						if (longest > gcLongest) gcLongest = longest
					}
					"jdk.ObjectAllocationSample" -> {
						val weight = event.getLong("weight")
						allocTotal += weight
						// the first frame that isn't Java itself is the one asking for the memory
						val who = event.stackTrace?.frames?.map(::owner)?.firstOrNull { it != "Java" && it != "библиотеки" } ?: "?"
						allocOwners.add(who, weight)
					}
					"jdk.CPULoad" -> {
						cpuSum += event.getFloat("jvmUser") + event.getFloat("jvmSystem")
						cpuN++
					}
				}
			}
		}

		val seconds = if (first == null) 0 else Duration.between(first, last).toSeconds()
		val share = { part: Double -> if (seconds == 0L) 0.0 else 100 * part / seconds }
		// Java samples come every 10 ms, native ones every 20 ms (the "profile" settings)
		val javaSec = renderSamples * 0.010
		val nativeSec = nativeRender * 0.020
		return buildString {
			append("Профиль: ${file.fileName}, длительность ${seconds / 60} мин ${seconds % 60} с\n")
			append(String.format("Замеров всего: %d, из них поток отрисовки: %d. Загрузка процессора игрой в среднем: %.0f%% (от всех ядер)%n",
				allSamples, renderSamples, if (cpuN == 0) 0.0 else 100 * cpuSum / cpuN))
			append(String.format("Сборка мусора: %d раз, всего пауз %.1f с (%.2f%% времени), самая долгая %d мс; пауз дольше кадра (16 мс): %d, дольше 50 мс: %d%n",
				gcCount, gcTotal.toMillis() / 1000.0, share(gcTotal.toMillis() / 1000.0), gcLongest.toMillis(), gcPausesMs.count { it >= 16 }, gcPausesMs.count { it >= 50 }))
			append(String.format("Поток отрисовки: в коде Java %.0f с (%.0f%% времени), в драйвере и ожидании видеокарты %.0f с (%.0f%%), остальное время спит (ограничение FPS, пауза)%n",
				javaSec, share(javaSec), nativeSec, share(nativeSec)))
			top("Поток отрисовки — где он находится в драйвере (доля замеров в драйвере):", nativeTop, nativeRender, 12)
			top("Потоки по занятости (доля всех замеров):", threads, allSamples, 12)
			top("Поток отрисовки — в чьём коде он находится (включая вызванное оттуда):", ownersInclusive, renderSamples, 30)
			top("Поток отрисовки — чей код выполняется прямо в момент замера:", ownersSelf, renderSamples, 15)
			top("Самые горячие методы потока отрисовки:", methodsSelf, renderSamples, 30)
			top("Методы модов, в которых поток отрисовки проводит время (включая вызванное):", modMethods, renderSamples, 40)
			top("Кто создаёт мусор (доля выделенной памяти):", allocOwners, allocTotal, 15)
		}
	}
}
