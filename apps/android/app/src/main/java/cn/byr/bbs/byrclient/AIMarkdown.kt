package cn.byr.bbs.byrclient

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import org.json.JSONObject

internal data class ParsedThreadTarget(
    val board: String,
    val threadId: String,
    val floorId: String = "",
    val position: Int? = null,
) {
    fun toRoute(label: String): Route {
        val target = when {
            floorId.isNotBlank() && position != null && position >= 0 -> "floor:$floorId&pos=$position"
            floorId.isNotBlank() -> "floor:$floorId"
            position != null && position >= 0 -> "pos:$position"
            else -> ""
        }
        val page = if (position != null && position >= 0) (position / 30) + 1 else 1
        return Route("thread", label.ifBlank { "主题" }, board = board, id = threadId, target = target, number = page)
    }
}

internal data class AiLinkContext(
    val defaultThread: Pair<String, String>? = null,
    val knownUsers: Map<String, String> = emptyMap(), // alias/uid -> uid
)

private val ByrThreadRegex = Regex("""(?i)^(?:byr://thread/|https?://bbs\.byr\.cn/(?:#!)?article/)([^/\s?#]+)/(\d+)(?:#([^\s]+))?""")
private val ByrFloorRegex = Regex("""(?i)^byr://floor/([^/\s?#]+)/(\d+)/(\d+)""")
private val ByrUserRegex = Regex("""(?i)^(?:byr://user/|https?://bbs\.byr\.cn/(?:#!)?user/query/)([^/\s?#]+)""")
private val ByrBoardRegex = Regex("""(?i)^(?:byr://board/|https?://bbs\.byr\.cn/(?:#!)?board/)([^/\s?#]+)""")

internal fun parseForumThreadTarget(url: String): ParsedThreadTarget? {
    val trimmed = url.trim()
    ByrFloorRegex.find(trimmed)?.let { m ->
        val pos = m.groupValues[3].toIntOrNull()
        return ParsedThreadTarget(board = m.groupValues[1], threadId = m.groupValues[2], position = pos)
    }
    ByrThreadRegex.find(trimmed)?.let { m ->
        val board = m.groupValues[1]
        val tid = m.groupValues[2]
        val frag = m.groupValues[3]
        var floorId = ""
        var pos: Int? = null
        if (frag.isNotBlank()) {
            frag.split("&").forEach { part ->
                val idx = part.indexOf('=')
                if (idx > 0) {
                    val k = part.substring(0, idx).lowercase().trim()
                    val v = part.substring(idx + 1).trim()
                    when (k) {
                        "floor", "id" -> if (v.isNotBlank()) floorId = v
                        "pos", "position" -> v.toIntOrNull()?.takeIf { it >= 0 }?.let { pos = it }
                    }
                } else {
                    part.toIntOrNull()?.takeIf { it >= 0 }?.let { pos = it }
                }
            }
        }
        return ParsedThreadTarget(board = board, threadId = tid, floorId = floorId, position = pos)
    }
    return null
}

internal fun parseForumUserTarget(url: String): String? {
    val m = ByrUserRegex.find(url.trim()) ?: return null
    val uid = m.groupValues[1].trim()
    return uid.takeIf { it.isNotBlank() && !it.startsWith("IWhisper") }
}

internal fun parseForumBoardTarget(url: String): String? {
    val m = ByrBoardRegex.find(url.trim()) ?: return null
    return m.groupValues[1].trim().takeIf { it.isNotBlank() }
}

internal fun openAiLink(rawUrl: String, label: String, context: Context, open: (Route) -> Unit) {
    val target = rawUrl.trim()
    if (target.isEmpty()) return
    parseForumThreadTarget(target)?.let {
        open(it.toRoute(label))
        return
    }
    parseForumUserTarget(target)?.let { uid ->
        open(Route("profile", label.ifBlank { uid }, id = uid))
        return
    }
    parseForumBoardTarget(target)?.let { board ->
        open(Route("board", label.ifBlank { board }, board = board))
        return
    }
    openExternalBrowser(context, target)
}

