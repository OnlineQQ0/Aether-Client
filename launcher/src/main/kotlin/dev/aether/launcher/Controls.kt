package dev.aether.launcher

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeShader
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties

enum class Kind { Primary, Glass, Tab, Chip }

private val Pill = RoundedCornerShape(50)
private val Rounded = RoundedCornerShape(12.dp)
private val Squared = RoundedCornerShape(10.dp)
/** The violets of the edges: a light lilac and a deep violet beside the accent, so nothing turns blue. */
private val Lilac = Color(0xFFB79BFF)
private val DeepViolet = Color(0xFF5B34C9)
/** Darker and denser than the old glass underlay, so the plates read as dark glass rather than grey. */
private val PlateBase = Color(6, 6, 12, 225)

/**
 * Primary is the one thing a view is for: a dark button with the aurora's colours flowing around its edge. Glass is
 * every other action: a dark underlay (so it holds its own over the sky) with two corner marks that grow into a full
 * frame on hover. Tab switches a view, Chip picks one of a few things and can carry a "running" dot, a ring when that
 * game is in eco mode.
 */
@Composable
fun AetherButton(
	text: String,
	kind: Kind = Kind.Glass,
	modifier: Modifier = Modifier,
	enabled: Boolean = true,
	selected: Boolean = false,
	live: Boolean = false,
	eco: Boolean = false,
	onClick: () -> Unit,
) {
	val source = remember { MutableInteractionSource() }
	val hovered by source.collectIsHoveredAsState()
	val pressed by source.collectIsPressedAsState()
	val hover by animateFloatAsState(if (hovered && enabled) 1f else 0f, tween(200, easing = EaseOut))
	val chosen by animateFloatAsState(if (selected) 1f else 0f, tween(150, easing = EaseOut))
	val sky = LocalSky.current
	val shape = when (kind) {
		Kind.Primary -> Rounded
		Kind.Glass -> Squared
		Kind.Tab, Kind.Chip -> Squared
	}
	val background = when (kind) {
		Kind.Primary -> Modifier.drawBehind { auroraEdge(sky.value, hover) }
		Kind.Glass -> Modifier.drawBehind { glassPlate(maxOf(hover, chosen)) }
		// a tab's chosen plate is drawn by the tab bar, which slides it from tab to tab; here only the hover
		Kind.Tab -> Modifier.drawBehind { if (hover * (1 - chosen) > 0f) glassPlate(0f, fade = hover * (1 - chosen)) }
		Kind.Chip -> Modifier.drawBehind {
			val glass = hover * 0.8f * (1 - chosen)
			if (glass > 0f) glassPlate(0f, fade = glass)
			if (chosen > 0f) selectedPlate(chosen)
		}
	}
	val label = when (kind) {
		Kind.Primary -> Aether.bold(15.sp)
		Kind.Glass -> Aether.body(13.sp, lerp(Aether.Log, Aether.Text, hover))
		Kind.Tab, Kind.Chip -> Aether.bold(13.sp, lerp(lerp(Aether.Muted, Aether.Text, hover), Aether.Text, chosen))
	}
	Box(
		modifier
			.alpha(if (enabled) 1f else 0.45f)
			.then(background)
			.then(if (pressed && enabled && (kind == Kind.Primary || kind == Kind.Glass)) Modifier.background(Color.Black.copy(alpha = 0.22f), shape) else Modifier)
			.hoverable(source)
			.clickable(source, indication = null, enabled = enabled, onClick = onClick)
			.pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default),
		contentAlignment = Alignment.Center,
	) {
		Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
			if (live) {
				Box(Modifier.size(6.dp).then(if (eco) Modifier.border(1.5.dp, Aether.Ok, CircleShape) else Modifier.background(Aether.Ok, CircleShape)))
				Spacer(Modifier.width(6.dp))
			}
			BasicText(text, style = label, maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
	}
}

