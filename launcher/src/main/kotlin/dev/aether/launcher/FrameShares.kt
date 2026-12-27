package dev.aether.launcher

import jdk.jfr.consumer.RecordedFrame
import jdk.jfr.consumer.RecordingFile
import java.io.IOException
import java.nio.file.Path
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/**
 * Whose code a stack frame is. The packages come from the jars, those of the mods packed inside included, and Mixin puts
 * a mod's id into the names of its methods inside the game's own classes.
 */
class Owners(mods: Map<String, Path>) {
	/** The mod each package came with; null where several bring the same library. */
	private val packages = HashMap<String, String?>()
	private val ids = mods.keys

	init {
		val packed = HashMap<String, MutableSet<String>>()
		for ((id, jar) in mods) try {
			ZipFile(jar.toFile()).use { zip ->
				zip.entries().asSequence().mapNotNull { packageOf(it.name) }.forEach { packages[it] = if (it in packages && packages[it] != id) null else id }
				zip.entries().asSequence().filter { it.name.endsWith(".jar") }.forEach { inside ->
					ZipInputStream(zip.getInputStream(inside)).use { entries ->
						generateSequence { entries.nextEntry }.mapNotNull { packageOf(it.name) }.forEach { packed.getOrPut(it) { HashSet() } += id }
					}
				}
			}
		} catch (e: IOException) {
			// not a jar the game could read either
			LauncherState.record(e)
		}
		for ((name, from) in packed) if (name !in packages) packages[name] = from.singleOrNull()
	}

	private fun packageOf(entry: String) = entry.takeIf { it.endsWith(".class") && '/' in it }?.substringBeforeLast('/')?.replace('/', '.')

	fun of(frame: RecordedFrame): String? = of(frame.method.type.name, frame.method.name)

	fun of(type: String, method: String): String? {
		MIXIN.find(method)?.let { found -> found.groupValues[1].let { id -> if (id in ids) return id } }
		return packages[type.substringBeforeLast('.', "")]
	}

	private companion object {
		/** "handler$zza000$sodium$drawChunks": what Mixin and MixinExtras make of an injected method's name. */
		val MIXIN = Regex("^[a-zA-Z]+\\$[a-z0-9]+\\$([a-z0-9_\\-]+)\\$")
	}
}

/**
 * What part of a frame the game thread spends in each mod's code and in what that code calls, from a recording made while
 * the scene was measured. A moment counts for the mod nearest to it: the game may be called by one mod's hook from inside
 * another's. The moments between [from] and [to] only: before them the game was still starting.
 */
fun frameShares(recording: Path, owners: Owners, from: Long, to: Long): Map<String, Double> {
	val counted = HashMap<String, Int>()
	var all = 0
	RecordingFile(recording).use { file ->
		while (file.hasMoreEvents()) {
			val event = file.readEvent()
			if (event.eventType.name != "jdk.ExecutionSample" || event.startTime.toEpochMilli() !in from..to) continue
			val thread = event.getThread("sampledThread")?.javaName
			// the game renames its first thread; the recording may keep the old name
			if (thread != "Render thread" && thread != "main") continue
			all++
			event.stackTrace?.frames?.firstNotNullOfOrNull(owners::of)?.let { counted.merge(it, 1, Int::plus) }
		}
	}
	return counted.mapValues { it.value.toDouble() / all }
}
