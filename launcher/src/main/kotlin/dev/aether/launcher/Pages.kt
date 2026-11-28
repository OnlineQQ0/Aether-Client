package dev.aether.launcher

import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Where a list page's rows start; above them sit the page's buttons and its title. */
const val LIST_Y = 76

/** The page's title: what is there, with a count when it helps. */
@Composable
fun PageTitle(text: String) = Text(text, Aether.bold(11.5.sp, Aether.Muted), Modifier.at(30, 51))

/** A scrolling list of rows with a slim scrollbar, filling the rest of the page. */
@Composable
fun RowList(top: Int = LIST_Y, list: LazyListState = rememberLazyListState(), content: LazyListScope.() -> Unit) {
	Box(Modifier.at(28, top, PW - 48, PH - top - 44)) {
		LazyColumn(Modifier.fillMaxSize().padding(end = 14.dp), list, verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
		CompositionLocalProvider(LocalScrollbarStyle provides SlimScrollbar) {
			VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
		}
	}
}

@Composable
private fun Small(text: String, enabled: Boolean = true, width: Int = 80, onClick: () -> Unit) =
	AetherButton(text, Kind.Glass, Modifier.size(width.dp, 28.dp), enabled, onClick = onClick)

@Composable
fun PlayPage(state: LauncherState) {
	val installed = state.installed
	val playing = remember(state.revision, state.profile) { state.playing() }
	var renaming by remember { mutableStateOf(false) }
	var newName by remember { mutableStateOf("") }
	Box(Modifier.fillMaxSize()) {
		if (installed) {
			Row(Modifier.at(24, 31), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
				val profiles = remember(state.revision) { state.profiles() }
				profiles.forEach { name ->
					val live = remember(state.revision, name) { state.playing(name) }
					val eco = remember(state.revision, name) { live && state.eco(name) }
					AetherButton(state.profileName(name), Kind.Chip, Modifier.height(30.dp).padding(horizontal = 0.dp), selected = name == state.profile, live = live, eco = eco) {
						renaming = false
						state.switchProfile(name)
					}
				}
			}
			MenuButton("Профиль", {
				buildList {
					if (state.playing()) {
						val eco = state.eco()
						add(MenuItem(if (eco) "Выключить эко" else "Эко-режим") { state.setEco(!eco) })
					}
					if (state.playingCount > 1 || state.playingCount == 1 && !state.playing()) {
						val all = state.allEco()
						add(MenuItem(if (all) "Выключить эко всем" else "Эко для всех") { state.setEcoAll(!all) })
					}
					add(MenuItem("Новый — копия этого", !state.busy) { state.newProfile(false) })
					add(MenuItem("Новый — лёгкий", !state.busy) { state.newProfile(true) })
					if (state.profile.isNotEmpty()) add(MenuItem("Переименовать", !state.busy) {
						newName = state.profile
						renaming = true
					})
					add(MenuItem("Сохранить в файл", !state.busy) { state.exportProfile() })
					add(MenuItem("Добавить из файла", !state.busy) { state.importProfile() })
					if (state.profile.isNotEmpty()) add(MenuItem("Убрать", !state.busy) { state.removeProfile() })
				}
			}, Modifier.at(28, 70, 120, 32), !state.busy)
			if (remember(state.revision) { Installer.profiles().isNotEmpty() }) {
				AetherButton("Запустить все", Kind.Glass, Modifier.at(154, 70, 132, 32), !state.busy) { state.playAll() }
			}
			if (renaming) {
				Field(newName, { newName = it }, "Новое имя профиля", Modifier.at(28, 112, 300, 36)) {
					renaming = false
					state.renameProfile(newName)
				}
				AetherButton("Сохранить", Kind.Glass, Modifier.at(336, 114, 116, 32)) {
					renaming = false
					state.renameProfile(newName)
				}
				AetherButton("Отмена", Kind.Glass, Modifier.at(458, 114, 100, 32)) { renaming = false }
			} else {
				val guard = remember(state.revision, state.profile) { state.guarded() }
				val auto = remember(state.revision, state.profile) { state.autostarts() }
				Toggle(guard, Modifier.at(PW - 290, 76)) { state.setFlagFor("guard", it) }
				Text("Сторож", Aether.body(12.5.sp, Aether.Muted), Modifier.at(PW - 246, 77))
				Toggle(auto, Modifier.at(PW - 160, 76)) { state.setFlagFor("autostart", it) }
				Text("Автозапуск", Aether.body(12.5.sp, Aether.Muted), Modifier.at(PW - 116, 77))
			}
		}

		val showSource = !installed && state.sources.isNotEmpty()
		val base = PH - if (showSource) 244 else 194
		Text("Aether Client", Aether.title(50.sp), Modifier.at(26, base - 52))
		Text("Minecraft ${state.ver.mc}", Aether.body(14.sp, Aether.Muted), Modifier.at(29, base + 12))
		if (installed && state.signInHint.isNotEmpty()) Text(state.signInHint, Aether.body(12.5.sp, Aether.Dim), Modifier.at(29, base + 36))

		if (showSource) {
			val from = state.sources.getOrNull(state.source)?.let { "«$it»" } ?: "не переносить"
			AetherButton("Перенести моды и настройки из Prism:  $from", Kind.Glass, Modifier.at(28, PH - 152, 460, 34), !state.busy) { state.nextSource() }
		}
		when {
			!installed -> AetherButton("Установить", Kind.Primary, Modifier.at(28, PH - 104, 196, 48), !state.busy) { state.install() }
			playing -> AetherButton("Остановить", Kind.Primary, Modifier.at(28, PH - 104, 196, 48)) { state.stopGame() }
			else -> AetherButton("Играть", Kind.Primary, Modifier.at(28, PH - 104, 196, 48), !state.busy) { state.play() }
		}
		if (installed) {
			Field(state.nick, { state.nick = it }, "Ник", Modifier.at(236, PH - 98, 176, 36))
			AetherButton("Ускорение", Kind.Glass, Modifier.at(420, PH - 98, 124, 36), !state.busy) { state.boost() }
			AetherButton("Папка игры", Kind.Glass, Modifier.at(552, PH - 98, 124, 36)) { state.open(state.installer.game()) }
		}
	}
}

@Composable
fun ModsPage(state: LauncherState) {
	var filter by remember { mutableStateOf("") }
	// read off the UI thread: dozens of jar files would hold the page change back by a fifth of a second
	val mods by produceState(state.shownMods, state.revision, state.profile) {
		value = withContext(Dispatchers.IO) { state.installer.list() }
		state.shownMods = value
	}
	Box(Modifier.fillMaxSize()) {
		Field(filter, { filter = it }, "Фильтр по названию", Modifier.at(28, 4, PW - 56 - 264, 36))
		AetherButton("Обновить всё", Kind.Glass, Modifier.at(PW - 28 - 256, 4, 124, 36), !state.busy) {
			state.run {
				val n = state.installer.updateAll { state.say(it, Aether.Muted) }
				state.say(if (n == 0) "Все моды уже последних версий" else "Обновлено модов: $n. Старые файлы лежат в папке aether-backup", Aether.Ok)
			}
		}
		AetherButton("Зависимости", Kind.Glass, Modifier.at(PW - 28 - 124, 4, 124, 36), !state.busy) {
			state.run {
				val added = state.installer.installDependencies { state.say(it, Aether.Muted) }
				state.say(if (added == 0) "Все зависимости на месте" else "Докачано зависимостей: $added", Aether.Ok)
			}
		}
		PageTitle(state.titled("Моды  ·  ${mods.size}"))
		val shown = mods.filter { filter.isBlank() || it.name.lowercase().contains(filter.trim().lowercase()) }
		RowList {
			items(shown.size, key = { shown[it].file.toString() }) { i ->
				val mod = shown[i]
				if (mod.isAether) {
					ListRow(mod.name, "Клиент. Обновляется лаунчером", active = mod.enabled)
					return@items
				}
				ListRow(mod.name, mod.description, active = mod.enabled, onClick = { about(state, mod) }) {
					Small("Версии") { state.go(Nav(Tab.Mods, versionsOf = mod)) }
					Toggle(mod.enabled) {
						try {
							Installer.toggle(mod)
							if (state.playing()) state.say("Игра запущена: мод включится или выключится после её перезапуска", Aether.Muted)
						} catch (e: Exception) {
							// a running game keeps its mod files open, so Windows refuses to rename them
							state.say(if (state.playing()) "Закрой игру, чтобы переключить ${mod.name}" else "Не удалось переключить ${mod.name}", Aether.Bad)
						}
						state.refresh()
					}
				}
			}
		}
	}
}

/** Opens the Modrinth page of an installed mod. */
private fun about(state: LauncherState, mod: Installer.Mod) {
	state.say("Ищу «${mod.name}» на Modrinth…", Aether.Muted)
	state.load {
		val version = Modrinth.identify(mod.file)
		if (version == null) state.say("«${mod.name}» нет на Modrinth, страницы для него нет", Aether.Muted)
		else javax.swing.SwingUtilities.invokeLater {
			state.say("", Aether.Muted)
			state.go(Nav(Tab.Mods, project = version.project))
		}
	}
}

/** The builds of one installed mod, so a specific one can be put in. */
@Composable
fun VersionsPage(state: LauncherState, mod: Installer.Mod) {
	val versions = remember(mod) { mutableStateListOf<Modrinth.Version>() }
	var current by remember(mod) { mutableStateOf<Modrinth.Version?>(null) }
	LaunchedEffect(mod) {
		state.load {
			val found = Modrinth.identify(mod.file)
			if (found == null) {
				state.say("«${mod.name}» нет на Modrinth, версии для него недоступны", Aether.Muted)
				return@load
			}
			val list = Modrinth.versions(found.project, state.ver.mc, "fabric")
			javax.swing.SwingUtilities.invokeLater {
				current = found
				versions.addAll(list)
			}
		}
	}
	Box(Modifier.fillMaxSize()) {
		PageTitle("Версии «${mod.name}»")
		RowList {
			item { ListRow("К списку модов", "Или боковая кнопка мыши «назад»") { AetherButton("Назад", Kind.Glass, Modifier.size(104.dp, 30.dp)) { state.back() } } }
			items(versions.size) { i ->
				val version = versions[i]
				val now = current?.sha1.equals(version.sha1, ignoreCase = true)
				ListRow(version.number, "вышла ${version.date.take(10)}  ·  ${version.filename}") {
					AetherButton(if (now) "Стоит сейчас" else "Поставить", Kind.Glass, Modifier.size(116.dp, 30.dp), !now && !state.busy) {
						state.run {
							state.installer.replace(mod, version) { state.say(it, Aether.Muted) }
							state.installer.installDependencies { state.say(it, Aether.Muted) }
							state.say("${mod.name}: поставлена версия ${version.number}. Прежний файл в папке aether-backup", Aether.Ok)
							javax.swing.SwingUtilities.invokeLater { state.back() }
						}
					}
				}
			}
		}
	}
}

@Composable
fun CatalogPage(state: LauncherState) {
	val catalog = state.catalog
	LaunchedEffect(Unit) { catalog.open() }
	val list = rememberLazyListState()
	val nearEnd by remember { derivedStateOf { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.layoutInfo.totalItemsCount - 6 } }
	LaunchedEffect(nearEnd) { if (nearEnd && catalog.hits.isNotEmpty()) catalog.nearEnd() }
	val installedNow = remember { mutableStateListOf<String>() }
	Box(Modifier.fillMaxSize()) {
		listOf("mod" to "Моды", "resourcepack" to "Ресурспаки", "shader" to "Шейдеры").forEachIndexed { i, (kind, name) ->
			AetherButton(name, Kind.Chip, Modifier.at(listOf(28, 102, 214)[i], 7, listOf(70, 108, 92)[i], 30), selected = catalog.kind == kind) {
				catalog.kind = kind
				catalog.open()
			}
		}
		Field(catalog.query, { catalog.query = it }, "Поиск", Modifier.at(318, 4, PW - 28 - 318, 36)) { catalog.open() }
		PageTitle(catalog.title)
		RowList(list = list) {
			items(catalog.hits.size, key = { catalog.hits[it].id }) { i ->
				val hit = catalog.hits[i]
				val have = catalog.have?.contains(hit.id) == true || hit.id in installedNow
				ListRow(hit.title, "${downloads(hit.downloads)} загрузок  ·  ${hit.description}", hit.icon, wrap = true, onClick = { state.go(Nav(Tab.Catalog, project = hit.id)) }) {
					AetherButton(if (have) "Установлен" else "Установить", Kind.Glass, Modifier.size(104.dp, 30.dp), !have && !state.busy) {
						state.fetchProject(hit.id, hit.title, catalog.kind) { installedNow.add(hit.id) }
					}
				}
			}
		}
	}
}

private fun chooseFile(state: LauncherState, title: String): Path? {
	val dialog = FileDialog(state.window, title, FileDialog.LOAD)
	dialog.file = "*.zip"
	dialog.isVisible = true
	val file = dialog.file ?: return null
	return Path.of(dialog.directory, file)
}

@Composable
fun PacksPage(state: LauncherState) {
	val packs = remember(state.revision, state.profile) { state.installer.packs() }
	Box(Modifier.fillMaxSize()) {
		AetherButton("Добавить файл", Kind.Glass, Modifier.at(28, 4, 140, 36), !state.busy) {
			val file = chooseFile(state, "Ресурспак (.zip)") ?: return@AetherButton
			try {
				state.installer.addPack(file)
				state.say("Добавлен: ${file.fileName}. Включи его переключателем", Aether.Ok)
			} catch (e: Exception) {
				state.say("Не удалось добавить файл", Aether.Bad)
			}
			state.refresh()
		}
		AetherButton("Найти новые", Kind.Glass, Modifier.at(176, 4, 130, 36)) {
			state.catalog.kind = "resourcepack"
			state.go(Nav(Tab.Catalog))
		}
		AetherButton("Папка", Kind.Glass, Modifier.at(314, 4, 90, 36)) { state.open(state.installer.packsDir()) }
		PageTitle(state.titled("Ресурспаки  ·  ${packs.size}"))
		RowList {
			items(packs.size) { i ->
				val pack = packs[i]
				ListRow(pack.name, pack.file?.fileName?.toString() ?: "Встроен в клиент", active = pack.enabled) {
					if (pack.file != null) Small("Убрать") {
						try {
							state.installer.removePack(pack)
							state.say("${pack.name} убран. Файл лежит в папке aether-backup", Aether.Ok)
						} catch (e: Exception) {
							state.say("Не удалось убрать ${pack.name}", Aether.Bad)
						}
						state.refresh()
					}
					Toggle(pack.enabled) {
						try {
							state.installer.togglePack(pack)
							if (state.playing()) state.say("Игра запущена и при выходе перезапишет список паков. Переключи пак после закрытия игры или в самой игре", Aether.Bad)
						} catch (e: Exception) {
							state.say("Не удалось переключить ${pack.name}", Aether.Bad)
						}
						state.refresh()
					}
				}
			}
		}
	}
}

/** Shader packs of the profile. They are switched on in the game, by the Iris mod. */
@Composable
fun ShadersPage(state: LauncherState) {
	val shaders = remember(state.revision, state.profile) { state.installer.shaders() }
	val hasIris = remember(state.revision, state.profile) { state.installer.list().any { it.enabled && it.id == "iris" } }
	Box(Modifier.fillMaxSize()) {
		AetherButton("Найти новые", Kind.Glass, Modifier.at(28, 4, 130, 36)) {
			state.catalog.kind = "shader"
			state.go(Nav(Tab.Catalog))
		}
		AetherButton("Папка", Kind.Glass, Modifier.at(166, 4, 90, 36)) {
			runCatching { Files.createDirectories(state.installer.shadersDir()) }
			state.open(state.installer.shadersDir())
		}
		if (!hasIris) AetherButton("Поставить Iris", Kind.Glass, Modifier.at(264, 4, 150, 36), !state.busy) {
			state.run {
				val ok = state.installer.installMod("iris") { state.say(it, Aether.Muted) }
				state.say(if (ok) "Iris установлен. Шейдеры включаются в игре: Настройки → Графика → Шейдеры" else "У Iris нет сборки для ${state.ver.mc}", if (ok) Aether.Ok else Aether.Bad)
			}
		}
		PageTitle(state.titled(if (hasIris) "Шейдеры  ·  ${shaders.size}" else "Нужен мод Iris"))
		RowList {
			items(shaders.size) { i ->
				val file = shaders[i]
				val name = file.fileName.toString()
				ListRow(name.removeSuffix(".zip"), name) {
					Small("Убрать") {
						try {
							state.installer.putAway(file)
							state.say("$name убран. Файл лежит в папке aether-backup", Aether.Ok)
						} catch (e: Exception) {
							state.say("Не удалось убрать $name. Если игра запущена, закрой её", Aether.Bad)
						}
						state.refresh()
					}
				}
			}
		}
	}
}

/** The profile's single-player worlds: straight into one, or out of the way. */
@Composable
fun WorldsPage(state: LauncherState) {
	val worlds = remember(state.profile) { mutableStateListOf<Installer.World>() }
	var counted by remember(state.profile) { mutableStateOf(false) }
	LaunchedEffect(state.revision, state.profile) {
		state.load {
			val found = state.installer.worlds()
			javax.swing.SwingUtilities.invokeLater {
				worlds.clear()
				worlds.addAll(found)
				counted = true
			}
		}
	}
	val date = remember { DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", Locale.forLanguageTag("ru")) }
	Box(Modifier.fillMaxSize()) {
		AetherButton("Папка", Kind.Glass, Modifier.at(28, 4, 90, 36)) {
			val saves = state.installer.game().resolve("saves")
			runCatching { Files.createDirectories(saves) }
			state.open(saves)
		}
		PageTitle(if (counted) state.titled("Миры  ·  ${worlds.size}") else "Считаю миры…")
		RowList {
			items(worlds.size) { i ->
				val world = worlds[i]
				val changed = Instant.ofEpochMilli(world.changed).atZone(ZoneId.systemDefault()).format(date)
				ListRow(world.folder, "изменён $changed  ·  ${world.megabytes} МБ") {
					Small("Убрать") {
						try {
							state.installer.putAway(state.installer.game().resolve("saves").resolve(world.folder))
							state.say("Мир «${world.folder}» убран. Он лежит в папке aether-backup", Aether.Ok)
						} catch (e: Exception) {
							state.say("Не удалось убрать мир. Если игра запущена, закрой её", Aether.Bad)
						}
						state.refresh()
					}
					Small("Играть", !state.busy) { state.play(world.folder) }
				}
			}
		}
	}
}
