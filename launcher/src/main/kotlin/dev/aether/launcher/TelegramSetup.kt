package dev.aether.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The Report page's Telegram view: connecting the person's own bot, then what it reports. */
@Composable
fun TelegramSetup(state: LauncherState) {
	val telegram = state.telegram
	PageTitle("Telegram")
	Column(Modifier.at(28, LIST_Y, PW - 56), verticalArrangement = Arrangement.spacedBy(14.dp)) {
		when (telegram.stage) {
			Telegram.Stage.Off, Telegram.Stage.Checking -> KeyEntry(state)
			Telegram.Stage.Pairing -> Pairing(state)
			Telegram.Stage.On -> Connected(state)
		}
	}
}

@Composable
private fun KeyEntry(state: LauncherState) {
	val telegram = state.telegram
	val checking = telegram.stage == Telegram.Stage.Checking
	var key by remember { mutableStateOf("") }
	fun offer() {
		telegram.offer(key)
		key = ""
	}
	Text(tr("Создай бота у @BotFather и вставь сюда его ключ", "Make a bot with @BotFather and paste its key here"), Aether.body(13.sp, Aether.Log))
	Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
		Field(key, {
			key = it
			// pasted whole: there is nothing left to press
			if (BotApi.keyIn(it) != null) offer()
		}, if (checking) tr("Проверяю…", "Checking…") else tr("Ключ бота", "Bot key"), Modifier.size(420.dp, 36.dp), secret = true) { if (key.isNotBlank()) offer() }
		AetherButton(tr("Открыть BotFather", "Open BotFather"), Kind.Glass, Modifier.size(160.dp, 36.dp)) { state.browse("https://t.me/BotFather") }
	}
	Wrong(telegram.trouble)
	Text(
		tr("Выбранные события и снимки игры будут уходить твоему боту через Telegram", "The events you choose and pictures of the game will go to your bot through Telegram"),
		Aether.body(12.sp, Aether.Muted),
	)
}

@Composable
private fun Pairing(state: LauncherState) {
	val telegram = state.telegram
	var link by remember { mutableStateOf("") }
	DisposableEffect(Unit) {
		link = telegram.awaitOwner()
		onDispose { telegram.stopAwaiting() }
	}
	ListRow("@" + telegram.bot, tr("Открой бота и нажми «Старт»", "Open the bot and press Start")) {
		AetherButton(tr("Отмена", "Cancel"), Kind.Glass, Modifier.size(100.dp, 30.dp)) { telegram.disconnect() }
	}
	AetherButton(tr("Открыть бота", "Open the bot"), Kind.Primary, Modifier.size(196.dp, 44.dp)) { state.browse(link) }
	Wrong(telegram.trouble, telegram::retry)
	if (telegram.offline) Wrong(Trouble.NoConnection)
}

@Composable
private fun Connected(state: LauncherState) {
	val telegram = state.telegram
	ListRow("@" + telegram.bot, if (telegram.offline) Trouble.NoConnection.text else tr("Кому: ", "Writes to: ") + telegram.ownerName) {
		AetherButton(tr("Оформить", "Dress up"), Kind.Glass, Modifier.size(110.dp, 30.dp)) { telegram.dress() }
		AetherButton(tr("Проверить", "Send a test"), Kind.Glass, Modifier.size(110.dp, 30.dp)) { telegram.test() }
		AetherButton(tr("Отключить", "Disconnect"), Kind.Glass, Modifier.size(110.dp, 30.dp)) { telegram.disconnect() }
	}
	Wrong(telegram.trouble, telegram::retry)
	Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
		News.entries.forEach { news ->
			var on by remember { mutableStateOf(state.flag(news.pref, true)) }
			Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
				Toggle(on) {
					on = it
					state.prefs.setProperty(news.pref, it.toString())
					state.storePrefs()
				}
				Text(news.title, Aether.body(12.5.sp, Aether.Muted))
			}
		}
	}
}

@Composable
private fun Wrong(trouble: Trouble?, retry: () -> Unit = {}) {
	if (trouble == null) return
	Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
		Box(Modifier.weight(1f, fill = false)) { BasicText(trouble.text, style = Aether.body(12.5.sp, Aether.Bad).copy(lineHeight = 17.sp)) }
		if (trouble == Trouble.InUse) AetherButton(tr("Попробовать снова", "Try again"), Kind.Glass, Modifier.size(160.dp, 32.dp), onClick = retry)
	}
}