internal fun openAiCitation(citation: JSONObject, context: Context, open: (Route) -> Unit) {
    val kind = citation.optString("kind")
    val title = citation.optString("title")
    val board = citation.optString("board")
    val threadId = citation.optString("threadId")
    val floorId = citation.optString("floorId")
    val position = if (citation.has("position")) citation.optInt("position", -1).takeIf { it >= 0 } else null
    val userId = citation.optString("userId")
    val url = citation.optString("url")
    when {
        kind == "floor" && board.isNotBlank() && threadId.isNotBlank() ->
            open(ParsedThreadTarget(board, threadId, floorId, position).toRoute(title.ifBlank { "楼层" }))
        kind == "user" && userId.isNotBlank() && !userId.startsWith("IWhisper") ->
            open(Route("profile", title.ifBlank { userId }, id = userId))
        kind == "thread" && board.isNotBlank() && threadId.isNotBlank() ->
            open(Route("thread", title.ifBlank { "主题" }, board = board, id = threadId))
        kind == "board" && board.isNotBlank() ->
            open(Route("board", title.ifBlank { board }, board = board))
        url.isNotBlank() -> openAiLink(url, title, context, open)
    }
}

private sealed class MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock()
    data class Paragraph(val text: String) : MdBlock()
    data class Code(val lang: String, val code: String) : MdBlock()
    data class Quote(val text: String) : MdBlock()
    data class ListItem(val marker: String, val indent: Int, val text: String) : MdBlock()
    data class Table(val headers: List<String>, val rows: List<List<String>>) : MdBlock()
    data object Divider : MdBlock()
}

private val FenceStartRegex = Regex("""^\s*(`{3,}|~{3,})\s*([^\s`]*)\s*$""")
private val HrRegex = Regex("""^\s*([-*_])(\s*\1){2,}\s*$""")
private val HeadingRegex = Regex("""^\s{0,3}(#{1,6})\s+(.+?)\s*#*\s*$""")
private val UnorderedListRegex = Regex("""^(\s*)[-*+]\s+(.*)$""")
private val OrderedListRegex = Regex("""^(\s*)(\d+[.)])\s+(.*)$""")
private val TableSepRegex = Regex("""^\s*\|?\s*:?-{1,}:?\s*(\|\s*:?-{1,}:?\s*)+\|?\s*$""")

private fun splitTableRow(line: String): List<String> {
    var trimmed = line.trim()
    if (trimmed.startsWith("|")) trimmed = trimmed.substring(1)
    if (trimmed.endsWith("|") && !trimmed.endsWith("\\|")) trimmed = trimmed.dropLast(1)
    val cells = ArrayList<String>()
    val buf = StringBuilder()
    var i = 0
    while (i < trimmed.length) {
        if (trimmed[i] == '\\' && i + 1 < trimmed.length && trimmed[i + 1] == '|') {
            buf.append('|')
            i += 2
        } else if (trimmed[i] == '|') {
            cells.add(buf.toString().trim())
            buf.setLength(0)
            i++
        } else {
            buf.append(trimmed[i])
            i++
        }
    }
    cells.add(buf.toString().trim())
    return cells
}

private fun isBlockStart(lines: List<String>, index: Int): Boolean {
    val line = lines[index]
    if (line.isBlank()) return true
    if (FenceStartRegex.matches(line)) return true
    if (HrRegex.matches(line)) return true
    if (HeadingRegex.matches(line)) return true
    if (line.trimStart().startsWith(">")) return true
    if (UnorderedListRegex.matches(line) || OrderedListRegex.matches(line)) return true
    if (index + 1 < lines.size && line.contains('|') && TableSepRegex.matches(lines[index + 1])) return true
    return false
}

