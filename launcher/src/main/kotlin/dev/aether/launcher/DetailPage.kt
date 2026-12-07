package dev.aether.launcher

import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image as MarkdownImage
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.Parser
import org.commonmark.node.Text as MarkdownText

private const val LIST_W = PW - 48 - 14
private const val CELL_W = (LIST_W - 10) / 2
private const val CELL_H = CELL_W * 9 / 16

/** A project's page: what it is, pictures, the full description, and an install button. */
@Composable
fun DetailPage(state: LauncherState, id: String) {
	var project by remember(id) { mutableStateOf<Modrinth.Project?>(null) }
	var installedNow by remember(id) { mutableStateOf(false) }
	LaunchedEffect(id) {
		state.load {
			val found = Modrinth.project(id) ?: throw java.io.IOException(tr("страница не найдена", "page not found"))
			state.catalog.lookUpInstalled()
			javax.swing.SwingUtilities.invokeLater { project = found }
		}
	}
	val scroll = rememberScrollState()
	Box(Modifier.at(28, 0, PW - 48, PH - 44)) {
		Column(Modifier.fillMaxSize().padding(end = 14.dp).verticalScroll(scroll)) {
			AetherButton(tr("Назад", "Back"), Kind.Glass, Modifier.size(90.dp, 30.dp)) { state.back() }
			val shown = project
			if (shown == null) {
				Spacer(Modifier.height(20.dp))
				Text(tr("Загружаю…", "Loading…"), Aether.body(color = Aether.Muted))
				return@Column
			}
			Spacer(Modifier.height(16.dp))
			Row(Modifier.fillMaxWidth()) {
				RemoteImage(shown.icon, 76.dp, 76.dp, 9.dp)
				Spacer(Modifier.width(18.dp))
				Column(Modifier.weight(1f).padding(top = 6.dp)) {
					Label(shown.title, Aether.title(26.sp))
					Label(shown.description, Aether.body(color = Aether.Muted))
					Spacer(Modifier.height(4.dp))
					Label(
						tr("${downloads(shown.downloads)} загрузок  ·  ${downloads(shown.followers)} подписчиков  ·  ", "${downloads(shown.downloads)} downloads  ·  ${downloads(shown.followers)} followers  ·  ") + if (shown.kind == "mod") tr("мод", "mod") else tr("ресурспак", "resource pack"),
						Aether.body(color = Aether.Dim),
					)
				}
			}
			Spacer(Modifier.height(18.dp))
			Row(verticalAlignment = Alignment.CenterVertically) {
				val have = installedNow || state.catalog.have?.contains(shown.id) == true
				AetherButton(if (have) tr("Установлен", "Installed") else tr("Установить", "Install"), Kind.Primary, Modifier.size(160.dp, 40.dp), !have && !state.busy) {
					state.fetchProject(shown.id, shown.title, shown.kind) { installedNow = true }
				}
				Spacer(Modifier.width(12.dp))
				AetherButton(tr("Открыть на Modrinth", "Open on Modrinth"), Kind.Glass, Modifier.size(200.dp, 36.dp)) {
					state.browse("https://modrinth.com/${shown.kind}/${shown.slug}")
				}
			}
			val document = remember(shown) { Parser.builder().build().parse(shown.body) }
			val pictures = remember(shown) { LinkedHashSet(shown.gallery).apply { addAll(picturesIn(document)) }.toList() }
			Spacer(Modifier.height(20.dp))
			Gallery(pictures)
			Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Blocks(document, state) }
			Spacer(Modifier.height(24.dp))
		}
		CompositionLocalProvider(LocalScrollbarStyle provides SlimScrollbar) {
			VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
		}
	}
}

/** Up to six pictures, two to a row. Small ones in a description are badges and buttons, not screenshots. */
@Composable
private fun Gallery(urls: List<String>) {
	val loaded = urls.map { it to remoteEntry(it, CELL_W, CELL_H) }
	val screenshots = loaded.filter { (_, entry) -> entry?.second != null && entry.first.width >= 300 && entry.first.height >= 150 }.take(6)
	screenshots.chunked(2).forEach { pair ->
		Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
			pair.forEach { (_, entry) ->
				Image(entry!!.second!!, null, Modifier.size(CELL_W.dp, CELL_H.dp).clip(RoundedCornerShape(7.dp)), contentScale = ContentScale.Crop)
			}
		}
		Spacer(Modifier.height(10.dp))
	}
}

