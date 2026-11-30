package dev.aether.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/**
 * The launcher's language: Russian or English. Texts sit in the code as pairs, `tr("Играть", "Play")`, so each one keeps
 * its context and its template values. The first start follows the language of Windows; the choice on the Settings page
 * is stored in `launcher.properties` and applies at once, since pages read it while drawing.
 */
object Lang {
	var english by mutableStateOf(Locale.getDefault().language != "ru")

	/** Number formatting that matches the language: 1,5 in Russian, 1.5 in English. */
	val locale: Locale get() = if (english) Locale.US else Locale.forLanguageTag("ru")

	/** `-Daether.lang=en|ru` wins over the saved choice without changing it (used for screenshots). */
	fun load(saved: String?) {
		val chosen = System.getProperty("aether.lang") ?: saved ?: return
		english = chosen == "en"
	}

	val code get() = if (english) "en" else "ru"
}

fun tr(ru: String, en: String) = if (Lang.english) en else ru
