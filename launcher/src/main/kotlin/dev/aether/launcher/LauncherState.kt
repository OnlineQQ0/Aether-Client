package dev.aether.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import java.awt.Desktop
import java.awt.Dimension
import java.awt.FileDialog
import java.awt.Frame
import java.awt.image.BufferedImage
import java.io.IOException
import java.io.PrintWriter
import java.io.StringWriter
import java.net.URI
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import javax.swing.SwingUtilities

data class Ver(val mc: String, val loader: String)

enum class Tab(private val ru: String, private val en: String) {
	Play("Играть", "Play"), Mods("Моды", "Mods"), Catalog("Каталог", "Catalog"), Packs("Ресурспаки", "Resource Packs"),
	Console("Консоль", "Console"), Report("Отчёт", "Report"), Load("Нагрузка", "Load"), Settings("Параметры", "Settings"), Shaders("Шейдеры", "Shaders"),
	Worlds("Миры", "Worlds"), Shots("Галерея", "Gallery");

	val title get() = tr(ru, en)
}

/** A place in the launcher, for back and forward: a tab, optionally a project page, one mod's version list, a replay being cut, a screenshot being edited, the disk space or what the frames go to. */
data class Nav(
	val tab: Tab, val project: String? = null, val versionsOf: Installer.Mod? = null, val replay: Path? = null, val picture: Path? = null,
	val space: Boolean = false, val frames: Boolean = false,
)

/**
 * What went wrong with the game, in plain words, and what can be done about it. unsure: some mod did it, and the suspect
 * is no more than a guess. late: it came when the game had been up for a while. trace: the lines of the crash that name code.
 */
data class Problem(
	val title: String, val detail: String, val suspect: Installer.Mod?, val file: Path?, val profile: String = "",
	val unsure: Boolean = false, val late: Boolean = false, val trace: String = "",
)

/**
 * Everything the launcher knows and does, apart from drawing it: settings, the games it started, the guard that
 * restarts a crashed one, profiles, the Discord status. The window reads its state; background work reports back
 * through [say] and [refresh] on the UI thread.
 */
class LauncherState {
	val ver = Ver("1.21.11", "0.20.1")
	val installer = Installer(ver.mc)
	/** Background work runs here and reports back on the UI thread; the window's lifetime is the scope's. */
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
	private var task: Job? = null
	val prefs = Properties().apply {
		runCatching { Files.newInputStream(Installer.home().resolve("launcher.properties")).use { load(it) } }
	}.also {
		Lang.load(it.getProperty("language"))
		Winter.wanted = it.getProperty("winter") != "false"
	}
	private val game = Game(ver.mc, ver.loader, Installer.home(), installer.game())
	/** The games running, by profile ("" is the main one): started from here or by the launcher before this one. */
	private val runs = ConcurrentHashMap<String, Run>()
	private val running = Running(Installer.home().resolve("running.properties"))
	/** Games closed from here on purpose: the guard leaves those alone. */
	private val stopping: MutableSet<String> = ConcurrentHashMap.newKeySet()
	/** The same, for the console: a game closed with the button ended well whatever its exit code says. */
	private val closedOnPurpose: MutableSet<String> = ConcurrentHashMap.newKeySet()
	private val restarts = ConcurrentHashMap<String, MutableList<Long>>()
	private val discord = DiscordIpc { note("Discord: $it") }
	private val openedAt = System.currentTimeMillis() / 1000
	var window: Frame? = null

	var status by mutableStateOf("")
		private set
	var statusColor by mutableStateOf(Aether.Muted)
		private set
	var busy by mutableStateOf(false)
		private set
	/** Bumped whenever something on disk or in the running games may have changed, so lists read it again. */
	var revision by mutableIntStateOf(0)
		private set
	/** A newer signed release, once one is found. */
	var update by mutableStateOf<Updater.Release?>(null)
		private set
	var profile by mutableStateOf("")
		private set
	var nick by mutableStateOf("")

	private val history = mutableStateListOf<Nav>()
	private var at by mutableIntStateOf(-1)
	val nav: Nav get() = history.getOrElse(at) { Nav(Tab.Play) }
	/** +1 when the last move went to a tab to the right (or deeper), -1 to the left (or back). */
	var direction by mutableIntStateOf(1)
		private set

	val sources: List<String> = Prism.instances()
	var source by mutableIntStateOf(sources.indexOf(ver.mc).let { if (it < 0 && sources.isNotEmpty()) 0 else it })
		private set

	val console = ConsoleState(this)
	val catalog = CatalogState(this)
	val telegram = Telegram(this)
	var signInHint by mutableStateOf("")
		private set
	/** Whether the gallery shows replays rather than screenshots. */
	var replaysShown by mutableStateOf(false)
	var reportView by mutableStateOf(ReportView.Day)
	/** What the last update brought, until the card with it is closed. */
	var changes by mutableStateOf<List<Changes.Entry>>(emptyList())
		private set
	/** The search for a mod that crashes the game, until its answer is put away. */
	var hunt by mutableStateOf<Hunt?>(null)
	val searching: Boolean get() = hunt.let { it != null && it.verdict == null }
	/** The measuring of what the mods cost, while it goes on. */
	var frameRun by mutableStateOf<FrameRun?>(null)
	/** The performance recording being made: whose game writes it, and where. */
	private var recording: Pair<String, Path>? = null
	/** The last list of mods read, shown while the page reads it again. */
	var shownMods: List<Installer.Mod> = emptyList()

	init {
		// before anything looks at what is running: autostart would open a second game in the same folder
		running.find().forEach { (name, run) -> follow(name, run, shown = false) }
		finishSearch()
		val last = prefs.getProperty("profile", "")
		if (last.isNotEmpty() && last in Installer.profiles()) select(last)
		nick = pref("nick", profile, Prism.accounts().firstOrNull() ?: "Player")
		history.add(Nav(Tab.Play))
		at = 0
		updateSignInHint()
		watchUpdates()
		// a launcher with no game yet is a fresh install: nothing is new to that player
		if (installer.installed()) changes = Updater.current?.let { Changes.since(prefs.getProperty("seenVersion"), it) } ?: emptyList()
		else rememberVersion()
	}

	private fun rememberVersion() {
		val current = Updater.current ?: return
		if (prefs.getProperty("seenVersion") == current) return
		prefs.setProperty("seenVersion", current)
		storePrefs()
	}

	fun closeChanges() {
		changes = emptyList()
		rememberVersion()
	}

	/** Looks for a new release a few seconds after start, then every six hours; a failed look just waits for the next. */
	private fun watchUpdates() {
		if (!Updater.canUpdate) return
		scope.launch(Dispatchers.IO) {
			delay(5_000)
			while (isActive) {
				try {
					Updater.check()?.let { found -> ui { update = found } }
				} catch (e: Exception) {
					record(e)
				}
				delay(6 * 3_600_000L)
			}
		}
	}

