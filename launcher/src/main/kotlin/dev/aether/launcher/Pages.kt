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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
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
	// the profile a new copy is made from, while that choice is open
	var copyFrom by remember { mutableStateOf<String?>(null) }
	var newName by remember { mutableStateOf("") }
	var restoring by remember { mutableStateOf(false) }
	var carrying by remember { mutableStateOf(false) }
	var saving by remember { mutableStateOf(false) }
	/** Only one row of choices is open under the buttons at a time. */
	fun closeRows() {
		renaming = false
		copyFrom = null
		restoring = false
		carrying = false
		saving = false
	}
	Box(Modifier.fillMaxSize()) {
		if (installed) {
			Row(Modifier.at(24, 31), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
				val profiles = remember(state.revision) { state.profiles() }
				profiles.forEach { name ->
					val live = remember(state.revision, name) { state.playing(name) }
					val eco = remember(state.revision, name) { live && state.eco(name) }
					AetherButton(state.profileName(name), Kind.Chip, Modifier.height(30.dp).padding(horizontal = 0.dp), selected = name == state.profile, live = live, eco = eco) {
						closeRows()
						state.switchProfile(name)
					}
				}
			}
			MenuButton(tr("Профиль", "Profile"), {
				buildList {
					if (state.playing()) {
						val eco = state.eco()
						add(MenuItem(if (eco) tr("Выключить эко", "Turn eco off") else tr("Эко-режим", "Eco mode")) { state.setEco(!eco) })
					}
					if (state.playingCount > 1 || state.playingCount == 1 && !state.playing()) {
						val all = state.allEco()
						add(MenuItem(if (all) tr("Выключить эко всем", "Eco off for all") else tr("Эко для всех", "Eco for all")) { state.setEcoAll(!all) })
					}
					add(MenuItem(tr("Новый — копия…", "New, a copy…"), !state.busy) {
						closeRows()
						copyFrom = state.profile
					})
					add(MenuItem(tr("Новый — лёгкий", "New, light"), !state.busy) { state.newProfile(true) })
					if (state.profiles().size > 1) add(MenuItem(tr("Настройки в другие…", "Settings to others…"), !state.busy) {
						closeRows()
						carrying = true
					})
					if (state.canUndoSettings()) add(MenuItem(tr("Вернуть настройки", "Undo carrying over"), !state.busy) { state.undoSettings() })
					if (state.profile.isNotEmpty()) add(MenuItem(tr("Переименовать", "Rename"), !state.busy) {
						closeRows()
						newName = state.profile
						renaming = true
					})
					add(MenuItem(tr("Сохранить в файл", "Save to file"), !state.busy) { state.exportProfile() })
					add(MenuItem(tr("Сохранить всё…", "Save everything…"), !state.busy) {
						closeRows()
						saving = true
					})
					add(MenuItem(tr("Добавить из файла", "Add from file"), !state.busy) { state.importProfile() })
					if (state.profile.isNotEmpty()) add(MenuItem(tr("Убрать", "Remove"), !state.busy) { state.removeProfile() })
					if (Installer.removed().isNotEmpty()) add(MenuItem(tr("Вернуть убранный…", "Bring one back…"), !state.busy) {
						closeRows()
						restoring = true
					})
				}
			}, Modifier.at(28, 70, 120, 32), !state.busy)
			if (remember(state.revision) { Installer.profiles().isNotEmpty() }) {
				AetherButton(tr("Запустить все", "Start all"), Kind.Glass, Modifier.at(154, 70, 132, 32), !state.busy) { state.playAll() }
			}
			val source = copyFrom
			val removed = remember(state.revision, restoring) { if (restoring) Installer.removed() else emptyList() }
			if (source != null) {
				Row(Modifier.at(28, 114), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
					Text(tr("Копия", "Copy of"), Aether.body(12.5.sp, Aether.Muted), Modifier.padding(end = 6.dp))
					remember(state.revision) { state.profiles() }.forEach { name ->
						AetherButton(state.profileName(name), Kind.Chip, Modifier.height(30.dp), selected = name == source) { copyFrom = name }
					}
					AetherButton(tr("Создать", "Create"), Kind.Glass, Modifier.padding(start = 8.dp).size(104.dp, 32.dp), !state.busy) {
						copyFrom = null
						state.newProfile(false, source)
					}
					AetherButton(tr("Отмена", "Cancel"), Kind.Glass, Modifier.size(100.dp, 32.dp)) { copyFrom = null }
				}
			} else if (restoring) {
				val day = remember(Lang.english) { DateTimeFormatter.ofPattern("d MMM, HH:mm", Lang.locale) }
				Row(Modifier.at(28, 114, PW - 56), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
					Text(tr("Вернуть", "Bring back"), Aether.body(12.5.sp, Aether.Muted), Modifier.padding(end = 6.dp))
					val chips = rememberLazyListState()
					LazyRow(Modifier.weight(1f, fill = false).wheelAcross(chips), chips, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
						items(removed) { gone ->
							AetherButton("${gone.name}  ·  ${gone.at.format(day)}", Kind.Chip, Modifier.height(30.dp), !state.busy) {
								restoring = false
								state.restoreProfile(gone)
							}
						}
					}
					AetherButton(tr("Отмена", "Cancel"), Kind.Glass, Modifier.padding(start = 8.dp).size(100.dp, 32.dp)) { restoring = false }
				}
			} else if (carrying) {
				CarryRow(state, Modifier.at(28, 114, PW - 56)) { carrying = false }
			} else if (saving) {
				MovingRow(state, Modifier.at(28, 114, PW - 56)) { saving = false }
			} else if (renaming) {
				Field(newName, { newName = it }, tr("Новое имя профиля", "New profile name"), Modifier.at(28, 112, 300, 36)) {
					renaming = false
					state.renameProfile(newName)
				}
				AetherButton(tr("Сохранить", "Save"), Kind.Glass, Modifier.at(336, 114, 116, 32)) {
					renaming = false
					state.renameProfile(newName)
				}
				AetherButton(tr("Отмена", "Cancel"), Kind.Glass, Modifier.at(458, 114, 100, 32)) { renaming = false }
			} else {
				val guard = remember(state.revision, state.profile) { state.guarded() }
				val auto = remember(state.revision, state.profile) { state.autostarts() }
				Toggle(guard, Modifier.at(PW - 290, 76)) { state.setFlagFor("guard", it) }
				Text(tr("Сторож", "Watchdog"), Aether.body(12.5.sp, Aether.Muted), Modifier.at(PW - 246, 77))
				Toggle(auto, Modifier.at(PW - 160, 76)) { state.setFlagFor("autostart", it) }
				Text(tr("Автозапуск", "Autostart"), Aether.body(12.5.sp, Aether.Muted), Modifier.at(PW - 116, 77))
			}
		}

		if (installed && state.changes.isNotEmpty()) ChangesCard(state.changes, Modifier.at(28, 162, 440)) { state.closeChanges() }

		val showSource = !installed && state.sources.isNotEmpty()
		val base = PH - if (showSource) 244 else 194
		Text("Aether Client", Aether.title(50.sp), Modifier.at(26, base - 52))
		Text("Minecraft ${state.ver.mc}", Aether.body(14.sp, Aether.Muted), Modifier.at(29, base + 12))
		if (installed && state.signInHint.isNotEmpty()) Text(state.signInHint, Aether.body(12.5.sp, Aether.Dim), Modifier.at(29, base + 36))

		if (showSource) {
			val from = state.sources.getOrNull(state.source)?.let { "«$it»" } ?: tr("не переносить", "don't move")
			AetherButton(tr("Перенести моды и настройки из Prism:  $from", "Move mods and settings from Prism:  $from"), Kind.Glass, Modifier.at(28, PH - 152, 460, 34), !state.busy) { state.nextSource() }
		}
		when {
			!installed -> AetherButton(tr("Установить", "Install"), Kind.Primary, Modifier.at(28, PH - 104, 196, 48), !state.busy) { state.install() }
			playing -> AetherButton(tr("Остановить", "Stop"), Kind.Primary, Modifier.at(28, PH - 104, 196, 48)) { state.stopGame() }
			else -> AetherButton(tr("Играть", "Play"), Kind.Primary, Modifier.at(28, PH - 104, 196, 48), !state.busy) { state.play() }
		}
		if (!installed) AetherButton(tr("Из файла", "From a file"), Kind.Glass, Modifier.at(236, PH - 98, 124, 36), !state.busy) { state.importProfile() }
		if (installed) {
			Field(state.nick, { state.nick = it }, tr("Ник", "Nick"), Modifier.at(236, PH - 98, 176, 36))
			AetherButton(tr("Ускорение", "Boost"), Kind.Glass, Modifier.at(420, PH - 98, 124, 36), !state.busy) { state.boost() }
			AetherButton(tr("Папка игры", "Game folder"), Kind.Glass, Modifier.at(552, PH - 98, 124, 36)) { state.open(state.installer.game()) }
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
		val undo by produceState(false, state.revision, state.profile) { value = withContext(Dispatchers.IO) { state.installer.canRollBack() } }
		var x = PW - 28
		@Composable
		fun button(text: String, width: Int, onClick: () -> Unit) {
			x -= width
			AetherButton(text, Kind.Glass, Modifier.at(x, 4, width, 36), !state.busy, onClick = onClick)
			x -= 8
		}
		button(tr("Зависимости", "Dependencies"), 124) {
			state.run {
				val added = state.installer.installDependencies { state.say(it, Aether.Muted) }
				state.say(if (added == 0) tr("Все зависимости на месте", "All dependencies are in place") else tr("Докачано зависимостей: $added", "Dependencies downloaded: $added"), Aether.Ok)
			}
		}
		if (undo) button(tr("Откатить", "Undo update"), 124) { state.rollBackMods() }
		button(tr("Обновить всё", "Update all"), 124) { state.updateMods() }
		button(tr("Добавить файл", "Add file"), 124) { state.addFiles(chooseFiles(state, tr("Моды (.jar)", "Mods (.jar)"), "*.jar")) }
		Field(filter, { filter = it }, tr("Фильтр по названию", "Filter by name"), Modifier.at(28, 4, x - 28, 36))
		PageTitle(state.titled(tr("Моды  ·  ${mods.size}", "Mods  ·  ${mods.size}")))
		val shown = mods.filter { filter.isBlank() || it.name.lowercase().contains(filter.trim().lowercase()) }
		RowList {
			items(shown.size, key = { shown[it].file.toString() }) { i ->
				val mod = shown[i]
				if (mod.isAether) {
					ListRow(mod.name, tr("Клиент. Обновляется лаунчером", "The client. Updated by the launcher"), active = mod.enabled)
					return@items
				}
				ListRow(mod.name, mod.description, active = mod.enabled, onClick = { about(state, mod) }) {
					Small(tr("Версии", "Versions")) { state.go(Nav(Tab.Mods, versionsOf = mod)) }
					Small(tr("Убрать", "Remove"), !state.busy) {
						try {
							state.installer.putAway(mod.file)
							state.catalog.forget()
							state.say(tr("${mod.name} убран. Файл лежит в папке aether-backup", "${mod.name} removed. The file is in the aether-backup folder"), Aether.Ok)
						} catch (e: Exception) {
							state.say(tr("Не удалось убрать ${mod.name}. Если игра запущена, закрой её", "Couldn't remove ${mod.name}. If the game is running, close it"), Aether.Bad)
						}
						state.refresh()
					}
					Toggle(mod.enabled) {
						if (state.searching) {
							state.say(tr("Моды сейчас переключает поиск сломанного", "The search for the broken mod is switching the mods now"), Aether.Muted)
							return@Toggle
						}
						try {
							Installer.toggle(mod)
							if (state.playing()) state.say(tr("Игра запущена: мод включится или выключится после её перезапуска", "The game is running: the mod turns on or off after it restarts"), Aether.Muted)
						} catch (e: Exception) {
							// a running game keeps its mod files open, so Windows refuses to rename them
							state.say(if (state.playing()) tr("Закрой игру, чтобы переключить ${mod.name}", "Close the game to switch ${mod.name}") else tr("Не удалось переключить ${mod.name}", "Couldn't switch ${mod.name}"), Aether.Bad)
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
	state.say(tr("Ищу «${mod.name}» на Modrinth…", "Looking for ${mod.name} on Modrinth…"), Aether.Muted)
	state.load {
		val version = Modrinth.identify(mod.file)
		if (version == null) state.say(tr("«${mod.name}» нет на Modrinth, страницы для него нет", "${mod.name} isn't on Modrinth, so there's no page for it"), Aether.Muted)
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
				state.say(tr("«${mod.name}» нет на Modrinth, версии для него недоступны", "${mod.name} isn't on Modrinth, so its versions aren't available"), Aether.Muted)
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
		PageTitle(tr("Версии «${mod.name}»", "${mod.name} versions"))
		RowList {
			item { ListRow(tr("К списку модов", "Back to the mods"), tr("Или боковая кнопка мыши «назад»", "Or the mouse's back button")) { AetherButton(tr("Назад", "Back"), Kind.Glass, Modifier.size(104.dp, 30.dp)) { state.back() } } }
			items(versions.size) { i ->
				val version = versions[i]
				val now = current?.sha1.equals(version.sha1, ignoreCase = true)
				ListRow(version.number, tr("вышла ${version.date.take(10)}  ·  ${version.filename}", "released ${version.date.take(10)}  ·  ${version.filename}")) {
					AetherButton(if (now) tr("Стоит сейчас", "Installed now") else tr("Поставить", "Install"), Kind.Glass, Modifier.size(116.dp, 30.dp), !now && !state.busy) {
						state.run {
							state.installer.replace(mod, version) { state.say(it, Aether.Muted) }
							state.installer.installDependencies { state.say(it, Aether.Muted) }
							state.say(tr("${mod.name}: поставлена версия ${version.number}. Прежний файл в папке aether-backup", "${mod.name}: version ${version.number} installed. The previous file is in the aether-backup folder"), Aether.Ok)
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
	val searchX = if (Lang.english) 354 else 318
	Box(Modifier.fillMaxSize()) {
		listOf("mod" to tr("Моды", "Mods"), "resourcepack" to tr("Ресурспаки", "Resource Packs"), "shader" to tr("Шейдеры", "Shaders")).forEachIndexed { i, (kind, name) ->
			val (x, w) = if (Lang.english) listOf(28, 102, 250)[i] to listOf(70, 144, 92)[i] else listOf(28, 102, 214)[i] to listOf(70, 108, 92)[i]
			AetherButton(name, Kind.Chip, Modifier.at(x, 7, w, 30), selected = catalog.kind == kind) {
				catalog.kind = kind
				catalog.open()
			}
		}
		Field(catalog.query, { catalog.query = it }, tr("Поиск", "Search"), Modifier.at(searchX, 4, PW - 28 - searchX, 36)) { catalog.open() }
		PageTitle(catalog.title)
		RowList(list = list) {
			items(catalog.hits.size, key = { catalog.hits[it].id }) { i ->
				val hit = catalog.hits[i]
				val have = catalog.have?.contains(hit.id) == true || hit.id in installedNow
				ListRow(hit.title, tr("${downloads(hit.downloads)} загрузок  ·  ${hit.description}", "${downloads(hit.downloads)} downloads  ·  ${hit.description}"), hit.icon, wrap = true, onClick = { state.go(Nav(Tab.Catalog, project = hit.id)) }) {
					AetherButton(if (have) tr("Установлен", "Installed") else tr("Установить", "Install"), Kind.Glass, Modifier.size(104.dp, 30.dp), !have && !state.busy) {
						state.fetchProject(hit.id, hit.title, catalog.kind) { installedNow.add(hit.id) }
					}
				}
			}
		}
	}
}

private fun chooseFiles(state: LauncherState, title: String, mask: String): List<Path> {
	val dialog = FileDialog(state.window, title, FileDialog.LOAD)
	dialog.file = mask
	dialog.isMultipleMode = true
	dialog.isVisible = true
	return dialog.files.map { it.toPath() }
}

@Composable
fun PacksPage(state: LauncherState) {
	val packs = remember(state.revision, state.profile) { state.installer.packs() }
	Box(Modifier.fillMaxSize()) {
		AetherButton(tr("Добавить файл", "Add file"), Kind.Glass, Modifier.at(28, 4, 140, 36), !state.busy) {
			state.addFiles(chooseFiles(state, tr("Ресурспаки (.zip)", "Resource packs (.zip)"), "*.zip"))
		}
		AetherButton(tr("Найти новые", "Find more"), Kind.Glass, Modifier.at(176, 4, 130, 36)) {
			state.catalog.kind = "resourcepack"
			state.go(Nav(Tab.Catalog))
		}
		AetherButton(tr("Папка", "Folder"), Kind.Glass, Modifier.at(314, 4, 90, 36)) { state.open(state.installer.packsDir()) }
		PageTitle(state.titled(tr("Ресурспаки  ·  ${packs.size}", "Resource packs  ·  ${packs.size}")))
		RowList {
			items(packs.size) { i ->
				val pack = packs[i]
				ListRow(pack.name, pack.file?.fileName?.toString() ?: tr("Встроен в клиент", "Built into the client"), active = pack.enabled) {
					if (pack.file != null) Small(tr("Убрать", "Remove")) {
						try {
							state.installer.removePack(pack)
							state.say(tr("${pack.name} убран. Файл лежит в папке aether-backup", "${pack.name} removed. The file is in the aether-backup folder"), Aether.Ok)
						} catch (e: Exception) {
							state.say(tr("Не удалось убрать ${pack.name}", "Couldn't remove ${pack.name}"), Aether.Bad)
						}
						state.refresh()
					}
					Toggle(pack.enabled) {
						try {
							state.installer.togglePack(pack)
							if (state.playing()) state.say(tr("Игра запущена и при выходе перезапишет список паков. Переключи пак после закрытия игры или в самой игре", "The game is running and will overwrite the pack list when it quits. Switch the pack after closing the game, or in the game itself"), Aether.Bad)
						} catch (e: Exception) {
							state.say(tr("Не удалось переключить ${pack.name}", "Couldn't switch ${pack.name}"), Aether.Bad)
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
		AetherButton(tr("Найти новые", "Find more"), Kind.Glass, Modifier.at(28, 4, 130, 36)) {
			state.catalog.kind = "shader"
			state.go(Nav(Tab.Catalog))
		}
		AetherButton(tr("Папка", "Folder"), Kind.Glass, Modifier.at(166, 4, 90, 36)) {
			runCatching { Files.createDirectories(state.installer.shadersDir()) }
			state.open(state.installer.shadersDir())
		}
		if (!hasIris) AetherButton(tr("Поставить Iris", "Install Iris"), Kind.Glass, Modifier.at(264, 4, 150, 36), !state.busy) {
			state.run {
				val ok = state.installer.installMod("iris") { state.say(it, Aether.Muted) }
				state.say(if (ok) tr("Iris установлен. Шейдеры включаются в игре: Настройки → Графика → Шейдеры", "Iris installed. Shaders are turned on in game: Options → Video Settings → Shader Packs") else tr("У Iris нет сборки для ${state.ver.mc}", "Iris has no build for ${state.ver.mc}"), if (ok) Aether.Ok else Aether.Bad)
			}
		}
		PageTitle(state.titled(if (hasIris) tr("Шейдеры  ·  ${shaders.size}", "Shaders  ·  ${shaders.size}") else tr("Нужен мод Iris", "Needs the Iris mod")))
		RowList {
			items(shaders.size) { i ->
				val file = shaders[i]
				val name = file.fileName.toString()
				ListRow(name.removeSuffix(".zip"), name) {
					Small(tr("Убрать", "Remove")) {
						try {
							state.installer.putAway(file)
							state.say(tr("$name убран. Файл лежит в папке aether-backup", "$name removed. The file is in the aether-backup folder"), Aether.Ok)
						} catch (e: Exception) {
							state.say(tr("Не удалось убрать $name. Если игра запущена, закрой её", "Couldn't remove $name. If the game is running, close it"), Aether.Bad)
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
		AetherButton(tr("Папка", "Folder"), Kind.Glass, Modifier.at(28, 4, 90, 36)) {
			val saves = state.installer.game().resolve("saves")
			runCatching { Files.createDirectories(saves) }
			state.open(saves)
		}
		PageTitle(if (counted) state.titled(tr("Миры  ·  ${worlds.size}", "Worlds  ·  ${worlds.size}")) else tr("Считаю миры…", "Counting worlds…"))
		RowList {
			items(worlds.size) { i ->
				val world = worlds[i]
				val changed = Instant.ofEpochMilli(world.changed).atZone(ZoneId.systemDefault()).format(date)
				ListRow(world.folder, tr("изменён $changed  ·  ${world.megabytes} МБ", "changed $changed  ·  ${world.megabytes} MB")) {
					Small(tr("Убрать", "Remove")) {
						try {
							state.installer.putAway(state.installer.game().resolve("saves").resolve(world.folder))
							state.say(tr("Мир «${world.folder}» убран. Он лежит в папке aether-backup", "World ${world.folder} removed. It's in the aether-backup folder"), Aether.Ok)
						} catch (e: Exception) {
							state.say(tr("Не удалось убрать мир. Если игра запущена, закрой её", "Couldn't remove the world. If the game is running, close it"), Aether.Bad)
						}
						state.refresh()
					}
					Small(tr("Играть", "Play"), !state.busy) { state.play(world.folder) }
				}
			}
		}
	}
}

/** A row that scrolls sideways follows the plain wheel too; on its own it answers only to Shift and the wheel. */
@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.wheelAcross(row: LazyListState) = onPointerEvent(PointerEventType.Scroll) { row.dispatchRawDelta(it.changes.first().scrollDelta.y * 60.dp.toPx()) }