private fun parseMarkdownBlocks(raw: String): List<MdBlock> {
    val normalized = raw.replace("\r\n", "\n").replace('\r', '\n')
    val lines = normalized.split('\n')
    val blocks = ArrayList<MdBlock>()
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        if (line.isBlank()) {
            i++
            continue
        }
        // 1. Fenced code block
        FenceStartRegex.matchEntire(line)?.let { m ->
            val fenceChar = m.groupValues[1][0]
            val fenceLen = m.groupValues[1].length
            val lang = m.groupValues[2]
            i++
            val codeLines = ArrayList<String>()
            while (i < lines.size) {
                val cur = lines[i].trim()
                if (cur.length >= fenceLen && cur.all { it == fenceChar }) {
                    i++
                    break
                }
                codeLines.add(lines[i])
                i++
            }
            blocks.add(MdBlock.Code(lang, codeLines.joinToString("\n")))
            continue
        }
        // 2. Horizontal rule
        if (HrRegex.matches(line)) {
            blocks.add(MdBlock.Divider)
            i++
            continue
        }
        // 3. ATX Heading
        HeadingRegex.matchEntire(line)?.let { m ->
            blocks.add(MdBlock.Heading(m.groupValues[1].length, m.groupValues[2].trim()))
            i++
            continue
        }
        // 4. Table
        if (i + 1 < lines.size && line.contains('|') && TableSepRegex.matches(lines[i + 1])) {
            val headers = splitTableRow(line)
            i += 2
            val rows = ArrayList<List<String>>()
            while (i < lines.size && lines[i].isNotBlank() && lines[i].contains('|')) {
                rows.add(splitTableRow(lines[i]))
                i++
            }
            blocks.add(MdBlock.Table(headers, rows))
            continue
        }
        // 5. Blockquote
        if (line.trimStart().startsWith(">")) {
            val quoteLines = ArrayList<String>()
            while (i < lines.size && lines[i].trimStart().startsWith(">")) {
                quoteLines.add(lines[i].trimStart().removePrefix(">").removePrefix(" "))
                i++
            }
            blocks.add(MdBlock.Quote(quoteLines.joinToString("\n")))
            continue
        }
        // 6. Unordered list item
        UnorderedListRegex.matchEntire(line)?.let { m ->
            val indent = (m.groupValues[1].length / 2).coerceIn(0, 3)
            var body = m.groupValues[2]
            val marker = when {
                body.startsWith("[x] ", ignoreCase = true) -> {
                    body = body.substring(4)
                    "☑"
                }
                body.startsWith("[ ] ") -> {
                    body = body.substring(4)
                    "☐"
                }
                else -> "•"
            }
            blocks.add(MdBlock.ListItem(marker, indent, body))
            i++
            continue
        }
        // 7. Ordered list item
        OrderedListRegex.matchEntire(line)?.let { m ->
            val indent = (m.groupValues[1].length / 2).coerceIn(0, 3)
            blocks.add(MdBlock.ListItem(m.groupValues[2], indent, m.groupValues[3]))
            i++
            continue
        }
        // 8. Paragraph
        val para = ArrayList<String>()
        para.add(line)
        i++
        while (i < lines.size && !isBlockStart(lines, i)) {
            para.add(lines[i])
            i++
        }
        blocks.add(MdBlock.Paragraph(para.joinToString("\n")))
    }
    return blocks
}