	/** Installs the found update and restarts; a release that needs newer Java opens its page for the installer instead. */
	fun installUpdate() {
		val release = update ?: return
		if (!Updater.runtimeFits(release)) {
			browse(release.page)
			say(tr("Для ${release.version} нужен новый установщик: он открыт в браузере", "${release.version} needs the new installer: it's open in the browser"), Aether.Muted)
			return
		}
		run { Updater.install(release) { say(it, Aether.Muted) } }
	}

	private fun select(name: String) {
		installer.profile = name
		game.gameDir = installer.game()
		profile = name
	}

	// ---- settings

	private fun key(name: String, profile: String) = if (profile.isEmpty()) name else "$name@$profile"

	fun pref(name: String, profile: String, fallback: String): String =
		prefs.getProperty(key(name, profile), if (profile.isEmpty()) fallback else prefs.getProperty(name, fallback))

	fun setPref(name: String, profile: String, value: String) {
		prefs.setProperty(key(name, profile), value)
	}

	fun flag(name: String, default: Boolean = false) = prefs.getProperty(name, default.toString()) == "true"

	fun storePrefs() {
		try {
			Files.createDirectories(Installer.home())
			prefs.save(Installer.home().resolve("launcher.properties"), "Aether Launcher")
		} catch (e: Exception) {
			fail(tr("Не удалось сохранить настройки лаунчера", "Couldn't save the launcher settings"), e)
		}
	}

	fun profileName(name: String) = name.ifEmpty { tr("Основной", "Main") }

	/** "Name", or "Name · Profile" for a profile other than the main one. */
	fun titled(name: String) = if (profile.isEmpty()) name else "$name  ·  $profile"

	val installed: Boolean get() = revision >= 0 && installer.installed()

	fun profiles(): List<String> = listOf("") + Installer.profiles()

	fun playing(name: String = profile) = runs[name]?.isAlive == true

	val playingCount: Int get() = runs.values.count { it.isAlive }

	/** When a running game was started; null when it isn't running or Windows won't say. */
	fun runningSince(name: String): Long? = runs[name]?.takeIf { it.isAlive }?.startedAt?.takeIf { it > 0 }

	/** Whether anyone can see the window: not in the notification area and not minimized. */
	val onScreen: Boolean get() = window?.let { it.isShowing && it.extendedState and Frame.ICONIFIED == 0 } ?: true

	fun guarded(name: String = profile) = pref("guard", name, "false") == "true"

	fun autostarts(name: String = profile) = pref("autostart", name, "false") == "true"

	fun setFlagFor(name: String, on: Boolean) {
		setPref(name, profile, on.toString())
		storePrefs()
		say(
			if (name == "guard") if (on) tr("Сторож включён: «${profileName(profile)}» будет перезапускаться после вылета", "Watchdog on: ${profileName(profile)} will restart after a crash") else tr("Сторож выключен", "Watchdog off")
			else if (on) tr("«${profileName(profile)}» будет запускаться вместе с лаунчером", "${profileName(profile)} will start with the launcher") else tr("Автозапуск выключен", "Autostart off"),
			Aether.Ok,
		)
		refresh()
	}

	// ---- status and background work

	fun say(text: String, color: Color) = ui {
		status = text
		statusColor = color
		if (text.isNotEmpty() && color != Aether.Muted) console.note(text)
	}

	fun refresh() = ui { revision++ }

	fun ui(block: () -> Unit) {
		if (SwingUtilities.isEventDispatchThread()) block() else SwingUtilities.invokeLater(block)
	}

	/**
	 * A user action that changes things: one at a time, buttons locked meanwhile. It runs on a worker thread that
	 * [cancel] interrupts, which stops a download or a wait right where it is.
	 */
	fun run(work: () -> Unit) {
		if (busy) return
		busy = true
		task = scope.launch {
			try {
				runInterruptible(Dispatchers.IO) { work() }
			} catch (e: CancellationException) {
				say(tr("Отменено", "Cancelled"), Aether.Muted)
			} catch (e: Exception) {
				fail(tr("Не получилось", "That didn't work"), e)
			} finally {
				busy = false
				revision++
			}
		}
	}

	fun cancel() {
		task?.cancel()
	}

	/** Loading something to show: doesn't lock the buttons. */
	fun load(work: () -> Unit) {
		scope.launch(Dispatchers.IO) {
			try {
				work()
			} catch (e: Exception) {
				fail(tr("Не удалось загрузить", "Couldn't load"), e)
			}
		}
	}

	/** A short message in the status line; the full error goes to the console tab and to launcher.log. */
	fun fail(what: String, e: Throwable) {
		say(tr("$what: ${e.message ?: e.toString()}. Подробности на вкладке «Консоль»", "$what: ${e.message ?: e.toString()}. Details on the Console page"), Aether.Bad)
		record(e)
		ui { console.trace(e) }
	}

	// ---- navigation

	fun go(to: Nav) {
		if (at >= 0 && history[at] == to) return
		while (history.size > at + 1) history.removeAt(history.size - 1)
		direction = direction(nav, to)
		history.add(to)
		at = history.size - 1
		opened(to)
	}

	fun back() {
		if (at <= 0) return
		direction = -1
		at--
		opened(nav)
	}

	fun forward() {
		if (at >= history.size - 1) return
		direction = 1
		at++
		opened(nav)
	}

	private fun direction(from: Nav, to: Nav) = when {
		to.tab != from.tab -> if (to.tab.ordinal > from.tab.ordinal) 1 else -1
		to.project != null || to.versionsOf != null || to.replay != null || to.picture != null || to.space || to.frames -> 1
		else -> -1
	}

	private fun opened(to: Nav) {
		if (to.tab == Tab.Play && to.project == null) updateSignInHint()
	}

	private fun updateSignInHint() {
		if (!installer.installed()) return
		val ias = installer.list().any { it.enabled && (it.id == "ias" || it.name.lowercase().contains("account switcher")) }
		signInHint = if (ias) "" else tr("Для входа в аккаунт Microsoft поставь мод In-Game Account Switcher: вкладка «Каталог», поиск «IAS»", "To sign in to a Microsoft account, install In-Game Account Switcher: Catalog, search for IAS")
	}

	// ---- installing and playing

	fun nextSource() {
		source = if (source + 1 >= sources.size) -1 else source + 1
	}

	fun install() {
		val from = sources.getOrNull(source)
		run {
			installer.install(from) { say(it, Aether.Muted) }
			game.prepare { say(it, Aether.Muted) }
			say(tr("Версия установлена в ${installer.game()}", "Installed in ${installer.game()}"), Aether.Ok)
		}
	}

