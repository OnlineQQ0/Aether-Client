package dev.aether.launcher

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import java.awt.EventQueue
import java.awt.Frame
import java.awt.Rectangle
import java.awt.Robot
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.system.exitProcess

/**
 * Aether Launcher: keeps the game in its own folder, builds the "Aether Client" version there (Fabric, the client,
 * mods, settings), manages mods and resource packs, and starts the game itself (see Game). Signing in to Microsoft
 * happens in the game.
 */
object Launcher {
	/** A local port the running launcher listens on; a second copy knocks there and closes itself. */
	private const val PORT = 45781
	private var shown: Frame? = null
	/** The window is hidden and the launcher lives in the notification area. */
	private val inTray = mutableStateOf(false)

	@JvmStatic
	fun main(args: Array<String>) {
		// nothing the launcher does wrong should vanish silently: it is written down and shown in the console tab
		Thread.setDefaultUncaughtExceptionHandler { _, e -> LauncherState.record(e) }
		if (tool(args)) return
		if (args.isEmpty() && !single()) return
		makeClassArchive()
		tunePackage()
		val state = LauncherState()
		Thread.setDefaultUncaughtExceptionHandler { _, e ->
			LauncherState.record(e)
			EventQueue.invokeLater {
				state.console.trace(e)
				state.say(tr("Ошибка в лаунчере. Подробности на вкладке «Консоль» и в файле launcher.log", "Launcher error. Details on the Console page and in launcher.log"), Aether.Bad)
			}
		}
		val icon = BitmapPainter(ImageIO.read(Launcher::class.java.getResource("/icon.png")).toPicture())
		application {
			val window = rememberWindowState(size = DpSize(W.dp, H.dp), position = WindowPosition.Aligned(Alignment.Center))
			if (inTray.value) {
				Tray(icon, tooltip = "Aether Launcher", onAction = { inTray.value = false }, menu = {
					Item(tr("Открыть", "Open")) { inTray.value = false }
					Item(tr("Выход", "Quit")) { exitProcess(0) }
				})
			}
			Window(
				onCloseRequest = { exitProcess(0) },
				state = window,
				visible = !inTray.value,
				title = "Aether Launcher",
				icon = icon,
				undecorated = true,
				// opaque: a see-through window is copied through the processor on every frame, and the living sky made
				// that 60 copies a second; Windows rounds the corners instead
				transparent = false,
				resizable = false,
				onPreviewKeyEvent = {
					// back and forward like in a browser: Alt + arrows
					if (it.type != KeyEventType.KeyDown || !it.isAltPressed) false
					else when (it.key) {
						Key.DirectionLeft -> true.also { state.back() }
						Key.DirectionRight -> true.also { state.forward() }
						else -> false
					}
				},
			) {
				remember {
					this.window.background = java.awt.Color(0x0E1016)
					roundCorners(this.window.windowHandle)
					state.window = this.window
					shown = this.window
					if (state.installed) state.autostart()
					state.discordLoop()
					// a launcher started for a picture of itself must not take the bot away from the one in use
					if (args.isEmpty()) state.telegram.start()
				}
				LaunchedEffect(inTray.value) { if (!inTray.value) this@Window.window.toFront() }
				Shell(state, minimise = { if (state.flag("tray", true)) inTray.value = true else window.isMinimized = true }, close = { exitProcess(0) })
				if (args.size >= 2 && args[0] == "--shot") LaunchedEffect(Unit) { shot(state, args, this@Window.window) }
			}
			if (window.placement == WindowPlacement.Maximized) window.placement = WindowPlacement.Floating
		}
	}

	/**
	 * Java's archive of its own classes, which the game's Java maps instead of loading them one by one: about a second off
	 * every game start. jlink leaves it out of the bundled Java, so it is made once, in the background, where it is missing.
	 */
	private fun makeClassArchive() {
		val home = Path.of(System.getProperty("java.home"))
		if (Files.exists(home.resolve("bin").resolve("server").resolve("classes.jsa"))) return
		Thread({
			try {
				ProcessBuilder(home.resolve("bin").resolve("java.exe").toString(), "-Xshare:dump")
					.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor()
			} catch (e: IOException) {
				// without it the game starts as before
			}
		}, "class-archive").apply { isDaemon = true }.start()
	}

