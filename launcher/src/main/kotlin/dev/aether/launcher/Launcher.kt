package dev.aether.launcher

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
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

	@JvmStatic
	fun main(args: Array<String>) {
		// nothing the launcher does wrong should vanish silently: it is written down and shown in the console tab
		Thread.setDefaultUncaughtExceptionHandler { _, e -> LauncherState.record(e) }
		if (tool(args)) return
		if (args.isEmpty() && !single()) return
		val state = LauncherState()
		Thread.setDefaultUncaughtExceptionHandler { _, e ->
			LauncherState.record(e)
			EventQueue.invokeLater {
				state.console.trace(e)
				state.say("Ошибка в лаунчере. Подробности на вкладке «Консоль» и в файле launcher.log", Aether.Bad)
			}
		}
		val icon = BitmapPainter(ImageIO.read(Launcher::class.java.getResource("/icon.png")).toComposeImageBitmap())
		application {
			val window = rememberWindowState(size = DpSize(W.dp, H.dp), position = WindowPosition.Aligned(Alignment.Center))
			Window(
				onCloseRequest = { exitProcess(0) },
				state = window,
				title = "Aether Launcher",
				icon = icon,
				undecorated = true,
				transparent = true,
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
					state.window = this.window
					shown = this.window
					if (state.installed) state.autostart()
					state.discordLoop()
				}
				Shell(state, minimise = { window.isMinimized = true }, close = { exitProcess(0) })
				if (args.size >= 2 && args[0] == "--shot") LaunchedEffect(Unit) { shot(state, args, this@Window.window) }
			}
			if (window.placement == WindowPlacement.Maximized) window.placement = WindowPlacement.Floating
		}
	}

	/** Dev: "--shot file.png [tab|project id]" opens a view, takes a picture of the window and quits. */
	private suspend fun shot(state: LauncherState, args: Array<String>, frame: Frame) {
		val view = args.getOrElse(2) { "" }
		val tab = Tab.entries.firstOrNull { it.name.equals(view, ignoreCase = true) }
		if (view.isNotEmpty() && view != "menu" && view != "frames" && state.installed) state.go(if (tab != null) Nav(tab) else Nav(Tab.Catalog, project = view))
		frame.isAlwaysOnTop = true
		frame.toFront()
		kotlinx.coroutines.delay(if (tab == null && view.isNotEmpty() && view != "menu" || tab == Tab.Catalog) 7000 else 1500)
		val bounds = frame.bounds
		if (view == "frames") {
			val robot = Robot()
			val area = Rectangle(bounds.x + SIDE, bounds.y + TOP, PW, 200)
			val start = System.nanoTime()
			EventQueue.invokeLater { state.go(Nav(Tab.Mods)) }
			val shots = mutableListOf<Pair<Long, java.awt.image.BufferedImage>>()
			kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
				while (System.nanoTime() - start < 450_000_000L) shots.add((System.nanoTime() - start) / 1_000_000 to robot.createScreenCapture(area))
			}
			val dir = File(args[1]).parentFile.resolve("frames").apply { mkdirs() }
			shots.forEach { (ms, img) -> ImageIO.write(img, "png", dir.resolve("t_%04d.png".format(ms))) }
			exitProcess(0)
		}
		if (view == "menu") {
			val robot = Robot()
			robot.mouseMove(bounds.x + SIDE + 88, bounds.y + TOP + 86)
			robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK)
			robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK)
			kotlinx.coroutines.delay(400)
			robot.mouseMove(bounds.x + SIDE + 88, bounds.y + TOP + 70 + 32 + 6 + 4 + 32 + 16)
			kotlinx.coroutines.delay(500)
		}
		ImageIO.write(Robot().createScreenCapture(Rectangle(bounds.x, bounds.y, bounds.width, bounds.height)), "png", File(args[1]))
		exitProcess(0)
	}

	/**
	 * Whether this is the only launcher. If one is already open, it is asked to show its window and this copy quits:
	 * two launchers would fight over the same game folders and settings.
	 */
	private fun single(): Boolean = try {
		val server = ServerSocket(PORT, 4, InetAddress.getLoopbackAddress())
		Thread({
			while (true) {
				try {
					server.accept().use {
						EventQueue.invokeLater {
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
					val installer = Installer(ver.mc, ver.loader).apply { profile = if (args[1] == "-") "" else args[1] }
					ProfileFile.export(installer, args[1], mapOf("memory" to "2048"), Path.of(args[2])) { println(it) }
				}
				command == "--import" && args.size >= 2 -> println("imported as " + ProfileFile.importFrom(Path.of(args[1]), Installer.profiles()) { println(it) }.name())
				// "--new-profile <name> [light]" makes a profile from the main one
				command == "--new-profile" && args.size >= 2 -> Installer(ver.mc, ver.loader).createProfile(args[1], args.getOrNull(2) == "light") { println(it) }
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
		val installer = Installer(ver.mc, ver.loader).apply { profile = System.getProperty("aether.profile", "") }
		val game = Game(ver.mc, ver.loader, Installer.home(), installer.game())
		val ready = game.prepare { println(it) }
		val bench = System.getProperty("aether.bench")
		val jvm = Installer.DEFAULT_JVM + if (bench == null) "" else " -Daether.bench=$bench"
		val options = Game.Options(
			args.getOrElse(1) { "Player" }, Installer.defaultMemoryMb(), jvm, "1280", "720", false, true,
			args.getOrNull(2)?.let { Path.of(it) }, System.getProperty("aether.world"),
		)
		val command = game.command(ready, options)
		println("classpath entries: ${ready.classpath().size}, command length: ${command.joinToString(" ").length}")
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
