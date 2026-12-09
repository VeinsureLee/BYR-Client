package cn.byr.bbs.byrclient

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Movie
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.Locale

internal data class MediaResult(val file: File? = null, val error: String = "")

/**
 * Fetches one protected asset once. Callers that start a download only on a
 * deliberate action (an in-place audio row) await this from their own
 * [LaunchedEffect]; [readingAsset] wraps it for content that loads eagerly.
 */
internal suspend fun readingFetch(model: ForumViewModel, url: String, priority: Boolean = false): MediaResult {
    if (url.isBlank()) return MediaResult()
    return try {
        MediaResult(file = model.asset(url, priority = priority))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        MediaResult(error = failure.message.orEmpty().ifBlank { "无法加载文件" })
    }
}

@Composable
internal fun readingAsset(
    model: ForumViewModel,
    url: String,
    revision: Int = 0,
    priority: Boolean = false,
): MediaResult {
    var result by remember(model, url) {
        mutableStateOf(
            model.cachedAssetFile(url)?.let { MediaResult(file = it) } ?: MediaResult(),
        )
    }
    LaunchedEffect(model, url, revision, priority) {
        if (url.isBlank()) return@LaunchedEffect
        if (revision == 0) {
            val cached = model.cachedAssetFile(url)
            if (cached != null) {
                result = MediaResult(file = cached)
                return@LaunchedEffect
            }
        } else {
            model.invalidateCachedAsset(result.file)
            result = MediaResult()
        }
        result = readingFetch(model, url, priority = priority)
    }
    return result
}

@Composable
internal fun ReadingAvatar(
    user: JSONObject,
    model: ForumViewModel,
    size: Dp = 48.dp,
    open: (() -> Unit)?,
) {
    val label = readingUser(user)
    val url = user.readingText("face_url").takeUnless { user.readingText("id").startsWith("IWhisper") }.orEmpty()
    val result = readingAsset(model, url)
    val modifier = if (open == null) Modifier else Modifier.clickable(onClick = open)
    Box(
        modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        val file = result.file
        if (file == null) {
            Text(label.take(1), color = MaterialTheme.colorScheme.onSecondaryContainer, fontWeight = FontWeight.SemiBold)
        } else {
            ReadingImage(modifier = Modifier.fillMaxSize(), label = "$label 的头像", file = file, maxPixels = 160, crop = true)
        }
    }
}

/**
 * Drops whitespace-only text at the two ends of a parsed run and trims the
 * surrounding whitespace from the first and last text part. Forum markup often
 * wraps a letter or a reply in blank lines, which then showed up as an extra
 * gap before the opening and after the closing line while neighbouring posts
 * had none. Media and emoji parts count as content, so a body that starts with
 * a picture is left alone.
 */
internal fun readingTrimmedBlock(parts: List<JSONObject>): List<JSONObject> {
    fun isText(part: JSONObject) = part.optInt("Kind") == 0
    fun isBlankText(part: JSONObject) = isText(part) && part.optString("Text").isBlank()
    var first = 0
    var last = parts.lastIndex
    while (first <= last && isBlankText(parts[first])) first++
    while (last >= first && isBlankText(parts[last])) last--
    if (first > last) return emptyList()
    val run = parts.subList(first, last + 1)
    return run.mapIndexed { offset, part ->
        val head = offset == 0 && isText(part)
        val tail = offset == run.lastIndex && isText(part)
        if (!head && !tail) return@mapIndexed part
        val text = part.optString("Text")
        val trimmed = when {
            head && tail -> text.trim()
            head -> text.trimStart()
            else -> text.trimEnd()
        }
        if (trimmed.isEmpty()) null else JSONObject(part.toString()).put("Text", trimmed)
    }.filterNotNull()
}