private val imageSource = Regex("<img[^>]*?src=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)

private fun picturesIn(document: Node): List<String> {
	val found = mutableListOf<String>()
	fun walk(node: Node) {
		when (node) {
			is MarkdownImage -> found.add(node.destination)
			is HtmlBlock -> imageSource.findAll(node.literal).forEach { found.add(it.groupValues[1]) }
			is HtmlInline -> imageSource.findAll(node.literal).forEach { found.add(it.groupValues[1]) }
		}
		var child = node.firstChild
		while (child != null) {
			walk(child)
			child = child.next
		}
	}
	walk(document)
	return found.filter { it.startsWith("http") }
}

private val bodyText = Aether.body(13.sp, Aether.Log).copy(lineHeight = 20.sp)

@Composable
private fun Blocks(parent: Node, state: LauncherState) {
	var child = parent.firstChild
	while (child != null) {
		Block(child, state)
		child = child.next
	}
}

@Composable
private fun Block(node: Node, state: LauncherState) {
	when (node) {
		is Heading -> {
			val size = when (node.level) {
				1 -> 20.sp
				2 -> 17.sp
				else -> 15.sp
			}
			BasicText(inline(node, state), Modifier.padding(top = 6.dp), style = Aether.bold(size))
		}
		is Paragraph -> {
			val text = inline(node, state)
			if (text.isNotBlank()) BasicText(text, style = bodyText)
		}
		is BulletList, is OrderedList -> {
			var number = (node as? OrderedList)?.markerStartNumber ?: 1
			var item = node.firstChild
			Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
				while (item != null) {
					if (item is ListItem) {
						val marker = if (node is OrderedList) "${number++}." else "•"
						Row {
							BasicText(marker, Modifier.width(18.dp), style = bodyText)
							Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { Blocks(item!!, state) }
						}
					}
					item = item.next
				}
			}
		}
		is FencedCodeBlock -> CodeBlock(node.literal)
		is IndentedCodeBlock -> CodeBlock(node.literal)
		is BlockQuote -> Row {
			Box(Modifier.width(3.dp).height(20.dp).background(Color.White.copy(alpha = 0.2f)))
			Spacer(Modifier.width(10.dp))
			Column { Blocks(node, state) }
		}
		is ThematicBreak -> Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.1f)))
		is HtmlBlock -> {
			val text = plain(node.literal)
			if (text.isNotBlank()) BasicText(text, style = bodyText)
		}
		else -> Blocks(node, state)
	}
}

@Composable
private fun CodeBlock(code: String) {
	BasicText(
		code.trimEnd(),
		Modifier.fillMaxWidth().clip(RoundedCornerShape(5.dp)).background(Color.White.copy(alpha = 0.06f)).padding(10.dp),
		style = bodyText.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = Color(0xFFE4E6EE)),
	)
}

/** HTML a description uses for layout (centring, paragraphs) reduced to its words. */
private fun plain(html: String) = html
	.replace(Regex("(?is)<(script|style|iframe|video|svg|picture)[^>]*>.*?</\\1>"), "")
	.replace(Regex("(?i)<br\\s*/?>|</p>|</h\\d>|</li>"), "\n")
	.replace(Regex("<[^>]+>"), "")
	.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
	.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")

private fun inline(parent: Node, state: LauncherState): AnnotatedString = buildAnnotatedString {
	fun walk(node: Node) {
		var child = node.firstChild
		while (child != null) {
			when (val n = child) {
				is MarkdownText -> append(n.literal)
				is Code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = Color(0xFFE4E6EE))) { append(n.literal) }
				is Emphasis -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { walk(n) }
				is StrongEmphasis -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = Aether.Text)) { walk(n) }
				is Link -> withLink(LinkAnnotation.Clickable(n.destination, TextLinkStyles(SpanStyle(color = Aether.AccentText))) { state.browse(n.destination) }) { walk(n) }
				is SoftLineBreak -> append(' ')
				is HardLineBreak -> append('\n')
				is HtmlInline -> if (n.literal.matches(Regex("(?i)<br\\s*/?>"))) append('\n')
				is MarkdownImage -> Unit
				else -> walk(n)
			}
			child = child.next
		}
	}
	walk(parent)
}
