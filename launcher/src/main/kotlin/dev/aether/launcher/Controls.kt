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

/**
 * A pill button. Primary is the one thing a view is for, Glass every other action (on a dark underlay so it holds its
 * own over the aurora), Tab switches a view, Chip picks one of a few things and can carry a "running" dot.
 */
@Composable
fun AetherButton(
	text: String,
	kind: Kind = Kind.Glass,
	modifier: Modifier = Modifier,
	enabled: Boolean = true,
	selected: Boolean = false,
	live: Boolean = false,
	onClick: () -> Unit,
) {
	val source = remember { MutableInteractionSource() }
	val hovered by source.collectIsHoveredAsState()
	val pressed by source.collectIsPressedAsState()
	val hover by animateFloatAsState(if (hovered && enabled) 1f else 0f, tween(150, easing = EaseOut))
	val chosen by animateFloatAsState(if (selected) 1f else 0f, tween(150, easing = EaseOut))
	val background = when (kind) {
		Kind.Primary -> Modifier.background(lerp(Aether.Accent, Color.White, hover * 0.14f), Pill)
		Kind.Glass -> Modifier.background(Aether.GlassBase, Pill)
			.background(lerp(Color.White, Aether.Accent, hover * 0.35f).copy(alpha = (14 + hover * 26) / 255f), Pill)
			.border(1.dp, Color.White.copy(alpha = (48 + hover * 30) / 255f), Pill)
		Kind.Tab -> Modifier.background(Color.White.copy(alpha = hover * (1 - chosen) * 16 / 255f), Pill)
		Kind.Chip -> Modifier.background(Aether.Accent.copy(alpha = chosen * 38 / 255f), Pill)
			.background(Color.White.copy(alpha = hover * (1 - chosen) * 16 / 255f), Pill)
			.border(1.dp, Aether.Accent.copy(alpha = chosen * 130 / 255f), Pill)
	}
	val label = when (kind) {
		Kind.Primary -> Aether.bold(15.sp)
		Kind.Glass -> Aether.body(13.sp)
		Kind.Tab, Kind.Chip -> Aether.bold(13.sp, lerp(lerp(Aether.Muted, Aether.Text, hover), Aether.Text, chosen))
	}
	Box(
		modifier
			.alpha(if (enabled) 1f else 0.45f)
			.clip(Pill)
			.then(background)
			.then(if (pressed && enabled && (kind == Kind.Primary || kind == Kind.Glass)) Modifier.background(Color.Black.copy(alpha = 0.18f), Pill) else Modifier)
			.hoverable(source)
			.clickable(source, indication = null, enabled = enabled, onClick = onClick)
			.pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default),
		contentAlignment = Alignment.Center,
	) {
		Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
			if (live) {
				Box(Modifier.size(6.dp).background(Aether.Ok, CircleShape))
				Spacer(Modifier.width(6.dp))
			}
			BasicText(text, style = label, maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
	}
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
	val position by animateFloatAsState(if (on) 1f else 0f, tween(150, easing = EaseOut))
	Box(
		modifier.size(34.dp, 20.dp).clip(Pill).background(lerp(Aether.TrackOff, Aether.Accent, position))
			.clickable(remember { MutableInteractionSource() }, indication = null) { onChange(!on) }
			.pointerHoverIcon(PointerIcon.Hand),
	) {
		Box(Modifier.offset(x = 3.dp + 14.dp * position, y = 3.dp).size(14.dp).background(Color.White, CircleShape))
	}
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
			Box(
				Modifier.clip(Pill).background(Aether.Bg.copy(alpha = 170 / 255f), Pill)
					.border(1.dp, Color.White.copy(alpha = if (focused) 70 / 255f else 34 / 255f), Pill)
					.padding(horizontal = 16.dp),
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
	val bitmap = remember(entry) { entry.image()?.toComposeImageBitmap() }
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
	val over = hovered && onClick != null
	val shape = RoundedCornerShape(7.dp)
	Row(
		Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(shape)
			.background(if (over) Color(0x1C, 0x20, 0x30, 210) else Aether.Bg.copy(alpha = 150 / 255f), shape)
			.border(1.dp, Color.White.copy(alpha = if (over) 40 / 255f else 14 / 255f), shape)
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
		AetherButton(text, Kind.Glass, Modifier.matchParentSize(), enabled) {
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
					Modifier.wrapContentWidth().clip(RoundedCornerShape(6.dp)).background(Aether.Card.copy(alpha = 250 / 255f))
						.border(1.dp, Color.White.copy(alpha = 34 / 255f), RoundedCornerShape(6.dp)).padding(4.dp),
				) {
					shown.forEach { item -> MenuRow(item) { open = false; item.action() } }
				}
			}
		}
	}
}

@Composable
private fun MenuRow(item: MenuItem, onPick: () -> Unit) {
	val source = remember { MutableInteractionSource() }
	val hovered by source.collectIsHoveredAsState()
	Box(
		Modifier.height(32.dp).clip(RoundedCornerShape(4.dp))
			.background(if (hovered && item.enabled) Color.White.copy(alpha = 18 / 255f) else Color.Transparent)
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