	fun boost() = run {
		val added = installer.installPerformance { say(it, Aether.Muted) }
		say(if (added == 0) tr("Все моды на производительность уже стоят", "All performance mods are already installed") else tr("Добавлено модов на производительность: $added", "Performance mods added: $added"), Aether.Ok)
	}

	/** What a profile starts with: its own nickname, memory and window, the rest shared. */
	private fun options(name: String, world: String?, recordTo: Path?) = Game.Options(
		pref("nick", name, "Player"), pref("memory", name, Installer.defaultMemoryMb().toString()).toLong(),
		prefs.getProperty("jvmArgs", Installer.DEFAULT_JVM), pref("winW", name, ""), pref("winH", name, ""),
		pref("fullscreen", name, "false") == "true", flag("priority", true), recordTo, world, name,
	)

	/** Starts one profile's game. Runs on a worker thread. Only the guard's restart keeps eco mode on. */
	private fun launch(name: String, ready: Game.Ready, world: String?, keepOutput: Boolean, keepEco: Boolean = false): Process {
		val own = installerOf(name)
		own.syncClient()
		if (!keepEco) writeEco(name, false)
		val options = options(name, world, profileFile(name))
		var used = options.memoryMb
		runs.forEach { (other, process) -> if (process.isAlive) used += pref("memory", other, "2048").toLong() }
		if (used > Installer.totalMemoryMb() - 2048) say(tr("Играм вместе отдано $used МБ из ${Installer.totalMemoryMb()}: может не хватить памяти", "The games get $used MB of ${Installer.totalMemoryMb()} together: memory may run out"), Aether.Bad)
		val process = Game(ver.mc, ver.loader, Installer.home(), own.game()).start(ready, options, keepOutput)
		val run = Run(process)
		stopping.remove(name)
		closedOnPurpose.remove(name)
		running.add(name, run)
		journal(name, "launch")
		follow(name, run, keepOutput)
		refresh()
		return process
	}

	/**
	 * Starts a game for a round of a search through the mods. The guard, the crash card and Discord hear nothing of it,
	 * and the loader doesn't open its window of errors, which would keep a game that failed from ending.
	 */
	internal fun launchTrial(name: String, ready: Game.Ready, windowed: Boolean, extra: String = "", recordTo: Path? = null, size: Dimension? = null): Pair<Process, Run> {
		writeEco(name, false)
		stopping.remove(name)
		closedOnPurpose.remove(name)
		val folder = installerOf(name).game()
		// or the client would take the person back to the server it crashed on
		Files.deleteIfExists(folder.resolve("config/aether/session.json"))
		val usual = options(name, null, recordTo).let { if (size == null) it else it.copy(width = "${size.width}", height = "${size.height}") }
		val options = usual.copy(fullscreen = usual.fullscreen && !windowed, jvmArgs = usual.jvmArgs + " -Dfabric.noGui=true -Daether.trial=true $extra")
		val process = Game(ver.mc, ver.loader, Installer.home(), folder).start(ready, options, true)
		val run = Run(process)
		runs[name] = run
		run.exit.thenRun(::refresh)
		refresh()
		return process to run
	}

	/** A round's game left by the launcher before this one, if it still runs. */
	internal fun adoptTrial(name: String, entry: String): Run? = running.adopt(entry)?.also { run ->
		runs[name] = run
		run.exit.thenRun(::refresh)
	}

	/** Whether the profile's last game was closed with the launcher's button. */
	internal fun closedByHand(name: String) = name in closedOnPurpose

	internal fun prepareGame(progress: (String) -> Unit) = game.prepare(progress)

	/** Looks after a running game until it ends. shown: the console reads its output and says how it ended. */
	private fun follow(name: String, run: Run, shown: Boolean) {
		runs[name] = run
		run.exit.thenAccept { code ->
			running.remove(name, run)
			if (!shown) {
				val output = logOf(name, run.startedAt)
				ui { ended(name, code, run.startedAt, output) }
			}
			if (!guard(name, code)) writeEco(name, false)
			refresh()
		}
	}

	internal fun installerOf(name: String) = Installer(ver.mc).apply { profile = name }

	fun gameOf(name: String): Path = installerOf(name).game()

	/** What only the launcher knows about a game goes into the journal next to the client's own lines; the bot hears of it at once. */
	private fun journal(name: String, type: String, vararg fields: Pair<String, Any?>) = Journal.add(gameOf(name), type, *fields) { telegram.look(name) }

	/** The end of a game's log file, for a game whose output nobody read. */
	private fun logOf(name: String, startedAt: Long): String = runCatching {
		val file = installerOf(name).game().resolve("logs").resolve("latest.log")
		if (Files.getLastModifiedTime(file).toMillis() < startedAt) return ""
		java.io.RandomAccessFile(file.toFile(), "r").use { log ->
			val size = minOf(log.length(), 2_000_000L).toInt()
			log.seek(log.length() - size)
			String(ByteArray(size).also(log::readFully), Charsets.UTF_8)
		}
	}.getOrDefault("")

	/** Says a game is on its way, and what it goes without if something couldn't be fetched. */
	private fun sayStarted(text: String, ready: Game.Ready) =
		if (ready.missing == null) say(text, Aether.Ok) else say("$text. ${ready.missing}", Aether.Bad)

	/**
	 * The guard: a game that ended by itself with an error is started again after a short pause. A game closed
	 * normally stays closed. Five restarts within 15 minutes and it gives up, so a profile that breaks at start doesn't
	 * loop for ever. True when a restart is on its way.
	 */
	private fun guard(name: String, code: Int): Boolean {
		if (stopping.remove(name) || code == 0 || !guarded(name)) return false
		val now = System.currentTimeMillis()
		val times = restarts.getOrPut(name) { CopyOnWriteArrayList() }
		times.removeIf { now - it > 15 * 60_000 }
		if (times.size >= 5) {
			say(tr("Сторож: «${profileName(name)}» вылетел 5 раз за 15 минут, больше не перезапускаю. Загляни в консоль", "Watchdog: ${profileName(name)} crashed 5 times in 15 minutes, not restarting it again. Check the console"), Aether.Bad)
			return false
		}
		times.add(now)
		say(tr("Сторож: «${profileName(name)}» вылетел (код $code), перезапуск через 10 секунд", "Watchdog: ${profileName(name)} crashed (code $code), restarting in 10 seconds"), Aether.Bad)
		Thread({
			try {
				Thread.sleep(10_000)
				if (playing(name) || searching && hunt?.profile == name || frameRun?.profile == name) return@Thread
				val ready = game.prepare {}
				val shown = name == profile
				val process = launch(name, ready, null, shown, keepEco = true)
				journal(name, "restart", "attempt" to times.size)
				if (shown) ui { console.attach(process, name) }
				sayStarted(tr("Сторож перезапустил «${profileName(name)}»", "Watchdog restarted ${profileName(name)}"), ready)
			} catch (e: Exception) {
				fail(tr("Сторож не смог перезапустить «${profileName(name)}»", "Watchdog couldn't restart ${profileName(name)}"), e)
			}
		}, "aether-guard").apply { isDaemon = true }.start()
		return true
	}