/**
 * The aurora's colours around the edge, by angle from the middle, turning once in six seconds of sky time. The sky
 * clock already redraws the window 30 times a second while it has focus, so the edge costs no frames of its own.
 */
private val edgeEffect: RuntimeEffect by lazy {
	RuntimeEffect.makeForShader(
		"""
		uniform float2 center;
		uniform float turn;
		uniform half4 a;
		uniform half4 b;
		uniform half4 c;

		half4 main(float2 p) {
			float u = fract(atan(p.y - center.y, p.x - center.x) / 6.2831853 + turn) * 3.0;
			if (u < 1.0) return mix(a, b, half(u));
			if (u < 2.0) return mix(b, c, half(u - 1.0));
			return mix(c, a, half(u - 2.0));
		}
		""".trimIndent(),
	)
}

private fun RuntimeShaderBuilder.color(name: String, color: Color) = uniform(name, color.red, color.green, color.blue, color.alpha)

private fun DrawScope.auroraEdge(seconds: Float, hover: Float) {
	val radius = 12.dp.toPx()
	if (hover > 0f) {
		val spread = 5.dp.toPx() * hover
		drawRoundRect(
			Aether.Accent.copy(alpha = 0.16f * hover),
			Offset(-spread, -spread),
			Size(size.width + spread * 2, size.height + spread * 2),
			CornerRadius(radius + spread),
		)
	}
	drawRoundRect(lerp(Color(0xFF0F111B), Color(0xFF1A1433), hover), cornerRadius = CornerRadius(radius))
	drawRoundRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.05f), 0.5f to Color.Transparent, endY = size.height), cornerRadius = CornerRadius(radius))
	val shader = RuntimeShaderBuilder(edgeEffect).apply {
		uniform("center", size.width / 2, size.height / 2)
		uniform("turn", -seconds / 6f)
		color("a", Aether.Accent)
		color("b", Lilac)
		color("c", DeepViolet)
	}.makeShader()
	val stroke = 1.5.dp.toPx()
	drawRoundRect(
		ShaderBrush(shader.asComposeShader()),
		Offset(stroke / 2, stroke / 2),
		Size(size.width - stroke, size.height - stroke),
		CornerRadius(radius - stroke / 2),
		style = Stroke(stroke),
	)
}

/**
 * Glass: a dark underlay, a light wash, a sheen across the top half and a hairline outline, rounded. Two corner marks in
 * the accent follow the rounded outline from the top left and bottom right corners; on hover (or focus, or on) they run
 * along the edges until they meet.
 */
/**
 * A thin edge that is violet at the top left and fades out toward the bottom right, coming back faintly at the bottom
 * right corner: how the plates show that something is chosen, on, under the pointer or being typed into.
 */
private fun DrawScope.fadingEdge(r: Float, strength: Float) {
	if (strength <= 0f) return
	val line = 1.dp.toPx()
	val edge = Brush.linearGradient(
		0f to Aether.Accent.copy(alpha = 0.6f * strength),
		0.45f to Lilac.copy(alpha = 0.14f * strength),
		0.7f to Lilac.copy(alpha = 0f),
		1f to Aether.Accent.copy(alpha = 0.25f * strength),
		start = Offset.Zero,
		end = Offset(size.width, size.height),
	)
	drawRoundRect(edge, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), CornerRadius(r - line / 2), style = Stroke(line))
}

private fun DrawScope.plateRadius() = minOf(10.dp.toPx(), size.height / 2.6f)

/** Something chosen or on (a tab, a profile, a switch): a deep violet plate with the fading edge and a soft glow. */
internal fun DrawScope.selectedPlate(shown: Float = 1f) {
	val w = size.width
	val h = size.height
	val r = plateRadius()
	for (step in 1..3) {
		val spread = 2.dp.toPx() * step
		drawRoundRect(Aether.Accent.copy(alpha = 0.03f * shown), Offset(-spread, -spread), Size(w + spread * 2, h + spread * 2), CornerRadius(r + spread))
	}
	drawRoundRect(Color(0xFF110F1F).copy(alpha = shown), cornerRadius = CornerRadius(r))
	drawRoundRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.04f * shown), 0.5f to Color.Transparent, endY = h), cornerRadius = CornerRadius(r))
	fadingEdge(r, shown)
}

