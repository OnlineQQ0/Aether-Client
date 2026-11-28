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
			state.say("Размер окна: два числа, например 1280 и 720, или оставь оба поля пустыми", Aether.Bad)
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
		state.say("Параметры сохранены для профиля «${state.profileName(profile)}». Применятся при следующем запуске игры", Aether.Ok)
	}

	Box(Modifier.fillMaxSize()) {
		val heading = Aether.bold(12.sp, Aether.Muted)
		val note = Aether.body(12.5.sp, Aether.Muted)
		Text(state.titled("Память"), heading, Modifier.at(30, 12))
		AetherButton("-", Kind.Glass, Modifier.at(28, 38, 40, 36)) { step(-512) }
		Text("$memory МБ", Aether.bold(15.sp).copy(textAlign = TextAlign.Center), Modifier.at(68, 46).width(122.dp))
		AetherButton("+", Kind.Glass, Modifier.at(190, 38, 40, 36)) { step(512) }
		Text("из $total МБ", note, Modifier.at(246, 47))

		Text(state.titled("Окно игры"), heading, Modifier.at(30, 102))
		Field(winW, { winW = it }, "ширина", Modifier.at(28, 128, 96, 36))
		Text("×", note, Modifier.at(133, 137))
		Field(winH, { winH = it }, "высота", Modifier.at(150, 128, 96, 36))
		Toggle(fullscreen, Modifier.at(274, 136)) { fullscreen = it }
		Text("Полный экран", note, Modifier.at(318, 137))

		Text("Аргументы Java", heading, Modifier.at(30, 208))
		Field(jvm, { jvm = it }, "аргументы Java", Modifier.at(28, 234, PW - 56, 36))

		listOf(
			Triple("Закрывать лаунчер после запуска", closeAfter) { on: Boolean -> closeAfter = on },
			Triple("Высокий приоритет игры", priority) { on: Boolean -> priority = on },
			Triple("Записать профиль производительности", record) { on: Boolean -> record = on },
			Triple("Статус в Discord", discord) { on: Boolean -> discord = on },
			Triple("Сворачивать в трей", tray) { on: Boolean -> tray = on },
		).forEachIndexed { i, (label, on, set) ->
			Toggle(on, Modifier.at(28, 296 + i * 30)) { set(it) }
			Text(label, note, Modifier.at(72, 297 + i * 30))
		}
		AetherButton("Сохранить", Kind.Primary, Modifier.at(28, 456, 150, 40)) { save() }
		AetherButton("По умолчанию", Kind.Glass, Modifier.at(188, 458, 140, 36)) {
			memory = Installer.defaultMemoryMb()
			jvm = Installer.DEFAULT_JVM
		}
		AetherButton("Открыть папку лаунчера", Kind.Glass, Modifier.at(PW - 28 - 428, 458, 210, 36)) { state.open(Installer.home()) }
		AetherButton("Ярлык на рабочем столе", Kind.Glass, Modifier.at(PW - 28 - 210, 458, 210, 36)) { state.shortcut() }
	}
}
