package dev.aether.launcher

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SettingsPage(state: LauncherState) {
	val profile = state.profile
	var memory by remember(profile) { mutableLongStateOf(state.pref("memory", profile, Installer.defaultMemoryMb().toString()).toLong()) }
	var winW by remember(profile) { mutableStateOf(state.pref("winW", profile, "")) }
	var winH by remember(profile) { mutableStateOf(state.pref("winH", profile, "")) }
	var fullscreen by remember(profile) { mutableStateOf(state.pref("fullscreen", profile, "false") == "true") }
	var jvm by remember { mutableStateOf(state.prefs.getProperty("jvmArgs", Installer.DEFAULT_JVM)) }
	var closeAfter by remember { mutableStateOf(state.flag("closeAfterLaunch")) }
	var priority by remember { mutableStateOf(state.flag("priority", true)) }
	var record by remember { mutableStateOf(state.flag("profileNext")) }
	var discord by remember { mutableStateOf(state.flag("discord", true)) }
	var tray by remember { mutableStateOf(state.flag("tray", true)) }
	val total = Installer.totalMemoryMb()
	fun step(delta: Int) {
		memory = (memory + delta).coerceIn(1024, total / 512 * 512 - 1024)
	}

	fun save() {
		val w = winW.trim()
		val h = winH.trim()
		if (!(w.isEmpty() && h.isEmpty()) && !(w.matches(Regex("\\d{3,5}")) && h.matches(Regex("\\d{3,5}")))) {
			state.say(tr("Размер окна: два числа, например 1280 и 720, или оставь оба поля пустыми", "Window size: two numbers, like 1280 and 720, or leave both empty"), Aether.Bad)
			return
		}
		state.setPref("memory", profile, memory.toString())
		state.prefs.setProperty("jvmArgs", jvm.trim())
		state.setPref("winW", profile, w)
		state.setPref("winH", profile, h)
		state.setPref("fullscreen", profile, fullscreen.toString())
		state.prefs.setProperty("closeAfterLaunch", closeAfter.toString())
		state.prefs.setProperty("priority", priority.toString())
		state.prefs.setProperty("profileNext", record.toString())
		state.prefs.setProperty("discord", discord.toString())
		state.prefs.setProperty("tray", tray.toString())
		state.storePrefs()
		state.say(tr("Параметры сохранены для профиля «${state.profileName(profile)}». Применятся при следующем запуске игры", "Settings saved for profile ${state.profileName(profile)}. They apply the next time the game starts"), Aether.Ok)
	}

	Box(Modifier.fillMaxSize()) {
		val heading = Aether.bold(12.sp, Aether.Muted)
		val note = Aether.body(12.5.sp, Aether.Muted)
		Text(state.titled(tr("Память", "Memory")), heading, Modifier.at(30, 12))
		AetherButton("-", Kind.Glass, Modifier.at(28, 38, 40, 36)) { step(-512) }
		Text(tr("$memory МБ", "$memory MB"), Aether.bold(15.sp).copy(textAlign = TextAlign.Center), Modifier.at(68, 46).width(122.dp))
		AetherButton("+", Kind.Glass, Modifier.at(190, 38, 40, 36)) { step(512) }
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
		Field(winW, { winW = it }, tr("ширина", "width"), Modifier.at(28, 128, 96, 36))
		Text("×", note, Modifier.at(133, 137))
		Field(winH, { winH = it }, tr("высота", "height"), Modifier.at(150, 128, 96, 36))
		Toggle(fullscreen, Modifier.at(274, 136)) { fullscreen = it }
		Text(tr("Полный экран", "Fullscreen"), note, Modifier.at(318, 137))

		Text(tr("Аргументы Java", "Java arguments"), heading, Modifier.at(30, 208))
		Field(jvm, { jvm = it }, tr("аргументы Java", "Java arguments"), Modifier.at(28, 234, PW - 56, 36))

		listOf(
			Triple(tr("Закрывать лаунчер после запуска", "Close the launcher after starting"), closeAfter) { on: Boolean -> closeAfter = on },
			Triple(tr("Высокий приоритет игры", "High game priority"), priority) { on: Boolean -> priority = on },
			Triple(tr("Записать профиль производительности", "Record a performance profile"), record) { on: Boolean -> record = on },
			Triple(tr("Статус в Discord", "Discord status"), discord) { on: Boolean -> discord = on },
			Triple(tr("Сворачивать в трей", "Minimize to tray"), tray) { on: Boolean -> tray = on },
		).forEachIndexed { i, (label, on, set) ->
			Toggle(on, Modifier.at(28, 296 + i * 30)) { set(it) }
			Text(label, note, Modifier.at(72, 297 + i * 30))
		}
		AetherButton(tr("Сохранить", "Save"), Kind.Primary, Modifier.at(28, 456, 150, 40)) { save() }
		AetherButton(tr("По умолчанию", "Defaults"), Kind.Glass, Modifier.at(188, 458, 140, 36)) {
			memory = Installer.defaultMemoryMb()
			jvm = Installer.DEFAULT_JVM
		}
		AetherButton(tr("Открыть папку лаунчера", "Open launcher folder"), Kind.Glass, Modifier.at(PW - 28 - 428, 458, 210, 36)) { state.open(Installer.home()) }
		AetherButton(tr("Ярлык на рабочем столе", "Desktop shortcut"), Kind.Glass, Modifier.at(PW - 28 - 210, 458, 210, 36)) { state.shortcut() }
	}
}