/**
 * Dark glass: a dense dark underlay, a faint light wash, a sheen across the top half and a hairline. lit (hover, focus)
 * brightens the wash, tints it violet and brings in the fading edge.
 */
internal fun DrawScope.glassPlate(lit: Float, fade: Float = 1f) {
	fun Color.faded() = copy(alpha = alpha * fade)
	val r = plateRadius()
	val radius = CornerRadius(r)
	drawRoundRect(PlateBase.faded(), cornerRadius = radius)
	drawRoundRect(Color.White.copy(alpha = 0.025f + 0.035f * lit).faded(), cornerRadius = radius)
	drawRoundRect(Aether.Accent.copy(alpha = 0.07f * lit).faded(), cornerRadius = radius)
	drawRoundRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.05f).faded(), 0.5f to Color.Transparent, endY = size.height), cornerRadius = radius)
	val line = 1.dp.toPx()
	drawRoundRect(Color.White.copy(alpha = 0.07f * (1 - lit)).faded(), Offset(line / 2, line / 2), Size(size.width - line, size.height - line), CornerRadius(r - line / 2), style = Stroke(line))
	fadingEdge(r, lit * 0.85f * fade)
}

/** The window's minimise and close buttons, drawn rather than typed: the fonts have no glyphs for them. */
@Composable
fun WindowButton(close: Boolean, onClick: () -> Unit) {
	val source = remember { MutableInteractionSource() }
	val hovered by source.collectIsHoveredAsState()
	val wash by animateColorAsState(
		if (!hovered) Color.Transparent else if (close) Aether.Bad.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.1f),
		tween(150, easing = EaseOut),
	)
	Canvas(
		Modifier.size(30.dp, 26.dp).clip(RoundedCornerShape(5.dp)).background(wash).hoverable(source)
			.clickable(source, indication = null, onClick = onClick),
	) {
		val r = 4.5.dp.toPx()
		val stroke = 1.4.dp.toPx()
		if (close) {
			drawLine(Color.White, center + Offset(-r, -r), center + Offset(r, r), stroke, StrokeCap.Round)
			drawLine(Color.White, center + Offset(-r, r), center + Offset(r, -r), stroke, StrokeCap.Round)
		} else {
			drawLine(Color.White, center + Offset(-r, 0f), center + Offset(r, 0f), stroke, StrokeCap.Round)
		}
	}
}

/** A 34 x 20 switch: the accent track with the knob at the right when on. */
@Composable
fun Toggle(on: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
	val position by animateFloatAsState(if (on) 1f else 0f, tween(200, easing = EaseOut))
	Box(
		modifier.size(34.dp, 20.dp)
			.drawBehind {
				// dark glass when off, the selected plate when on; the knob slides over and lights up
				if (position < 1f) glassPlate(0f, fade = 1 - position)
				if (position > 0f) selectedPlate(position)
				val knob = 12.dp.toPx()
				val inset = 4.dp.toPx()
				drawRoundRect(
					Brush.horizontalGradient(listOf(lerp(Aether.Dim, Aether.Accent, position), lerp(Aether.Dim, Lilac, position))),
					Offset(inset + (size.width - knob - inset * 2) * position, inset),
					Size(knob, knob),
					CornerRadius(4.dp.toPx()),
				)
			}
			.clickable(remember { MutableInteractionSource() }, indication = null) { onChange(!on) }
			.pointerHoverIcon(PointerIcon.Hand),
	)
}