	// ---- eco mode: the launcher only puts a file into the game folder, the client reads it once a second

	private fun ecoFlag(name: String) = installerOf(name).game().resolve(ECO_FLAG)

	fun eco(name: String = profile) = Files.exists(ecoFlag(name))

	private fun writeEco(name: String, on: Boolean) {
		val flag = ecoFlag(name)
		try {
			if (on) Files.writeString(flag, "") else Files.deleteIfExists(flag)
		} catch (e: Exception) {
			fail(tr("Не удалось ${if (on) "включить" else "выключить"} эко-режим", "Couldn't turn eco mode ${if (on) "on" else "off"}"), e)
		}
	}

	/** The games running now, by profile. */
	fun runningGames(): Map<String, ProcessHandle> = runs.filterValues { it.isAlive }.mapValues { it.value.handle }

	fun setEco(on: Boolean, name: String = profile) {
		if (!playing(name)) return
		writeEco(name, on)
		say(if (on) tr("Эко-режим: ${profileName(name)}", "Eco mode: ${profileName(name)}") else tr("Эко-режим выключен: ${profileName(name)}", "Eco mode off: ${profileName(name)}"), Aether.Ok)
		refresh()
	}

	fun setEcoAll(on: Boolean) {
		val names = runningGames().keys
		names.forEach { writeEco(it, on) }
		say(if (on) tr("Эко-режим у всех запущенных: ${names.size}", "Eco mode for all running games: ${names.size}") else tr("Эко-режим выключен у всех", "Eco mode off for all"), Aether.Ok)
		refresh()
	}

	/** Whether every running game is in eco mode, for the menu's wording. */
	fun allEco() = runningGames().keys.let { it.isNotEmpty() && it.all(::eco) }

	/** The launcher's Discord status. While a game runs the launcher steps aside: the client shows where the player is. */
	fun discordLoop() {
		scope.launch(Dispatchers.IO) {
			delay(2_000)
			while (isActive) {
				runCatching {
					if (!flag("discord", true) || playingCount > 0 || searching || frameRun != null) discord.show(null)
					else discord.show(DiscordIpc.Activity("Aether Launcher", tr("Профиль: ${profileName(profile)}", "Profile: ${profileName(profile)}"), openedAt, "Aether Client"))
				}
				delay(5_000)
			}
		}
	}

	/** Profiles marked to start with the launcher, one after another. */
	fun autostart() {
		val marked = profiles().filter { autostarts(it) }
		if (marked.isEmpty()) return
		run {
			val ready = game.prepare { say(it, Aether.Muted) }
			var started = 0
			for (name in marked) {
				if (playing(name)) continue
				if (started > 0) Thread.sleep(8000)
				say(tr("Автозапуск: ${profileName(name)}", "Autostart: ${profileName(name)}"), Aether.Muted)
				launch(name, ready, null, false)
				started++
			}
			if (started > 0) sayStarted(tr("Автозапуск: запущено игр $started", "Autostart: started $started games"), ready) else say("", Aether.Muted)
		}
	}

	fun play(world: String? = null) {
		val name = profile
		if (!nick.trim().matches(Regex("[A-Za-z0-9_]{3,16}"))) {
			say(tr("Ник: от 3 до 16 латинских букв, цифр или знаков _", "Nick: 3 to 16 Latin letters, digits or _"), Aether.Bad)
			return
		}
		if (playing()) {
			say(tr("Игра этого профиля уже запущена", "This profile's game is already running"), Aether.Muted)
			return
		}
		setPref("nick", name, nick.trim())
		storePrefs()
		val close = flag("closeAfterLaunch")
		run {
			val ready = game.prepare { say(it, Aether.Muted) }
			val process = launch(name, ready, world, !close)
			sayStarted(tr("Игра запускается: ${profileName(name)}", "Starting the game: ${profileName(name)}"), ready)
			if (close) {
				Thread.sleep(1500)
				System.exit(0)
			}
			ui { console.attach(process, name) }
		}
	}

	/** Starts every profile that isn't running yet, one after another. */
	fun playAll() {
		setPref("nick", profile, nick.trim())
		storePrefs()
		val all = profiles()
		val nicks = HashSet<String>()
		for (name in all) {
			val nick = pref("nick", name, "Player")
			if (!nick.matches(Regex("[A-Za-z0-9_]{3,16}")) || !nicks.add(nick.lowercase())) {
				say(tr("У профиля «${profileName(name)}» ник «$nick» не подходит или повторяется. Выбери профиль и поправь ник", "Profile ${profileName(name)} has an invalid or repeated nick, $nick. Pick the profile and fix the nick"), Aether.Bad)
				return
			}
		}
		run {
			val ready = game.prepare { say(it, Aether.Muted) }
			var started = 0
			for (name in all) {
				if (playing(name)) continue
				// one at a time: several games loading together starve each other
				if (started > 0) Thread.sleep(8000)
				say(tr("Запускаю: ${profileName(name)}", "Starting: ${profileName(name)}"), Aether.Muted)
				val shown = name == profile
				val process = launch(name, ready, null, shown)
				if (shown) ui { console.attach(process, name) }
				started++
			}
			if (started == 0) say(tr("Все профили уже запущены", "All profiles are already running"), Aether.Ok) else sayStarted(tr("Запущено игр: $started", "Games started: $started"), ready)
		}
	}

	/**
	 * Asks the game to close the way its own window button does, so the world and the settings are saved. A game that
	 * doesn't answer (still loading, or hung) is ended by force: at once on a second press, otherwise after a while.
	 * Returns the game's end to wait for, or null when it isn't running.
	 */
	fun stopGame(name: String = profile): Future<Int>? {
		val run = runs[name]
		if (run == null || !run.isAlive) {
			say(tr("Игра этого профиля не запущена", "This profile's game isn't running"), Aether.Muted)
			return null
		}
		// a round that plays itself is over together with the search
		if (searching && hunt?.profile == name && hunt?.played == false || frameRun?.profile == name) {
			cancel()
			return run.exit
		}
		closedOnPurpose.add(name)
		if (!stopping.add(name)) {
			run.handle.destroyForcibly()
			return run.exit
		}
		journal(name, "closed")
		say(tr("Закрываю игру: ${profileName(name)}", "Closing the game: ${profileName(name)}"), Aether.Muted)
		// a game ended by force would take itself back to the server on the next start
		run.exit.thenRun { runCatching { Files.deleteIfExists(installerOf(name).game().resolve("config/aether/session.json")) } }
		load { closeGame(run) }
		return run.exit
	}

