package dev.aether.launcher

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Properties
import java.util.concurrent.locks.LockSupport
import java.util.concurrent.CompletableFuture

/** A game this launcher looks after: started from here, or found still running from before the launcher restarted. */
class Run(val handle: ProcessHandle, val startedAt: Long, val exit: CompletableFuture<Int>) {
	val isAlive get() = handle.isAlive

	constructor(process: Process) : this(process.toHandle(), startOf(process.toHandle()), process.onExit().thenApply { it.exitValue() })
}

/** Writes the file aside and swaps it in, so a launcher that ends halfway leaves the old one whole. */
fun Properties.save(file: Path, comment: String?) {
	// saved from the interface and from background work alike
	synchronized(this) {
		val aside = file.resolveSibling(file.fileName.toString() + ".tmp")
		Files.newOutputStream(aside).use { store(it, comment) }
		for (attempt in 1..5) try {
			Files.move(aside, file, StandardCopyOption.ATOMIC_MOVE)
			return
		} catch (e: FileSystemException) {
			// an antivirus or the indexer looking at the file lets go of it in a moment
			if (attempt == 5) throw e
			LockSupport.parkNanos(20_000_000)
		}
	}
}

/** When a process started, or 0 when Windows won't say. */
private fun startOf(handle: ProcessHandle) = handle.info().startInstant().map { it.toEpochMilli() }.orElse(0L)

/**
 * The games started from the launcher, written down in `running.properties` as profile=pid and start time. The launcher
 * can be closed or updated while they play, and the next one takes them back by this list. The start time tells a game
 * from a stranger that got its number after it ended.
 */
class Running(private val file: Path) {
	private val games = Properties().apply { runCatching { Files.newInputStream(file).use { load(it) } } }

	/** The listed games that are still running; the rest are crossed out. */
	fun find(): Map<String, Run> {
		val found = games.stringPropertyNames().mapNotNull { key -> adopt(games.getProperty(key))?.let { key.removePrefix(PREFIX) to it } }.toMap()
		val gone = games.stringPropertyNames().filter { it.removePrefix(PREFIX) !in found }
		if (gone.isNotEmpty()) synchronized(games) {
			gone.forEach(games::remove)
			store()
		}
		return found
	}

	fun add(profile: String, run: Run) = synchronized(games) {
		games.setProperty(PREFIX + profile, "${run.handle.pid()} ${run.startedAt}")
		store()
	}

	fun remove(profile: String, run: Run) = synchronized(games) {
		// the guard may already have put the restarted game in its place
		if (games.getProperty(PREFIX + profile) == "${run.handle.pid()} ${run.startedAt}") {
			games.remove(PREFIX + profile)
			store()
		}
	}

	private fun store() {
		try {
			games.save(file, null)
		} catch (e: java.io.IOException) {
			LauncherState.record(e)
		}
	}

	/** The game an entry of the list stands for, if it still runs. */
	fun adopt(entry: String): Run? {
		val (pid, startedAt) = entry.split(' ').mapNotNull { it.toLongOrNull() }.takeIf { it.size == 2 } ?: return null
		val handle = ProcessHandle.of(pid).orElse(null) ?: return null
		// opened before the check: from here on the number can't pass to another process
		val opened = kernel?.OpenProcess(QUERY_LIMITED_INFORMATION, false, pid.toInt())
		if (!handle.isAlive || startedAt == 0L || startOf(handle) != startedAt) {
			if (opened != null) kernel?.CloseHandle(opened)
			return null
		}
		return Run(handle, startedAt, handle.onExit().thenApply { exitCode(opened) })
	}

	/** Java tells the exit code only of its own children; for the others Windows is asked. */
	private fun exitCode(opened: Pointer?): Int {
		if (opened == null) return 0
		val code = IntByReference()
		val known = kernel!!.GetExitCodeProcess(opened, code)
		kernel!!.CloseHandle(opened)
		return if (known) code.value else 0
	}

	private companion object {
		/** The main profile has an empty name, which a properties file can't hold as a key. */
		const val PREFIX = "game."
	}
}

@Suppress("FunctionName")
private interface Kernel : Library {
	fun OpenProcess(access: Int, inherit: Boolean, pid: Int): Pointer?
	fun GetExitCodeProcess(process: Pointer, code: IntByReference): Boolean
	fun K32GetProcessMemoryInfo(process: Pointer, counters: Pointer, size: Int): Boolean
	fun CloseHandle(handle: Pointer): Boolean
}

private const val QUERY_LIMITED_INFORMATION = 0x1000
private val kernel: Kernel? by lazy { runCatching { Native.load("kernel32", Kernel::class.java) }.getOrNull() }

/** The memory a process holds, in bytes; 0 when Windows won't say. */
fun workingSet(pid: Long): Long {
	val opened = kernel?.OpenProcess(QUERY_LIMITED_INFORMATION, false, pid.toInt()) ?: return 0
	// PROCESS_MEMORY_COUNTERS: two ints, then the peak and the current working set
	val counters = Memory(72)
	val known = kernel!!.K32GetProcessMemoryInfo(opened, counters, 72)
	kernel!!.CloseHandle(opened)
	return if (known) counters.getLong(16) else 0
}