/** A pill text field on a sunken ground; the outline brightens while typing. */
@Composable
fun Field(
	value: String,
	onValueChange: (String) -> Unit,
	placeholder: String,
	modifier: Modifier = Modifier,
	onSubmit: (() -> Unit)? = null,
) {
	val source = remember { MutableInteractionSource() }
	val focused by source.collectIsFocusedAsState()
	val focus by animateFloatAsState(if (focused) 1f else 0f, tween(200, easing = EaseOut))
	BasicTextField(
		value = value,
		onValueChange = onValueChange,
		singleLine = true,
		textStyle = Aether.body(),
		cursorBrush = SolidColor(Aether.Text),
		interactionSource = source,
		modifier = modifier.onPreviewKeyEvent {
			if (onSubmit != null && it.type == KeyEventType.KeyDown && (it.key == Key.Enter || it.key == Key.NumPadEnter)) {
				onSubmit()
				true
			} else false
		},
		decorationBox = { inner ->
			// dark glass; while typing it lights up like a hovered button
			Box(
				Modifier.drawBehind { glassPlate(focus) }.padding(horizontal = 12.dp),
				contentAlignment = Alignment.CenterStart,
			) {
				if (value.isEmpty()) BasicText(placeholder, style = Aether.body(color = Aether.Dim), maxLines = 1, overflow = TextOverflow.Ellipsis)
				inner()
			}
		},
	)
}