@Composable
internal fun AiMarkdownContent(
    text: String,
    context: Context,
    open: (Route) -> Unit,
    linkContext: AiLinkContext = AiLinkContext(),
) {
    val blocks = remember(text) { parseMarkdownBlocks(text) }
    val linkColor = MaterialTheme.colorScheme.primary
    val codeBg = LocalForumColors.current.subtleSurface
    val borderColor = MaterialTheme.colorScheme.outlineVariant
    val primaryColor = MaterialTheme.colorScheme.primary

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { block ->
            when (block) {
                is MdBlock.Heading -> {
                    val style = when (block.level) {
                        1 -> MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        2 -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        3 -> MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                        else -> MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)
                    }
                    AiInlineMarkdownText(
                        text = block.text,
                        style = style,
                        linkColor = linkColor,
                        codeBg = codeBg,
                        linkContext = linkContext,
                        context = context,
                        open = open,
                        modifier = Modifier.padding(top = if (block.level <= 2) 4.dp else 2.dp),
                    )
                }
                is MdBlock.Paragraph -> {
                    AiInlineMarkdownText(
                        text = block.text,
                        style = MaterialTheme.typography.bodyLarge,
                        linkColor = linkColor,
                        codeBg = codeBg,
                        linkContext = linkContext,
                        context = context,
                        open = open,
                    )
                }
                is MdBlock.ListItem -> {
                    Row(
                        Modifier.fillMaxWidth().padding(start = (block.indent * 14).dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            block.marker,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        AiInlineMarkdownText(
                            text = block.text,
                            style = MaterialTheme.typography.bodyLarge,
                            linkColor = linkColor,
                            codeBg = codeBg,
                            linkContext = linkContext,
                            context = context,
                            open = open,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                is MdBlock.Quote -> {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .background(codeBg, RoundedCornerShape(6.dp))
                            .drawBehind {
                                drawLine(
                                    color = primaryColor,
                                    start = Offset(4.dp.toPx(), 6.dp.toPx()),
                                    end = Offset(4.dp.toPx(), size.height - 6.dp.toPx()),
                                    strokeWidth = 3.dp.toPx(),
                                )
                            }
                            .padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                    ) {
                        AiInlineMarkdownText(
                            text = block.text,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                            linkColor = linkColor,
                            codeBg = MaterialTheme.colorScheme.surface,
                            linkContext = linkContext,
                            context = context,
                            open = open,
                        )
                    }
                }
                is MdBlock.Code -> {
                    Surface(
                        color = codeBg,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, borderColor),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            if (block.lang.isNotBlank()) {
                                Text(
                                    block.lang,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                                HorizontalDivider(color = borderColor)
                            }
                            Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                                Text(
                                    block.code,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        }
                    }
                }
                is MdBlock.Table -> {
                    val colCount = maxOf(block.headers.size, block.rows.maxOfOrNull { it.size } ?: 0)
                    if (colCount > 0) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, borderColor),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                                Column {
                                    Row(Modifier.background(codeBg)) {
                                        for (c in 0 until colCount) {
                                            AiInlineMarkdownText(
                                                text = block.headers.getOrElse(c) { "" },
                                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                                linkColor = linkColor,
                                                codeBg = MaterialTheme.colorScheme.surface,
                                                linkContext = linkContext,
                                                context = context,
                                                open = open,
                                                modifier = Modifier
                                                    .widthIn(min = 84.dp, max = 220.dp)
                                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                            )
                                        }
                                    }
                                    block.rows.forEach { row ->
                                        HorizontalDivider(color = borderColor)
                                        Row {
                                            for (c in 0 until colCount) {
                                                AiInlineMarkdownText(
                                                    text = row.getOrElse(c) { "" },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    linkColor = linkColor,
                                                    codeBg = codeBg,
                                                    linkContext = linkContext,
                                                    context = context,
                                                    open = open,
                                                    modifier = Modifier
                                                        .widthIn(min = 84.dp, max = 220.dp)
                                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                MdBlock.Divider -> {
                    HorizontalDivider(color = borderColor, modifier = Modifier.padding(vertical = 2.dp))
                }
            }
        }
    }
}

@Composable
private fun AiInlineMarkdownText(
    text: String,
    style: TextStyle,
    linkColor: Color,
    codeBg: Color,
    linkContext: AiLinkContext,
    context: Context,
    open: (Route) -> Unit,
    modifier: Modifier = Modifier,
) {
    val linkStyle = remember(linkColor) {
        TextLinkStyles(
            style = SpanStyle(
                color = linkColor,
                textDecoration = TextDecoration.Underline,
                fontWeight = FontWeight.Medium,
            ),
        )
    }
    val annotated = remember(text, linkColor, codeBg, linkContext) {
        buildAnnotatedString {
            appendMarkdownInline(
                text = text,
                linkStyle = linkStyle,
                codeBg = codeBg,
                linkContext = linkContext,
                context = context,
                open = open,
                insideLink = false,
            )
        }
    }
    Text(annotated, style = style, modifier = modifier)
}

private const val EscapableMdChars = """\*_`~[]()<>#+-!|"""
private val AutoFloorRegex = Regex("""(?<![A-Za-z0-9_/])(?:#(\d{1,5})(?!\w)|第\s*(\d{1,5})\s*楼|(\d{1,5})\s*楼)""")
private val BareUrlPrefixRegex = Regex("""^(?:byr://[^\s<>"'\]）)]+|https?://[^\s<>"'\]）)]+)""")

private fun AnnotatedString.Builder.appendMarkdownInline(
    text: String,
    linkStyle: TextLinkStyles,
    codeBg: Color,
    linkContext: AiLinkContext,
    context: Context,
    open: (Route) -> Unit,
    insideLink: Boolean,
) {
    var i = 0
    val plain = StringBuilder()

    fun flushPlain() {
        if (plain.isEmpty()) return
        val chunk = plain.toString()
        plain.setLength(0)
        if (insideLink) {
            append(chunk)
        } else {
            appendAutoLinkedPlain(chunk, linkStyle, linkContext, context, open)
        }
    }

    while (i < text.length) {
        val ch = text[i]

        // Escaped character
        if (ch == '\\' && i + 1 < text.length && text[i + 1] in EscapableMdChars) {
            plain.append(text[i + 1])
            i += 2
            continue
        }

        // Inline code: `code` or ``code``
        if (ch == '`') {
            var tickCount = 0
            while (i + tickCount < text.length && text[i + tickCount] == '`') tickCount++
            val delimiter = "`".repeat(tickCount)
            val closeIdx = text.indexOf(delimiter, i + tickCount)
            if (closeIdx > i + tickCount) {
                flushPlain()
                val codeText = text.substring(i + tickCount, closeIdx)
                withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)) {
                    append(" $codeText ")
                }
                i = closeIdx + tickCount
                continue
            }
        }

        // Markdown link: [label](url) (supports nested formatting in label and balanced parens in url)
        if (ch == '[' && !insideLink) {
            val parsed = parseMarkdownLinkAt(text, i)
            if (parsed != null) {
                flushPlain()
                val (label, url, nextIdx) = parsed
                withLink(LinkAnnotation.Clickable("ai-link", linkStyle) {
                    openAiLink(url, stripInlineMarkers(label), context, open)
                }) {
                    appendMarkdownInline(label, linkStyle, codeBg, linkContext, context, open, insideLink = true)
                }
                i = nextIdx
                continue
            }
        }

        // Bold + Italic: ***text***
        if (text.startsWith("***", i)) {
            val closeIdx = text.indexOf("***", i + 3)
            if (closeIdx > i + 3) {
                flushPlain()
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)) {
                    appendMarkdownInline(text.substring(i + 3, closeIdx), linkStyle, codeBg, linkContext, context, open, insideLink)
                }
                i = closeIdx + 3
                continue
            }
        }

        // Bold: **text** (recursively renders links/code/italic inside bold!)
        if (text.startsWith("**", i)) {
            val closeIdx = findClosingDelimiter(text, i + 2, "**")
            if (closeIdx > i + 2) {
                flushPlain()
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                    appendMarkdownInline(text.substring(i + 2, closeIdx), linkStyle, codeBg, linkContext, context, open, insideLink)
                }
                i = closeIdx + 2
                continue
            }
        }

        // Strikethrough: ~~text~~
        if (text.startsWith("~~", i)) {
            val closeIdx = text.indexOf("~~", i + 2)
            if (closeIdx > i + 2) {
                flushPlain()
                withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                    appendMarkdownInline(text.substring(i + 2, closeIdx), linkStyle, codeBg, linkContext, context, open, insideLink)
                }
                i = closeIdx + 2
                continue
            }
        }

        // Italic: *text* (avoid matching list bullets or stray spaces)
        if (ch == '*' && !text.startsWith("**", i) && i + 1 < text.length && !text[i + 1].isWhitespace()) {
            val closeIdx = findClosingSingleStar(text, i + 1)
            if (closeIdx > i + 1) {
                flushPlain()
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    appendMarkdownInline(text.substring(i + 1, closeIdx), linkStyle, codeBg, linkContext, context, open, insideLink)
                }
                i = closeIdx + 1
                continue
            }
        }

        // Bare URL: byr://... or https?://...
        if (!insideLink && (text.startsWith("http://", i) || text.startsWith("https://", i) || text.startsWith("byr://", i))) {
            val m = BareUrlPrefixRegex.find(text.substring(i))
            if (m != null) {
                val rawUrl = trimTrailingUrlPunctuation(m.value)
                if (rawUrl.length > 7) {
                    flushPlain()
                    withLink(LinkAnnotation.Clickable("ai-url", linkStyle) {
                        openAiLink(rawUrl, rawUrl, context, open)
                    }) {
                        append(rawUrl)
                    }
                    i += rawUrl.length
                    continue
                }
            }
        }

        plain.append(ch)
        i++
    }
    flushPlain()
}