	/** Asks a game to close and waits for it, then ends it by force; an interruption ends it at once. */
	internal fun closeGame(run: Run) {
		try {
			val asked = ProcessBuilder("taskkill", "/PID", run.handle.pid().toString())
				.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor() == 0
			// no window to ask yet: the game is only starting, there is nothing to save
			if (asked) run.exit.get(CLOSE_SECONDS, TimeUnit.SECONDS)
		} catch (e: TimeoutException) {
			// it hangs, or a world is taking too long
		} finally {
			if (run.isAlive) run.handle.destroyForcibly()
		}
	}

	// ---- profiles

	fun switchProfile(name: String) {
		if (busy || name == profile) return
		setPref("nick", profile, nick.trim())
		select(name)
		prefs.setProperty("profile", name)
		storePrefs()
		nick = pref("nick", name, "Player")
		catalog.forget()
		say(tr("Профиль: ${profileName(name)}. Моды, паки и параметры на вкладках теперь его", "Profile: ${profileName(name)}. Mods, packs and settings on the pages are now its own"), Aether.Muted)
		refresh()
	}

	fun newProfile(light: Boolean, source: String = profile) {
		val have = Installer.profiles()
		val base = if (light) tr("Твинк ", "Alt ") else tr("Профиль ", "Profile ")
		var n = 1
		while ("$base$n" in have) n++
		val name = "$base$n"
		val number = have.size + 2
		val baseNick = nick.trim().take(13)
		run {
			installer.createProfile(name, light, source) { say(it, Aether.Muted) }
			setPref("nick", name, "${baseNick}_$number")
			if (light) {
				setPref("memory", name, "1536")
				setPref("winW", name, "854")
				setPref("winH", name, "480")
			}
			setPref("fullscreen", name, "false")
			storePrefs()
			say(tr("Создан профиль «$name»", "Created profile $name") + (if (light) tr(": только клиент и моды на скорость, мало памяти, окно 854×480", ": only the client and performance mods, little memory, an 854×480 window") else tr(": копия модов и настроек «${profileName(source)}»", ": a copy of the mods and settings of ${profileName(source)}")) + tr(". Выбери его и проверь ник", ". Pick it and check the nick"), Aether.Ok)
		}
	}

	fun renameProfile(newName: String) {
		val from = profile
		// Windows leaves out dots at the end of a folder's name: the profile would be called what no folder is
		val to = newName.trim().trimEnd('.', ' ')
		if (from.isEmpty()) {
			say(tr("Основной профиль переименовать нельзя", "The main profile can't be renamed"), Aether.Muted)
			return
		}
		// Windows drops a dot at the end of a folder's name
		if (to.isEmpty() || to.endsWith('.') || to.contains(Regex("[\\\\/:*?\"<>|]")) || to == "Основной" || to == "Main" || to in Installer.profiles()) {
			say(tr("Имя пустое, занято или с символами, которых не бывает в именах папок", "The name is empty, taken, or has characters folder names can't have"), Aether.Bad)
			return
		}
		if (playing()) {
			say(tr("Сначала закрой игру этого профиля", "Close this profile's game first"), Aether.Bad)
			return
		}
		try {
			Installer.renameProfile(from, to)
		} catch (e: Exception) {
			fail(tr("Не удалось переименовать профиль", "Couldn't rename the profile"), e)
			return
		}
		moveSettings(from, to)
		select(to)
		prefs.setProperty("profile", to)
		storePrefs()
		say(tr("Профиль «$from» теперь называется «$to»", "Profile $from is now called $to"), Aether.Ok)
		refresh()
	}

	/** A profile's own launcher settings follow it to its new name. */
	private fun moveSettings(from: String, to: String) {
		for (k in prefs.stringPropertyNames().filter { it.endsWith("@$from") }) {
			prefs.setProperty(k.removeSuffix(from) + to, prefs.getProperty(k))
			prefs.remove(k)
		}
	}

	/** The launcher settings of a removed profile go with it when it is deleted. */
	internal fun forgetSettings(folder: String) {
		prefs.stringPropertyNames().filter { it.endsWith("@$folder") }.forEach(prefs::remove)
		storePrefs()
	}

	/** The profile's own launcher settings that travel with it in a profile file. */
	private val travel = listOf("memory", "winW", "winH", "fullscreen")

	fun exportProfile() {
		val name = profileName(profile)
		val dialog = FileDialog(window, tr("Сохранить профиль в файл", "Save profile to a file"), FileDialog.SAVE)
		dialog.file = name + ProfileFile.SUFFIX
		dialog.isVisible = true
		val file = dialog.file ?: return
		val target = Path.of(dialog.directory, if (file.endsWith(".zip")) file else file + ProfileFile.SUFFIX)
		val settings = travel.associateWith { pref(it, profile, "") }
		run {
			ProfileFile.export(installer, name, settings, target) { say(it, Aether.Muted) }
			say(tr("Профиль «$name» сохранён в $target (${Files.size(target) shr 20} МБ). Миры в файл не входят", "Profile $name saved to $target (${Files.size(target) shr 20} MB). Worlds aren't included"), Aether.Ok)
		}
	}

	/** Every profile in one file for another computer, with what [extras] names (see [Moving]). */
	fun saveEverything(extras: Set<String>) {
		if (playingCount > 0) {
			say(tr("Сначала закрой игры: они ещё пишут свои файлы", "Close the games first: they are still writing their files"), Aether.Bad)
			return
		}
		val dialog = FileDialog(window, tr("Сохранить всё в файл", "Save everything to a file"), FileDialog.SAVE)
		dialog.file = "Aether ${LocalDate.now()}${Moving.SUFFIX}"
		dialog.isVisible = true
		val file = dialog.file ?: return
		val target = Path.of(dialog.directory, if (file.endsWith(".zip")) file else file + Moving.SUFFIX)
		run {
			val all = profiles().map { profileName(it) to installerOf(it) }
			Moving.save(target, all, extras, { key, name -> prefs.getProperty(if (name == null) key else key(key, name)) }) { say(it, Aether.Muted) }
			say(tr("Всё сохранено в $target (${weight(Files.size(target))}). Паролей и аккаунтов в файле нет", "Everything saved to $target (${weight(Files.size(target))}). No passwords or accounts in it"), Aether.Ok)
		}
	}

