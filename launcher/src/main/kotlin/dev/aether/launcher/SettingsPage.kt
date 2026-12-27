package dev.aether.launcher

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val SIZE = Regex("\\d{3,5}")

private class Switch(val name: String, val label: String, val default: Boolean)

@Composable
fun SettingsPage(state: LauncherState) {
	val profile = state.profile
	var memory by remember(profile) { mutableLongStateOf(state.pref("memory", profile, Installer.defaultMemoryMb().toString()).toLong()) }
	var winW by remember(profile) { mutableStateOf(state.pref("winW", profile, "")) }
	var winH by remember(profile) { mutableStateOf(state.pref("winH", profile, "")) }
	var fullscreen by remember(profile) { mutableStateOf(state.pref("fullscreen", profile, "false") == "true") }
	var jvm by remember { mutableStateOf(state.prefs.getProperty("jvmArgs", Installer.DEFAULT_JVM)) }
	val total = Installer.totalMemoryMb()
	/** Every change is kept at once; own is a value of the chosen profile, the rest is shared. */
	fun keep(name: String, value: String, own: Boolean = false) {
		if (own) state.setPref(name, profile, value) else state.prefs.setProperty(name, value)
		state.storePrefs()
	}

	fun setMemory(mb: Long) {
		memory = mb.coerceIn(1024, total / 512 * 512 - 1024)
		keep("memory", memory.toString(), own = true)
	}

	fun sizeFits(w: String, h: String) = w.isBlank() && h.isBlank() || SIZE.matches(w.trim()) && SIZE.matches(h.trim())
	fun resize(w: String, h: String) {
		winW = w
		winH = h
		if (!sizeFits(w, h)) return
		keep("winW", w.trim(), own = true)
		keep("winH", h.trim(), own = true)
	}

	// half a size can't be kept: once the fields are left the last whole one comes back, since erasing "1280" had kept "128"
	var whole by remember(profile) { mutableStateOf<Pair<String, String>?>(null) }
	DisposableEffect(profile) {
		onDispose {
			val (w, h) = whole ?: return@onDispose
			if (sizeFits(winW, winH)) return@onDispose
			resize(w, h)
			state.say(tr("Размер окна не сохранён: нужны два числа, например 1280 и 720", "Window size not saved: it takes two numbers, like 1280 and 720"), Aether.Bad)
		}
	}
	val sizeField = Modifier.onFocusChanged {
		if (it.isFocused && sizeFits(winW, winH)) whole = winW to winH
	}

	Box(Modifier.fillMaxSize()) {
		val heading = Aether.bold(12.sp, Aether.Muted)
		val note = Aether.body(12.5.sp, Aether.Muted)
		Text(state.titled(tr("Память", "Memory")), heading, Modifier.at(30, 12))
		AetherButton("-", Kind.Glass, Modifier.at(28, 38, 40, 36)) { setMemory(memory - 512) }
		Text(tr("$memory МБ", "$memory MB"), Aether.bold(15.sp).copy(textAlign = TextAlign.Center), Modifier.at(68, 46).width(122.dp))
		AetherButton("+", Kind.Glass, Modifier.at(190, 38, 40, 36)) { setMemory(memory + 512) }
		Text(tr("из $total МБ", "of $total MB"), note, Modifier.at(246, 47))

		Text(tr("Язык", "Language"), heading, Modifier.at(PW - 28 - 200, 12))
		listOf(false to "Русский", true to "English").forEachIndexed { i, (english, name) ->
			AetherButton(name, Kind.Chip, Modifier.at(PW - 28 - 200 + i * 104, 40, 96, 32), selected = Lang.english == english) {
				Lang.english = english
				state.prefs.setProperty("language", Lang.code)
				state.storePrefs()
			}
		}

		Text(tr("Версия", "Version"), heading, Modifier.at(PW - 28 - 200, 102))
		Text(tr("Лаунчер ", "Launcher ") + (Updater.current ?: "dev") + tr("  ·  клиент ", "  ·  client ") + (Updater.client ?: "?"), note, Modifier.at(PW - 28 - 200, 128))

		Text(state.titled(tr("Окно игры", "Game window")), heading, Modifier.at(30, 102))
		Field(winW, { resize(it, winH) }, tr("ширина", "width"), sizeField.at(28, 128, 96, 36))
		Text("×", note, Modifier.at(133, 137))
		Field(winH, { resize(winW, it) }, tr("высота", "height"), sizeField.at(150, 128, 96, 36))
		Toggle(fullscreen, Modifier.at(274, 136)) {
			fullscreen = it
			keep("fullscreen", it.toString(), own = true)
		}
		Text(tr("Полный экран", "Fullscreen"), note, Modifier.at(318, 137))

		Text(tr("Аргументы Java", "Java arguments"), heading, Modifier.at(30, 208))
		Field(jvm, {
			jvm = it
			keep("jvmArgs", it.trim())
		}, tr("аргументы Java", "Java arguments"), Modifier.at(28, 234, PW - 56, 36))

		listOf(
			Switch("closeAfterLaunch", tr("Закрывать лаунчер после запуска", "Close the launcher after starting"), false),
			Switch("priority", tr("Высокий приоритет игры", "High game priority"), true),
			Switch("profileNext", tr("Записать профиль производительности", "Record a performance profile"), false),
			Switch("discord", tr("Статус в Discord", "Discord status"), true),
			Switch("tray", tr("Сворачивать в трей", "Minimize to tray"), true),
		).forEachIndexed { i, switch ->
			var on by remember(switch.name) { mutableStateOf(state.flag(switch.name, switch.default)) }
			Toggle(on, Modifier.at(28, 296 + i * 30)) {
				on = it
				keep(switch.name, it.toString())
			}
			Text(switch.label, note, Modifier.at(72, 297 + i * 30))
		}
		if (Winter.season) {
			Toggle(Winter.wanted, Modifier.at(PW - 28 - 200, 296)) {
				Winter.wanted = it
				keep("winter", it.toString())
			}
			Text(tr("Зима", "Winter"), note, Modifier.at(PW - 28 - 156, 297))
		}
		AetherButton(tr("По умолчанию", "Defaults"), Kind.Glass, Modifier.at(28, 458, 140, 36)) {
			setMemory(Installer.defaultMemoryMb())
			jvm = Installer.DEFAULT_JVM
			keep("jvmArgs", jvm)
		}
		AetherButton(tr("Место на диске", "Disk space"), Kind.Glass, Modifier.at(PW - 28 - 428 - 158, 458, 150, 36)) { state.go(Nav(Tab.Settings, space = true)) }
		AetherButton(tr("Открыть папку лаунчера", "Open launcher folder"), Kind.Glass, Modifier.at(PW - 28 - 428, 458, 210, 36)) { state.open(Installer.home()) }
		AetherButton(tr("Ярлык на рабочем столе", "Desktop shortcut"), Kind.Glass, Modifier.at(PW - 28 - 210, 458, 210, 36)) { state.shortcut() }
	}
}