private fun parseMarkdownLinkAt(text: String, start: Int): Triple<String, String, Int>? {
    var depth = 0
    var closeBracket = -1
    var i = start
    while (i < text.length) {
        when (text[i]) {
            '\\' -> i += 2
            '[' -> {
                depth++
                i++
            }
            ']' -> {
                depth--
                if (depth == 0) {
                    closeBracket = i
                    break
                }
                i++
            }
            '\n' -> return null
            else -> i++
        }
    }
    if (closeBracket <= start + 1 || closeBracket + 1 >= text.length || text[closeBracket + 1] != '(') return null
    var parenDepth = 0
    var closeParen = -1
    var j = closeBracket + 1
    while (j < text.length) {
        when (text[j]) {
            '\\' -> j += 2
            '(' -> {
                parenDepth++
                j++
            }
            ')' -> {
                parenDepth--
                if (parenDepth == 0) {
                    closeParen = j
                    break
                }
                j++
            }
            '\n' -> return null
            else -> j++
        }
    }
    if (closeParen <= closeBracket + 2) return null
    val label = text.substring(start + 1, closeBracket)
    val url = text.substring(closeBracket + 2, closeParen).trim().removePrefix("<").removeSuffix(">")
    if (url.isBlank() || url.any(Char::isWhitespace)) return null
    return Triple(label, url, closeParen + 1)
}