@Composable
internal fun ReadingBody(
    parts: List<JSONObject>,
    model: ForumViewModel,
    open: (Route) -> Unit,
    audio: ReadingAudioSession? = null,
    audioScope: String = "",
    paragraphSpacing: Dp = 8.dp,
) {
    // Whitespace-only groups at the two ends of a paragraph are noise: with the
    // 8dp gap between groups they become a visible blank line that a short
    // reply does not have. Trimming every text group's edges makes the gap
    // between blocks uniform whatever the markup wrapped them in.
    val groups = remember(parts, audio != null) {
        val groups = mutableListOf<List<JSONObject>>()
        var inline = mutableListOf<JSONObject>()
        fun flush() {
            if (inline.isNotEmpty()) groups.add(readingTrimmedBlock(inline))
            inline = mutableListOf()
        }
        for (part in parts) {
            val kind = part.optInt("Kind")
            val standaloneAudio = audio != null && kind == 4 &&
                readingAudioMime(part.readingText("URL"), part.readingText("Text")) != null
            if (kind in listOf(1, 2) || standaloneAudio) {
                flush()
                groups.add(listOf(part))
            } else {
                inline.add(part)
            }
        }
        flush()
        groups.filter(List<JSONObject>::isNotEmpty)
    }
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(paragraphSpacing)) {
            for ((groupIndex, group) in groups.withIndex()) {
                when (val kind = group.first().optInt("Kind")) {
                    1, 2 -> {
                        val part = group.first()
                        // The raw text is kept for audio rows so a blank label
                        // falls back to the file name from the URL instead of
                        // the generic download caption.
                        val text = part.readingText("Text")
                        val label = text.ifBlank { if (kind == 1) "查看图片" else "下载附件" }
                        val url = part.readingText("FullURL").ifBlank { part.readingText("URL") }
                        if (kind == 1) {
                            val preview = part.readingText("URL").ifBlank { url }
                            model.readingCache.putMediaPreview(url, preview)
                            key(groupIndex, url, preview) {
                                var decodeFailed by remember(preview) { mutableStateOf(false) }
                                val result = readingAsset(model, preview)
                                Box(
                                    Modifier.fillMaxWidth().aspectRatio(1.8f).clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .clickable(enabled = url.isNotEmpty()) { open(Route("media", label, id = url)) }
                                        .testTag("post-image"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    val file = result.file
                                    when {
                                        file != null && !decodeFailed -> ReadingImage(
                                            Modifier.fillMaxSize(),
                                            label,
                                            file = file,
                                            maxPixels = 900,
                                            onDecodeFailed = {
                                                model.invalidateCachedAsset(file)
                                                decodeFailed = true
                                            },
                                        )
                                        decodeFailed || result.error.isNotEmpty() -> Text(
                                            "点此查看原图",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        else -> Text(
                                            "正在加载图片",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        } else if (audio != null && readingAudioMime(url, text) != null) {
                            // A recognizable audio attachment plays in the
                            // floor body; the player detail page is no longer
                            // needed to start it.
                            ReadingInlineAudio(audio, "$audioScope-$groupIndex", url, text, model)
                        } else {
                            TextButton(
                                onClick = { open(Route("media", label, id = url, target = "file")) },
                                enabled = url.isNotEmpty(),
                            ) { Text(label) }
                        }
                    }
                    4 -> {
                        // Only a recognizable audio link was split out into
                        // its own group; other links stay in their paragraph.
                        val part = group.first()
                        val url = part.readingText("URL")
                        if (audio != null && readingAudioMime(url, part.readingText("Text")) != null) {
                            val label = part.readingText("Text").ifBlank { "音频" }
                            ReadingInlineAudio(audio, "$audioScope-$groupIndex", url, label, model)
                        } else {
                            ReadingParagraph(group, open)
                        }
                    }
                    else -> ReadingParagraph(group, open)
                }
            }
        }
    }
}

@Composable
private fun ReadingParagraph(parts: List<JSONObject>, open: (Route) -> Unit) {
    val linkColor = MaterialTheme.colorScheme.primary
    val quoteColor = MaterialTheme.colorScheme.onSurfaceVariant
    val inline = remember(parts) {
        buildMap {
            parts.forEachIndexed { index, part ->
                val name = part.readingText("URL")
                if (part.optInt("Kind") == 3 && name.matches(Regex("em[a-zA-Z0-9]+\\.gif"))) {
                    put(
                        "emoji-$index",
                        InlineTextContent(Placeholder(21.sp, 21.sp, PlaceholderVerticalAlign.TextCenter)) {
                            ReadingImage(Modifier.fillMaxSize(), part.readingText("Text"), asset = "em/$name", maxPixels = 110)
                        },
                    )
                }
            }
        }
    }
    val text = remember(parts, linkColor, quoteColor) {
        buildAnnotatedString {
            parts.forEachIndexed { index, part ->
                val label = part.optString("Text")
                val style = part.readingObject("Style")
                val kind = part.optInt("Kind")
                val url = part.readingText("URL")
                when {
                    kind == 3 && inline.containsKey("emoji-$index") -> appendInlineContent("emoji-$index", label.ifEmpty { "表情" })
                    // A direct link whose URL announces an audio file opens the
                    // in-app player instead of handing the authenticated URL to
                    // a browser.
                    kind == 4 && readingAudioMime(url) != null ->
                        withLink(LinkAnnotation.Clickable(
                            tag = "audio:$url",
                            styles = TextLinkStyles(style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
                            linkInteractionListener = { open(Route("media", label.ifBlank { "音频" }, id = url, target = "audio")) },
                        )) { append(label) }
                    kind == 4 && Uri.parse(url).scheme?.lowercase(Locale.ROOT) in listOf("http", "https") ->
                        withLink(LinkAnnotation.Url(url, TextLinkStyles(style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)))) {
                            append(label)
                        }
                    else -> withStyle(SpanStyle(
                        fontWeight = if (style.optBoolean("Bold")) FontWeight.SemiBold else null,
                        fontStyle = if (style.optBoolean("Italic")) FontStyle.Italic else null,
                        textDecoration = if (style.optBoolean("Underline")) TextDecoration.Underline else null,
                        color = if (style.optBoolean("Quote")) quoteColor else androidx.compose.ui.graphics.Color.Unspecified,
                    )) { append(label) }
                }
            }
        }
    }
    Text(text, style = MaterialTheme.typography.bodyLarge, inlineContent = inline)
}

@Composable
internal fun ReadingMedia(route: Route, model: ForumViewModel) {
    var revision by remember(route.id) { mutableIntStateOf(0) }
    val result = readingAsset(model, route.id, revision, priority = true)
    val retry: () -> Unit = { revision++ }
    val kind = readingMediaKind(route.id, route.label, route.target)
    // A picture route with no usable extension may actually be an audio
    // download; a signature check promotes it to the player. Known image
    // extensions and explicit attachments never pay for the sniff.
    val sniffed = remember(result.file, kind) {
        if (result.file != null && kind != ReadingMediaKind.Audio && !readingLooksLikeImage(route.id, route.label)) {
            sniffAudioMime(result.file)
        } else null
    }
    when {
        sniffed != null -> ReadingAudioScene(route, model, result, retry)
        kind == ReadingMediaKind.Image -> ReadingImageViewer(route, model, result, retry)
        kind == ReadingMediaKind.Audio -> ReadingAudioScene(route, model, result, retry)
        else -> ReadingFileScene(route, model, result, retry)
    }
}

internal fun mediaFileName(raw: String, label: String): String {
    val path = runCatching { Uri.parse(raw).lastPathSegment }.getOrNull().orEmpty()
    return (path.ifBlank { label }).replace(Regex("[/\\\\:]"), "-").trim().ifBlank { "BYR-下载" }
}

private data class ImageContent(
    val sourceFile: File? = null,
    val sourceAsset: String? = null,
    val drawable: Drawable? = null,
    val movie: Movie? = null,
)

@Composable
internal fun ReadingImage(
    modifier: Modifier,
    label: String,
    file: File? = null,
    asset: String? = null,
    maxPixels: Int,
    crop: Boolean = false,
    onDecodeFailed: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var content by remember(file, asset, maxPixels) { mutableStateOf<ImageContent?>(null) }
    LaunchedEffect(file, asset, maxPixels) {
        val decoded = withContext(Dispatchers.IO) {
            runCatching { decodeReadingImage(context, file, asset, maxPixels) }.getOrNull()
        }
        if (decoded != null) {
            content = decoded.copy(sourceFile = file, sourceAsset = asset)
        } else {
            content = null
            onDecodeFailed?.invoke()
        }
    }
    val image = content?.takeIf { it.sourceFile == file && it.sourceAsset == asset }
    if (image == null) {
        // Never flash raw attachment filenames (e.g. hex hashes) while decoding
        // or after a decode failure; callers render clean progress/retry chrome.
        Box(modifier)
        return
    }
    val movie = image.movie
    if (movie != null) {
        AndroidView(
            factory = { MovieView(it, movie, label) },
            modifier = modifier,
        )
    } else {
        AndroidView(
            factory = { ImageView(it).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES } },
            modifier = modifier,
            onReset = null,
            onRelease = { view ->
                if (Build.VERSION.SDK_INT >= 28) (view.drawable as? AnimatedImageDrawable)?.stop()
                view.setImageDrawable(null)
            },
            update = { view ->
                view.contentDescription = label
                view.scaleType = if (crop) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
                if (view.drawable !== image.drawable) {
                    if (Build.VERSION.SDK_INT >= 28) (view.drawable as? AnimatedImageDrawable)?.stop()
                    view.setImageDrawable(image.drawable)
                    if (Build.VERSION.SDK_INT >= 28) (image.drawable as? AnimatedImageDrawable)?.start()
                }
            },
        )
    }
}

private fun decodeReadingImage(context: Context, file: File?, asset: String?, maxPixels: Int): ImageContent {
    if (Build.VERSION.SDK_INT >= 28) {
        val source = if (file != null) ImageDecoder.createSource(file)
            else ImageDecoder.createSource(context.assets, requireNotNull(asset))
        val drawable = ImageDecoder.decodeDrawable(source) { decoder, info, _ ->
            val size = info.size
            val max = maxOf(size.width, size.height)
            if (max > maxPixels) {
                decoder.setTargetSize(
                    (size.width.toLong() * maxPixels / max).toInt().coerceAtLeast(1),
                    (size.height.toLong() * maxPixels / max).toInt().coerceAtLeast(1),
                )
            }
        }
        return ImageContent(drawable = drawable)
    }
    fun stream() = file?.inputStream() ?: context.assets.open(requireNotNull(asset))
    val gif = stream().use { input ->
        val header = ByteArray(6)
        input.read(header) == header.size && String(header, Charsets.US_ASCII) in listOf("GIF87a", "GIF89a")
    }
    if (gif) {
        val movie = stream().use { Movie.decodeStream(it) }
        if (movie != null && movie.width() > 0 && movie.height() > 0 &&
            maxOf(movie.width(), movie.height()) <= maxOf(maxPixels, 1600)
        ) return ImageContent(movie = movie)
    }
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    stream().use { BitmapFactory.decodeStream(it, null, options) }
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (maxOf(options.outHeight, options.outWidth) / options.inSampleSize > maxPixels) options.inSampleSize *= 2
    val bitmap = stream().use { BitmapFactory.decodeStream(it, null, options) } ?: error("无法读取图片")
    return ImageContent(drawable = android.graphics.drawable.BitmapDrawable(context.resources, bitmap))
}

@Suppress("DEPRECATION")
private class MovieView(context: Context, private val movie: Movie, label: String) : View(context) {
    private val started = SystemClock.uptimeMillis()

    init {
        contentDescription = label
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val duration = movie.duration().coerceAtLeast(1)
        movie.setTime(((SystemClock.uptimeMillis() - started) % duration).toInt())
        val scale = minOf(width.toFloat() / movie.width(), height.toFloat() / movie.height())
        canvas.save()
        canvas.translate((width - movie.width() * scale) / 2, (height - movie.height() * scale) / 2)
        canvas.scale(scale, scale)
        movie.draw(canvas, 0f, 0f)
        canvas.restore()
        if (isShown && duration > 1) postInvalidateOnAnimation()
    }
}