	/** Unpacks a file with everything from another computer. Runs on a worker thread. */
	private fun takeEverything(from: Path) {
		if (playingCount > 0) throw IOException(tr("сначала закрой игры", "close the games first"))
		val got = Moving.take(from, installerOf("")) { say(it, Aether.Muted) }
		got.settings?.forEach(prefs::setProperty)
		for (one in got.profiles) one.settings.forEach { (key, value) -> if (value.isNotEmpty()) prefs.setProperty(key(key, one.name), value) }
		storePrefs()
		ui {
			Lang.load(prefs.getProperty("language"))
			select("")
		}
		val foreign = got.profiles.sumOf { it.unknown + it.refused }
		say(
			tr("Перенесено профилей: ${got.profiles.size}. ", "Profiles moved: ${got.profiles.size}. ") +
				(if (foreign == 0) "" else tr("Модов не с Modrinth: $foreign, они выключены. ", "Mods not from Modrinth: $foreign, they are turned off. ")) +
				tr("Войди в аккаунты заново", "Sign in to your accounts again"),
			if (foreign == 0) Aether.Ok else Aether.Bad,
		)
	}

	fun importProfile() {
		val dialog = FileDialog(window, tr("Файл профиля Aether", "Aether profile file"), FileDialog.LOAD)
		dialog.file = "*.zip"
		dialog.isVisible = true
		val file = Path.of(dialog.directory, dialog.file ?: return)
		run { if (Installer.kindOf(file) == Installer.Companion.Kind.Everything) takeEverything(file) else takeProfile(file) }
	}

	/** Unpacks a profile file next to the other profiles. Runs on a worker thread. */
	private fun takeProfile(from: Path) {
		val baseNick = nick.trim().take(13)
		val got = ProfileFile.importFrom(from, Installer.profiles()) { say(it, Aether.Muted) }
		got.settings.forEach { (k, v) -> if (k in travel && v.isNotEmpty()) setPref(k, got.name, v) }
		setPref("nick", got.name, "${baseNick}_${Installer.profiles().size + 1}")
		storePrefs()
		val foreign = got.unknown + got.refused
		if (foreign == 0) say(tr("Профиль «${got.name}» добавлен из файла. Выбери его и проверь ник", "Profile ${got.name} added from the file. Pick it and check the nick"), Aether.Ok)
		else say(tr("Профиль «${got.name}» добавлен. Не с Modrinth: $foreign", "Profile ${got.name} added. Not from Modrinth: $foreign") + if (got.unknown > 0) tr(", выключены на вкладке «Моды»", ", turned off on the Mods page") else tr(", не скачаны", ", not downloaded"), Aether.Bad)
	}

	fun removeProfile() {
		val name = profile
		if (name.isEmpty()) {
			say(tr("Основной профиль убрать нельзя", "The main profile can't be removed"), Aether.Muted)
			return
		}
		if (playing()) {
			say(tr("Сначала закрой игру этого профиля", "Close this profile's game first"), Aether.Bad)
			return
		}
		switchProfile("")
		run {
			// kept under the removed folder's name: a new profile may take this one's
			moveSettings(name, Installer.removeProfile(name))
			storePrefs()
			say(tr("Профиль «$name» убран", "Profile $name removed"), Aether.Ok)
		}
	}

	/** Brings a removed profile back, with the settings kept under its folder's name. */
	fun restoreProfile(removed: Installer.Companion.Removed) = run {
		val name = Installer.restoreProfile(removed)
		moveSettings(removed.folder.fileName.toString(), name)
		// removed before its settings were kept apart, and its name went to another profile since
		if (prefs.getProperty(key("nick", name)) == null) setPref("nick", name, "${nick.trim().take(13)}_${Installer.profiles().size + 1}")
		storePrefs()
		say(tr("Профиль «$name» снова здесь", "Profile $name is back"), Aether.Ok)
	}

	// ---- files from outside

	/** Adds files dropped on the window or picked in a dialog: each goes where its contents belong. */
	fun addFiles(files: List<Path>) = if (files.isEmpty() || !installed && files.none { Installer.kindOf(it) == Installer.Companion.Kind.Everything }) Unit else run {
		val refused = mutableListOf<String>()
		var added = ""
		var count = 0
		var tab: Tab? = null
		for (file in files) try {
			when (Installer.kindOf(file)) {
				Installer.Companion.Kind.Mod -> {
					added = installer.addMod(file).name
					tab = Tab.Mods
				}
				Installer.Companion.Kind.Pack -> {
					installer.addPack(file)
					added = file.fileName.toString()
					tab = Tab.Packs
				}
				Installer.Companion.Kind.Shader -> {
					installer.addShader(file)
					added = file.fileName.toString()
					tab = Tab.Shaders
				}
				Installer.Companion.Kind.Everything -> {
					takeEverything(file)
					added = file.fileName.toString()
					tab = Tab.Play
				}
				Installer.Companion.Kind.Profile -> {
					takeProfile(file)
					added = file.fileName.toString()
					tab = Tab.Play
				}
				null -> throw IOException(tr("${file.fileName}: не мод, не пак и не профиль", "${file.fileName} isn't a mod, a pack or a profile"))
			}
			count++
		} catch (e: FileSystemException) {
			// a running game keeps its files open
			refused.add(tr("${file.fileName}: закрой игру и попробуй снова", "${file.fileName}: close the game and try again"))
			record(e)
		} catch (e: IOException) {
			refused.add(e.message ?: e.toString())
		}
		when {
			refused.isNotEmpty() -> say((if (count > 0) tr("Добавлено: $count.  ", "Added: $count.  ") else "") + refused.joinToString(";  "), Aether.Bad)
			// a profile has already said what came with it
			tab == Tab.Play -> Unit
			count == 1 -> say(tr("Добавлено: $added", "Added: $added"), Aether.Ok)
			else -> say(tr("Добавлено файлов: $count", "Files added: $count"), Aether.Ok)
		}
		catalog.forget()
		tab?.let { ui { go(Nav(it)) } }
	}

	/** Mod files of a running game can't be moved; says so and returns true when it runs. */
	private fun modsLocked(): Boolean {
		if (!playing()) return false
		say(tr("Сначала закрой игру этого профиля", "Close this profile's game first"), Aether.Bad)
		return true
	}

	fun updateMods() {
		if (modsLocked()) return
		run {
			val n = installer.updateAll { say(it, Aether.Muted) }
			say(if (n == 0) tr("Все моды уже последних версий", "All mods are up to date") else tr("Обновлено модов: $n", "Mods updated: $n"), Aether.Ok)
		}
	}

	fun rollBackMods() {
		if (modsLocked()) return
		run {
			val n = installer.rollBack()
			say(tr("Прежние версии на месте: $n", "Previous versions are back: $n"), Aether.Ok)
		}
	}

