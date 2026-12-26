package dev.aether.launcher

import androidx.compose.animation.core.Easing
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** The launcher's look: the client's Midnight theme and the Aether design system's values. */
object Aether {
	val Bg = Color(0xFF14161E)
	/** What lies over the sky where a page needs quiet behind it. */
	val Ground = Color(20, 22, 31)
	val Card = Color(0xFF1D202A)
	val Text = Color(0xFFE2E4EC)
	val Muted = Color(0xFFA4A8B4)
	val Dim = Color(0xFF757986)
	val Accent = Color(0xFF8E80C6)
	val AccentText = Color(0xFFB4A9DC)
	val OnPrimary = Color(0xFFF3F1FA)
	val Ok = Color(0xFF7CC9AE)
	val Bad = Color(0xFFD98A8A)
	val Warn = Color(0xFFDDB982)
	val Log = Color(0xFFC6C9D4)
	val GlassBase = Color(10, 8, 20, 190)
	val TrackOff = Color(0xFF30343F)

	val inter = FontFamily(font("inter_medium.ttf", FontWeight.Medium), font("inter_semibold.ttf", FontWeight.SemiBold))
	val grotesk = FontFamily(font("space_grotesk_bold.ttf", FontWeight.Bold))

	private fun font(file: String, weight: FontWeight) =
		Font("aether-$file", Aether::class.java.getResourceAsStream("/font/$file")!!.use { it.readBytes() }, weight)

	fun body(size: TextUnit = 13.sp, color: Color = Text) = TextStyle(fontFamily = inter, fontWeight = FontWeight.Medium, fontSize = size, color = color)
	fun bold(size: TextUnit = 13.sp, color: Color = Text) = TextStyle(fontFamily = inter, fontWeight = FontWeight.SemiBold, fontSize = size, color = color)
	fun title(size: TextUnit, color: Color = Text) = TextStyle(fontFamily = grotesk, fontWeight = FontWeight.Bold, fontSize = size, color = color)
}

/** Fast start, soft landing: every move in the launcher answers on the first frame. */
val EaseOut = Easing { t -> 1 - (1 - t) * (1 - t) * (1 - t) * (1 - t) }

/** Slow in, slow out, for the light sliding between tabs. */
val EaseSmooth = Easing { t -> (t * t * t * (t * (t * 6 - 15) + 10)).coerceIn(0f, 1f) }

/** The client's mark, an open "A", in a 24 x 24 box scaled to size. */
fun markPath(size: Float): Path {
	val s = size / 24f
	val points = listOf(12f to 0.4f, 23.8f to 22.4f, 18.6f to 22.4f, 12f to 10f, 5.4f to 22.4f, 0.2f to 22.4f)
	return Path().apply {
		moveTo(points[0].first * s, points[0].second * s)
		points.drop(1).forEach { (x, y) -> lineTo(x * s, y * s) }
		close()
	}
}

fun downloads(n: Long): String = when {
	n >= 1_000_000 -> String.format(Lang.locale, "%.1f", n / 1_000_000.0).removeSuffix(",0").removeSuffix(".0") + tr(" млн", "M")
	n >= 1_000 -> "${n / 1_000}" + tr(" тыс.", "K")
	else -> n.toString()
}