private fun findClosingDelimiter(text: String, from: Int, delimiter: String): Int {
    var i = from
    while (i <= text.length - delimiter.length) {
        if (text[i] == '\\') {
            i += 2
            continue
        }
        if (text[i] == '`') {
            val endTick = text.indexOf('`', i + 1)
            if (endTick > i) {
                i = endTick + 1
                continue
            }
        }
        if (text.startsWith(delimiter, i)) return i
        i++
    }
    return -1
}

private fun findClosingSingleStar(text: String, from: Int): Int {
    var i = from
    while (i < text.length) {
        when {
            text[i] == '\\' -> i += 2
            text[i] == '\n' -> return -1
            text.startsWith("**", i) -> i += 2
            text[i] == '*' && !text[i - 1].isWhitespace() -> return i
            else -> i++
        }
    }
    return -1
}

private fun trimTrailingUrlPunctuation(url: String): String {
    var end = url.length
    while (end > 0 && url[end - 1] in ".,;:!?。，、；：！？）》】\"") {
        end--
    }
    return url.substring(0, end)
}

private fun stripInlineMarkers(text: String): String =
    text.replace("**", "").replace("~~", "").replace("`", "").trim()

private fun AnnotatedString.Builder.appendAutoLinkedPlain(
    chunk: String,
    linkStyle: TextLinkStyles,
    linkContext: AiLinkContext,
    context: Context,
    open: (Route) -> Unit,
) {
    val thread = linkContext.defaultThread
    val users = linkContext.knownUsers
    if (thread == null && users.isEmpty()) {
        append(chunk)
        return
    }
    data class AutoHit(val range: IntRange, val label: String, val url: String)
    val hits = ArrayList<AutoHit>()
    if (thread != null) {
        val (board, tid) = thread
        for (m in AutoFloorRegex.findAll(chunk)) {
            val posStr = m.groupValues[1].ifEmpty { m.groupValues[2].ifEmpty { m.groupValues[3] } }
            val pos = posStr.toIntOrNull() ?: continue
            hits.add(AutoHit(m.range, m.value, "byr://thread/$board/$tid#pos=$pos"))
        }
    }
    if (users.isNotEmpty()) {
        // Match longest alias first so "alice_wu" wins over "alice".
        val sortedAliases = users.entries
            .filter { (alias, uid) -> alias.length >= 2 && uid.isNotBlank() && !uid.startsWith("IWhisper") }
            .sortedByDescending { it.key.length }
        for ((alias, uid) in sortedAliases) {
            val isAsciiWord = alias.all { it.isLetterOrDigit() || it == '_' || it == '-' }
            val pattern = if (isAsciiWord) {
                Regex("""(?<![A-Za-z0-9_-])@?${Regex.escape(alias)}(?![A-Za-z0-9_-])""")
            } else {
                Regex("""@?${Regex.escape(alias)}""")
            }
            for (m in pattern.findAll(chunk)) {
                hits.add(AutoHit(m.range, m.value, "byr://user/$uid"))
            }
        }
    }
    if (hits.isEmpty()) {
        append(chunk)
        return
    }
    hits.sortWith(compareBy<AutoHit> { it.range.first }.thenByDescending { it.range.last - it.range.first })
    var cursor = 0
    for (hit in hits) {
        if (hit.range.first < cursor) continue
        if (hit.range.first > cursor) append(chunk.substring(cursor, hit.range.first))
        withLink(LinkAnnotation.Clickable("ai-auto", linkStyle) {
            openAiLink(hit.url, hit.label.removePrefix("@"), context, open)
        }) {
            append(hit.label)
        }
        cursor = hit.range.last + 1
    }
    if (cursor < chunk.length) append(chunk.substring(cursor))
}