	/**
	 * Java options of the packaged app. They sit in its .cfg file, which an update of the jar doesn't replace, so the
	 * launcher adds the missing ones itself and they count from the next start. Java then writes an archive of the
	 * launcher's classes when it quits and maps it at the start instead of reading and checking them one by one. An
	 * archive of an older jar is only ignored, never replaced, so it is deleted here and the next start makes a new one.
	 */
	private val packageOptions = listOf("-XX:SharedArchiveFile=\$APPDIR\\launcher.jsa", "-XX:+AutoCreateSharedArchive", "-XX:+UseSerialGC", "-Xmx768m")

	private fun tunePackage() {
		val exe = System.getProperty("jpackage.app-path") ?: return
		Thread({
			val app = Path.of(exe).resolveSibling("app")
			val cfg = app.resolve("Aether Launcher.cfg")
			try {
				val archive = app.resolve("launcher.jsa").toFile()
				if (archive.exists() && archive.lastModified() < app.resolve("aether-launcher.jar").toFile().lastModified()) {
					// Java marks it read-only
					archive.setWritable(true)
					Files.delete(archive.toPath())
				}
				val lines = Files.readAllLines(cfg)
				val missing = packageOptions.map { "java-options=$it" } - lines.toSet()
				if (missing.isEmpty()) return@Thread
				val aside = cfg.resolveSibling(cfg.fileName.toString() + ".tmp")
				Files.write(aside, lines.dropLastWhile { it.isBlank() } + missing)
				Files.move(aside, cfg, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
			} catch (e: IOException) {
				// installed somewhere the player may not write: it starts as before
				LauncherState.record(e)
			}
		}, "package-options").apply { isDaemon = true }.start()
	}

	private interface Dwm : com.sun.jna.Library {
		fun DwmSetWindowAttribute(window: com.sun.jna.Pointer, attribute: Int, value: com.sun.jna.ptr.IntByReference, size: Int): Int
	}

	/** Windows 11 rounds the window's corners itself; on older Windows they simply stay square. */
	private fun roundCorners(handle: Long) {
		runCatching {
			val dwm = com.sun.jna.Native.load("dwmapi", Dwm::class.java)
			// DWMWA_WINDOW_CORNER_PREFERENCE = DWMWCP_ROUND
			dwm.DwmSetWindowAttribute(com.sun.jna.Pointer(handle), 33, com.sun.jna.ptr.IntByReference(2), 4)
		}
	}

	/** Dev: "--shot file.png [tab|replays|clip.mp4|shot.png|project id]" opens a view, takes a picture of the window and quits. */
	private suspend fun shot(state: LauncherState, args: Array<String>, frame: Frame) {
		val view = args.getOrElse(2) { "" }
		val tab = Tab.entries.firstOrNull { it.name.equals(view, ignoreCase = true) }
		state.replaysShown = view == "replays"
		if (view.isNotEmpty() && state.installed) state.go(
			when {
				tab != null -> Nav(tab)
				view == "replays" -> Nav(Tab.Shots)
				view.endsWith(".mp4") -> Nav(Tab.Shots, replay = Path.of(view))
				view.endsWith(".png") -> Nav(Tab.Shots, picture = Path.of(view))
				else -> Nav(Tab.Catalog, project = view)
			},
		)
		frame.isAlwaysOnTop = true
		frame.toFront()
		kotlinx.coroutines.delay(if (tab == null && view.isNotEmpty() || tab == Tab.Catalog) 8000 else 4500)
		while (frame.width <= 0) kotlinx.coroutines.delay(50)
		val bounds = frame.bounds
		ImageIO.write(Robot().createScreenCapture(Rectangle(bounds.x, bounds.y, bounds.width, bounds.height)), "png", File(args[1]))
		exitProcess(0)
	}

	/**
	 * Whether this is the only launcher. If one is already open, it is asked to show its window and this copy quits:
	 * two launchers would fight over the same game folders and settings.
	 */
	private fun single(): Boolean = try {
		val server = ServerSocket(PORT, 4, InetAddress.getLoopbackAddress())
		// Java may take a moment longer to quit while it writes its class archive: a launcher opened meanwhile must not
		// knock on a door nobody will open any more
		Runtime.getRuntime().addShutdownHook(Thread { server.close() })
		Thread({
			while (true) {
				try {
					server.accept().use {
						EventQueue.invokeLater {
							inTray.value = false
							shown?.apply {
								extendedState = Frame.NORMAL
								toFront()
								requestFocus()
							}
						}
					}
				} catch (e: IOException) {
					return@Thread
				}
			}
		}, "aether-single").apply { isDaemon = true }.start()
		true
	} catch (busy: IOException) {
		try {
			Socket(InetAddress.getLoopbackAddress(), PORT).use { false }
		} catch (nobody: IOException) {
			// the port is taken by something else: better two launchers than none
			true
		}
	}

	/** The command-line tools that work without the window. Returns whether one ran. */
	private fun tool(args: Array<String>): Boolean {
		val command = args.firstOrNull() ?: return false
		val ver = Ver("1.21.11", "0.20.1")
		try {
			when {
				// "--analyze file.jfr" prints where the time went in a recorded session
				command == "--analyze" && args.size >= 2 -> println(Profile.analyze(Path.of(args[1])))
				// "--export <profile|-> <file>" and "--import <file>" check the profile files without the window
				command == "--export" && args.size >= 3 -> {
					val installer = Installer(ver.mc).apply { profile = if (args[1] == "-") "" else args[1] }
					ProfileFile.export(installer, args[1], mapOf("memory" to "2048"), Path.of(args[2])) { println(it) }
				}
				command == "--import" && args.size >= 2 -> println("imported as " + ProfileFile.importFrom(Path.of(args[1]), Installer.profiles()) { println(it) }.name)
				// "--new-profile <name> [light]" makes a profile from the main one
				command == "--new-profile" && args.size >= 2 -> Installer(ver.mc).createProfile(args[1], args.getOrNull(2) == "light") { println(it) }
				// "--update" installs a newer signed release, like the sidebar button, without the window
				command == "--update" -> {
					val release = Updater.check()
					if (release == null) println("up to date: ${Updater.current}") else Updater.install(release) { println(it) }
				}
				command == "--prepare" || command == "--run" -> run(ver, args)
				else -> return false
			}
		} catch (e: Exception) {
			e.printStackTrace()
			exitProcess(1)
		}
		exitProcess(0)
	}

	/**
	 * "--prepare" fetches the game files and prints the command line; "--run <nick>" also starts the game and prints its
	 * output until it is up. -Daether.profile picks another profile, -Daether.world goes straight into a world,
	 * -Daether.bench=<seconds> measures the frame rate there.
	 */
	private fun run(ver: Ver, args: Array<String>) {
		val installer = Installer(ver.mc).apply { profile = System.getProperty("aether.profile", "") }
		val game = Game(ver.mc, ver.loader, Installer.home(), installer.game())
		val ready = game.prepare { println(it) }
		val bench = System.getProperty("aether.bench")
		// -Daether.jvm adds Java arguments, for measuring what a flag changes
		val jvm = Installer.DEFAULT_JVM + (if (bench == null) "" else " -Daether.bench=$bench") + System.getProperty("aether.jvm", "").let { if (it.isBlank()) "" else " $it" }
		val options = Game.Options(
			args.getOrElse(1) { "Player" }, Installer.defaultMemoryMb(), jvm, "1280", "720", false, true,
			args.getOrNull(2)?.let { Path.of(it) }, System.getProperty("aether.world"), installer.profile,
		)
		val command = game.command(ready, options)
		println("classpath entries: ${ready.classpath.size}, command length: ${command.joinToString(" ").length}")
		if (args[0] != "--run") return
		installer.syncClient()
		val process = game.start(ready, options, true)
		println("pid ${process.pid()}")
		process.inputStream.bufferedReader(StandardCharsets.UTF_8).useLines { lines ->
			for (line in lines) {
				if (line.startsWith("[")) println(line)
				// a measurement runs to the end: its result is the last thing the game says
				if ("Sound engine started" in line && bench == null) break
			}
		}
		if (bench != null) process.waitFor()
		println(if (process.isAlive) "GAME IS UP" else "GAME EXITED ${process.exitValue()}")
	}
}