	/** One recording per request: the switch in the settings turns itself off once it has been used. */
	private fun profileFile(name: String): Path? {
		if (!flag("profileNext")) return null
		prefs.setProperty("profileNext", "false")
		storePrefs()
		return try {
			val dir = Installer.home().resolve("profiles")
			Files.createDirectories(dir)
			val file = dir.resolve("profile-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm")) + ".jfr")
			say(tr("Идёт запись профиля. Поиграй 5–10 минут и закрой игру как обычно", "Recording a profile. Play for 5–10 minutes and close the game as usual"), Aether.Ok)
			recording = name to file
			file
		} catch (e: Exception) {
			fail(tr("Не удалось подготовить запись профиля", "Couldn't prepare the profile recording"), e)
			null
		}
	}

	/** Puts a shortcut to the launcher on the desktop. */
	fun shortcut() {
		try {
			val exe = Path.of(LauncherState::class.java.protectionDomain.codeSource.location.toURI()).parent.parent.resolve("Aether Launcher.exe")
			if (!Files.isRegularFile(exe)) {
				say(tr("Ярлык делается из установленного лаунчера (Aether Launcher.exe), а этот запущен иначе", "Shortcuts are made from the installed launcher (Aether Launcher.exe), and this one was started another way"), Aether.Bad)
				return
			}
			val script = "\$s = (New-Object -ComObject WScript.Shell).CreateShortcut([Environment]::GetFolderPath('Desktop') + '\\Aether Launcher.lnk'); " +
				"\$s.TargetPath = '${exe.toString().replace("'", "''")}'; \$s.WorkingDirectory = '${exe.parent.toString().replace("'", "''")}'; \$s.Save()"
			val process = ProcessBuilder("powershell", "-NoProfile", "-WindowStyle", "Hidden", "-Command", script).redirectErrorStream(true).start()
			load {
				val ok = process.waitFor() == 0
				say(if (ok) tr("Ярлык «Aether Launcher» лежит на рабочем столе", "The Aether Launcher shortcut is on the desktop") else tr("Не удалось создать ярлык", "Couldn't create the shortcut"), if (ok) Aether.Ok else Aether.Bad)
			}
		} catch (e: Exception) {
			fail(tr("Не удалось создать ярлык", "Couldn't create the shortcut"), e)
		}
	}

	// ---- when the game ends: did it end well

	fun ended(name: String, code: Int, startedAt: Long, output: String) {
		if (closedOnPurpose.remove(name)) {
			journal(name, "exit", "code" to code, "crashed" to false)
			say(tr("Игра закрыта", "Game closed"), Aether.Muted)
			return
		}
		val own = installerOf(name)
		val crash = crashReport(own, startedAt)
		if (code == 0 && crash == null) journal(name, "exit", "code" to 0, "crashed" to false)
		recording?.takeIf { it.first == name }?.second?.let { recorded ->
			if (!Files.isRegularFile(recorded)) return@let
			console.note(tr("Профиль записан: $recorded", "Profile recorded: $recorded"))
			recording = null
			if (code == 0 && crash == null) {
				say(tr("Профиль записан в папку profiles", "Profile recorded to the profiles folder"), Aether.Ok)
				return
			}
		}
		if (code == 0 && crash == null) {
			say(tr("Игра закрыта", "Game closed"), Aether.Muted)
			return
		}
		val crashedAt = crash?.toFile()?.lastModified() ?: System.currentTimeMillis()
		val problem = analyze(own, output, crash, own.game().resolve("logs").resolve("latest.log"), code)
			.copy(profile = name, late = playedFor(output, startedAt, crashedAt) > STEADY_MS, trace = traceOf(output, crash))
		journal(name, "exit", "code" to code, "crashed" to true, "why" to problem.title)
		console.problem = problem
		// another profile's crash waits on the Console page instead of taking the player there
		if (name == profile) go(Nav(Tab.Console))
		else say(tr("«${profileName(name)}» вылетел: причина на вкладке «Консоль»", "${profileName(name)} crashed: the cause is on the Console page"), Aether.Bad)
	}

	/** How long the game had been up, in its menu or in a world; nothing or less for one that was still loading. */
	private fun playedFor(output: String, startedAt: Long, crashedAt: Long): Long {
		// the end of a long session no longer has the line
		val longSession = crashedAt - startedAt - START_MINUTES * 60_000
		val (h, m, s) = UP_AT.find(output)?.destructured ?: return longSession
		val crash = Instant.ofEpochMilli(crashedAt).atZone(ZoneId.systemDefault()).toLocalTime().toSecondOfDay()
		return maxOf(longSession, Math.floorMod(crash - LocalTime.of(h.toInt(), m.toInt(), s.toInt()).toSecondOfDay(), 86_400) * 1000L)
	}

	/** The newest crash report the game or Java itself wrote since then. */
	internal fun crashReport(own: Installer, since: Long): Path? {
		var crash: Path? = null
		try {
			for (dir in listOf(own.game().resolve("crash-reports"), own.game())) {
				if (!Files.isDirectory(dir)) continue
				Files.list(dir).use { files ->
					for (f in files.toList()) {
						val n = f.fileName.toString()
						if (!(n.startsWith("crash-") || n.startsWith("hs_err_pid")) || !Files.isRegularFile(f)) continue
						val t = Files.getLastModifiedTime(f).toMillis()
						if (t >= since && (crash == null || t > Files.getLastModifiedTime(crash).toMillis())) crash = f
					}
				}
			}
		} catch (e: Exception) {
			record(e)
		}
		return crash
	}

	/** The lines of a crash that name code. The report's list of all the mods would name every one of them. */
	private fun traceOf(log: String, crash: Path?): String {
		val report = crash?.let { runCatching { Files.readString(it) }.getOrNull() }?.substringBefore("-- System Details --") ?: ""
		return (log.takeLast(200_000).lines() + report.lines())
			.filter { line -> line.trimStart().startsWith("at ") || listOf("Caused by", "/ERROR]", "Mixin").any { it in line } }
			.takeLast(1_500).joinToString("\n")
	}

	private fun sentence(text: String) = if (text.isEmpty() || text.last() in ".!?") text else "$text."

	/** Turns a log and a crash report into a readable cause. Known causes first, then the general case. */
	private fun analyze(own: Installer, log: String, crash: Path?, logFile: Path, code: Int): Problem {
		val report = crash?.let { runCatching { Files.readString(it) }.getOrNull() } ?: ""
		val all = "$log\n$report"
		val mods = own.list()
		var suspect: Installer.Mod? = null
		val named = Regex("Mixin apply for mod (\\S+) failed|from mod (\\S+?)[ ,)\\]]|provided by '(\\S+?)'")
		for (m in named.findAll(all)) {
			val id = m.groupValues.drop(1).first { it.isNotEmpty() }
			suspect = mods.firstOrNull { it.id == id && !it.isAether }
			if (suspect != null) break
		}
		// nothing named: the mod that was added or changed last is the usual culprit
		val newest = runCatching {
			mods.filter { !it.isAether && it.enabled }.maxByOrNull { Files.getLastModifiedTime(it.file).toMillis() }
				?.takeIf { Files.getLastModifiedTime(it.file).toMillis() >= System.currentTimeMillis() - 24 * 3600_000L }
		}.getOrNull()
		val recent = newest?.let { tr(" Последним менялся мод «${it.name}».", " The last mod changed was ${it.name}.") } ?: ""
		val blame = suspect?.let { tr(" Похоже, виноват мод «${it.name}».", " Looks like ${it.name} is to blame.") } ?: recent
		val file = crash ?: logFile

		if (listOf("Incompatible mods found", "Mod resolution failed", "Incompatible mod set").any { it in all }) {
			val tail = log.substring(maxOf(0, log.lastIndexOf("ncompatible mod")))
			val lines = Regex("(?m)^\\s+- (.+)$").findAll(tail).take(3).joinToString("  ") { it.groupValues[1].trim() }
			return Problem(tr("Моды не подходят друг к другу или к версии игры", "The mods don't fit each other or the game version"), lines.ifEmpty { tr("Подробности в консоли.", "Details in the console.") } + tr(" Нажми «Зависимости» на вкладке «Моды» или выключи лишний мод.", " Press Dependencies on the Mods page or turn off the extra mod."), suspect, file)
		}
		if ("OutOfMemoryError" in all) return Problem(tr("Игре не хватило памяти", "The game ran out of memory"), tr("Добавь памяти на вкладке «Параметры» и запусти снова.", "Add memory on the Settings page and start again."), suspect, file)
		if (crash != null) {
			val what = Regex("(?m)^Description: (.+)$").find(report)?.groupValues?.get(1)?.trim() ?: tr("ошибка в Java", "a Java error")
			val why = Regex("(?m)^([\\w.$]+(?:Exception|Error)[^\\r\\n]*)$").find(report)?.groupValues?.get(1)?.trim() ?: ""
			return Problem(tr("Игра вылетела: $what", "The game crashed: $what"), sentence(why) + blame, suspect ?: newest, file, unsure = suspect == null)
		}
		val error = log.lastIndexOf("/ERROR]")
		if (error >= 0) {
			val end = log.indexOf('\n', error).let { if (it < 0) log.length else it }
			return Problem(tr("Игра завершилась с ошибкой", "The game ended with an error"), sentence(log.substring(error + 8, end).trim()) + blame, suspect ?: newest, file, unsure = suspect == null)
		}
		return Problem(tr("Игра закрылась с кодом $code", "The game closed with code $code"), tr("Ошибки в выводе нет: игру закрыли принудительно или её остановила сама Java.$recent", "No error in the output: the game was force-closed or Java itself stopped it.$recent"), newest, file, unsure = true)
	}

	/** Saves a part of a replay as a clip of its own and goes back to the gallery, where it comes first. */
	fun cutReplay(file: Path, from: Double, to: Double) = run {
		val saved = Replays.cut(file, from, to)
		say(tr("Сохранено: ${saved.fileName}", "Saved: ${saved.fileName}"), Aether.Ok)
		ui {
			replaysShown = true
			if (nav.replay == file) go(Nav(Tab.Shots))
		}
	}

	/** Saves an edited screenshot as a copy and goes back to the gallery, where it comes first. */
	fun savePicture(file: Path, picture: BufferedImage, touches: List<Touch>) = run {
		val saved = Retouch.save(file, picture, touches)
		say(tr("Сохранено: ${saved.fileName}", "Saved: ${saved.fileName}"), Aether.Ok)
		refresh()
		ui {
			replaysShown = false
			if (nav.picture == file) go(Nav(Tab.Shots))
		}
	}

	fun open(dir: Path) {
		try {
			Desktop.getDesktop().open(dir.toFile())
		} catch (e: Exception) {
			say(tr("Не удалось открыть папку", "Couldn't open the folder"), Aether.Bad)
		}
	}

	fun browse(url: String) {
		try {
			Desktop.getDesktop().browse(URI.create(url))
		} catch (e: Exception) {
			say(tr("Открой в браузере: $url", "Open in a browser: $url"), Aether.Muted)
		}
	}

	/** Installs a mod, resource pack or shader from Modrinth. */
	fun fetchProject(id: String, name: String, kind: String, done: () -> Unit = {}) = run {
		val ok = when (kind) {
			"mod" -> installer.installMod(id) { say(it, Aether.Muted) }
			"shader" -> installer.installShader(id) { say(it, Aether.Muted) }
			else -> installer.installPack(id) { say(it, Aether.Muted) }
		}
		val next = when (kind) {
			"mod" -> ""
			"shader" -> tr(". Включается в игре: Настройки → Графика → Шейдеры", ". Turn it on in game: Options → Video Settings → Shader Packs")
			else -> tr(". Включи его на вкладке «Ресурспаки»", ". Turn it on on the Resource Packs page")
		}
		say(if (ok) tr("Установлен: $name$next", "Installed: $name$next") else tr("У «$name» нет сборки для ${ver.mc}", "$name has no build for ${ver.mc}"), if (ok) Aether.Ok else Aether.Bad)
		catalog.forget()
		if (ok) ui(done)
	}

	companion object {
		/** The file in a game folder that keeps that game in eco mode (see EcoMode in the client). */
		const val ECO_FLAG = "aether-eco"

		/** How long a game gets to save and close by itself; a big world takes a few seconds. */
		private const val CLOSE_SECONDS = 20L

		/** The line of the game's log that comes when everything is loaded, with its time. */
		private val UP_AT = Regex("(?m)^\\[(\\d\\d):(\\d\\d):(\\d\\d)].*(?:${UP.joinToString("|")})")

		/** One line in launcher.log. */
		fun note(text: String) = write("${LocalDateTime.now().withNano(0)} $text")

		fun record(e: Throwable) {
			val text = StringWriter().also { e.printStackTrace(PrintWriter(it)) }
			write("${LocalDateTime.now().withNano(0)} $text")
		}

		private fun write(line: String) {
			runCatching {
				Files.createDirectories(Installer.home())
				Files.writeString(Installer.home().resolve("launcher.log"), line + System.lineSeparator(), StandardOpenOption.CREATE, StandardOpenOption.APPEND)
			}
		}
	}
}
