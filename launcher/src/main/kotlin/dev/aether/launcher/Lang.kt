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

/** A number with its word: "1 кик", "3 кика", "5 киков"; "1 kick", "3 kicks". */
fun count(n: Int, one: String, few: String, many: String, en: String, ens: String): String = "$n " + when {
	Lang.english -> if (n == 1) en else ens
	n % 10 == 1 && n % 100 != 11 -> one
	n % 10 in 2..4 && n % 100 !in 12..14 -> few
	else -> many
}

/** A length of time in its two largest parts at most: "8 h 12 min", "12 min", "40 s". */
fun span(ms: Long): String {
	val seconds = maxOf(0, ms) / 1000
	val minutes = seconds / 60
	return when {
		minutes == 0L -> tr("$seconds с", "$seconds s")
		minutes < 60 -> tr("$minutes мин", "$minutes min")
		minutes % 60 == 0L -> tr("${minutes / 60} ч", "${minutes / 60} h")
		else -> tr("${minutes / 60} ч ${minutes % 60} мин", "${minutes / 60} h ${minutes % 60} min")
	}
}