/** Text cut with an ellipsis when it doesn't fit. */
@Composable
fun Label(text: String, style: androidx.compose.ui.text.TextStyle, modifier: Modifier = Modifier) {
	BasicText(text, modifier, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/**
 * A picture from the web, cut to fill its box. Loading goes through Images, which keeps scaled copies; until one
 * arrives the box stays a faint tile.
 */
@Composable
fun RemoteImage(url: String?, width: Dp, height: Dp, radius: Dp, modifier: Modifier = Modifier) {
	val bitmap = remoteBitmap(url, width.value.toInt(), height.value.toInt())
	Box(modifier.size(width, height).clip(RoundedCornerShape(radius)).background(Color.White.copy(alpha = 16 / 255f))) {
		if (bitmap != null) Image(bitmap, null, Modifier.size(width, height), contentScale = ContentScale.Crop)
	}
}

@Composable
fun remoteBitmap(url: String?, width: Int, height: Int): ImageBitmap? = remoteEntry(url, width, height)?.second

/** The loaded picture with its original size (to tell screenshots from badges), or null while it loads. */
@Composable
fun remoteEntry(url: String?, width: Int, height: Int): Pair<Images.Entry, ImageBitmap?>? {
	var arrived by remember(url) { mutableIntStateOf(0) }
	val entry = remember(url, width, height, arrived) { Images.get(url, width, height) { arrived++ } } ?: return null
	val bitmap = remember(entry) { entry.image?.toComposeImageBitmap() }
	return entry to bitmap
}

/**
 * One line of a list: an optional icon, a name, a description and one control at the right. The description is cut to
 * one line unless [wrap], when the row grows to show all of it.
 */
@Composable
fun ListRow(
	title: String,
	sub: String = "",
	icon: String? = null,
	active: Boolean = true,
	wrap: Boolean = false,
	onClick: (() -> Unit)? = null,
	control: @Composable () -> Unit = {},
) {
	val source = remember { MutableInteractionSource() }
	val hovered by source.collectIsHoveredAsState()
	val lit by animateFloatAsState(if (hovered && onClick != null) 0.7f else 0f, tween(150, easing = EaseOut))
	Row(
		Modifier.fillMaxWidth().heightIn(min = 52.dp)
			.drawBehind { glassPlate(lit) }
			.hoverable(source)
			.then(if (onClick != null) Modifier.clickable(source, indication = null, onClick = onClick).pointerHoverIcon(PointerIcon.Hand) else Modifier)
			.padding(start = if (icon != null) 10.dp else 16.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		if (icon != null) {
			RemoteImage(icon, 36.dp, 36.dp, 5.dp)
			Spacer(Modifier.width(12.dp))
		}
		Column(Modifier.weight(1f)) {
			Label(title, Aether.bold(color = if (active) Aether.Text else Aether.Dim))
			if (sub.isNotEmpty()) {
				val style = Aether.body(11.5.sp, if (active) Aether.Muted else Aether.Dim)
				if (wrap) BasicText(sub, style = style.copy(lineHeight = 16.sp)) else Label(sub, style)
			}
		}
		Spacer(Modifier.width(14.dp))
		Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { control() }
	}
}

data class MenuItem(val label: String, val enabled: Boolean = true, val action: () -> Unit)

/**
 * A button with a list of actions dropped under it: the launcher's card with a glass wash on the row under the
 * pointer. Pressing the button again, clicking anywhere else or Esc puts it away.
 */
@Composable
fun MenuButton(text: String, items: () -> List<MenuItem>, modifier: Modifier = Modifier, enabled: Boolean = true) {
	var open by remember { mutableStateOf(false) }
	// a press on the button itself first closes the list as a click outside; the click that follows mustn't reopen it
	var closedAt by remember { mutableLongStateOf(0L) }
	Box(modifier) {
		AetherButton(text, Kind.Glass, Modifier.matchParentSize(), enabled, selected = open) {
			if (System.currentTimeMillis() - closedAt > 250) open = !open
		}
		if (open) {
			val shown = remember { items() }
			val below = with(LocalDensity.current) { 38.dp.roundToPx() }
			Popup(
				offset = IntOffset(0, below),
				onDismissRequest = {
					open = false
					closedAt = System.currentTimeMillis()
				},
				properties = PopupProperties(focusable = true),
			) {
				Column(
					Modifier.wrapContentWidth().drawBehind { menuPanel() }.padding(5.dp),
				) {
					shown.forEach { item -> MenuRow(item) { open = false; item.action() } }
				}
			}
		}
	}
}

/** The open menu: the dark glass of the buttons, opaque enough to read over anything, with a hairline. */
private fun DrawScope.menuPanel() {
	val radius = CornerRadius(12.dp.toPx())
	drawRoundRect(Color(0xF20A0A12), cornerRadius = radius)
	drawRoundRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.05f), 0.4f to Color.Transparent, endY = size.height), cornerRadius = radius)
	val line = 1.dp.toPx()
	drawRoundRect(Color.White.copy(alpha = 0.08f), Offset(line / 2, line / 2), Size(size.width - line, size.height - line), CornerRadius(radius.x - line / 2), style = Stroke(line))
}

@Composable
private fun MenuRow(item: MenuItem, onPick: () -> Unit) {
	val source = remember { MutableInteractionSource() }
	val hovered by source.collectIsHoveredAsState()
	val hover by animateFloatAsState(if (hovered && item.enabled) 1f else 0f, tween(150, easing = EaseOut))
	Box(
		Modifier.height(32.dp)
			.drawBehind { if (hover > 0f) selectedPlate(hover) }
			.hoverable(source)
			.clickable(source, indication = null, enabled = item.enabled, onClick = onPick)
			.pointerHoverIcon(PointerIcon.Hand)
			.padding(start = 14.dp, end = 22.dp),
		contentAlignment = Alignment.CenterStart,
	) {
		BasicText(item.label, style = Aether.body(color = if (item.enabled) Aether.Text else Aether.Text.copy(alpha = 0.45f)))
	}
}

val SlimScrollbar = ScrollbarStyle(
	minimalHeight = 24.dp,
	thickness = 4.dp,
	shape = RoundedCornerShape(2.dp),
	hoverDurationMillis = 150,
	unhoverColor = Color.White.copy(alpha = 0.16f),
	hoverColor = Color.White.copy(alpha = 0.34f),
)
