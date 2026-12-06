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
import android.webkit.MimeTypeMap
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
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
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.Locale

private data class MediaResult(val file: File? = null, val error: String = "")

@Composable
private fun readingAsset(model: ForumViewModel, url: String, revision: Int = 0): MediaResult {
    var result by remember(model, url) { mutableStateOf(MediaResult()) }
    LaunchedEffect(model, url, revision) {
        if (url.isBlank()) return@LaunchedEffect
        result = MediaResult()
        try {
            result = MediaResult(file = model.asset(url))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            result = MediaResult(error = failure.message.orEmpty().ifBlank { "无法加载文件" })
        }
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

@Composable
internal fun ReadingBody(parts: List<JSONObject>, model: ForumViewModel, open: (Route) -> Unit) {
    val groups = remember(parts) {
        val groups = mutableListOf<List<JSONObject>>()
        var inline = mutableListOf<JSONObject>()
        for (part in parts) {
            if (part.optInt("Kind") in listOf(1, 2)) {
                if (inline.isNotEmpty()) groups.add(inline)
                inline = mutableListOf()
                groups.add(listOf(part))
            } else {
                inline.add(part)
            }
        }
        if (inline.isNotEmpty()) groups.add(inline)
        groups
    }
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (group in groups) {
                when (val kind = group.first().optInt("Kind")) {
                    1, 2 -> {
                        val part = group.first()
                        val label = part.readingText("Text").ifBlank { if (kind == 1) "查看图片" else "下载附件" }
                        val url = part.readingText("FullURL").ifBlank { part.readingText("URL") }
                        if (kind == 1) {
                            val preview = part.readingText("URL").ifBlank { url }
                            val result = readingAsset(model, preview)
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(1.8f).clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable(enabled = url.isNotEmpty()) { open(Route("media", label, id = url)) }
                                    .testTag("post-image"),
                                contentAlignment = Alignment.Center,
                            ) {
                                val file = result.file
                                if (file != null) ReadingImage(Modifier.fillMaxSize(), label, file = file, maxPixels = 900)
                                else Text(if (result.error.isNotEmpty()) "点此查看原图" else "正在加载图片", style = MaterialTheme.typography.bodySmall)
                            }
                        } else {
                            TextButton(
                                onClick = { open(Route("media", label, id = url, target = "file")) },
                                enabled = url.isNotEmpty(),
                            ) { Text(label) }
                        }
                    }
                    else -> ReadingParagraph(group)
                }
            }
        }
    }
}

@Composable
private fun ReadingParagraph(parts: List<JSONObject>) {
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
    val context = LocalContext.current
    var revision by remember(route.id) { mutableIntStateOf(0) }
    val result = readingAsset(model, route.id, revision)
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val fileName = remember(route.id, route.label) {
        val path = Uri.parse(route.id).lastPathSegment.orEmpty()
        path.ifBlank { route.label }.replace(Regex("[/\\\\:]"), "-").ifBlank { "BYR-下载" }
    }
    val extension = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
        ?: if (route.target == "file") "application/octet-stream" else "image/*"
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { destination ->
        val source = result.file
        if (source != null && destination != null) {
            saving = true
            saveError = ""
            scope.launch {
                try {
                    model.saveAsset(source, destination)
                    Toast.makeText(context, "已保存", Toast.LENGTH_SHORT).show()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    saveError = failure.message.orEmpty().ifBlank { "保存失败，请重试" }
                } finally {
                    saving = false
                }
            }
        }
    }
    Column(Modifier.fillMaxSize().testTag("media-screen").padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val file = result.file
        if (file == null) {
            if (result.error.isNotEmpty()) ReadingFailure(result.error, "media-retry") { revision++ }
            else LinearProgressIndicator(Modifier.fillMaxWidth().testTag("media-loading"))
        } else {
            if (route.target != "file") {
                var scale by remember(route.id) { mutableStateOf(1f) }
                var offset by remember(route.id) { mutableStateOf(Offset.Zero) }
                var viewport by remember { mutableStateOf(IntSize.Zero) }
                fun adjust(zoom: Float, pan: Offset = Offset.Zero) {
                    scale = (scale * zoom).coerceIn(.25f, 4f)
                    val boundsX = viewport.width * ((scale - 1f) / 2).coerceAtLeast(0f)
                    val boundsY = viewport.height * ((scale - 1f) / 2).coerceAtLeast(0f)
                    offset = Offset((offset.x + pan.x).coerceIn(-boundsX, boundsX), (offset.y + pan.y).coerceIn(-boundsY, boundsY))
                }
                val transform = rememberTransformableState { zoom, pan, _ ->
                    adjust(zoom, pan)
                }
                Box(
                    Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .onSizeChanged { viewport = it }.transformable(transform).testTag("media-image"),
                ) {
                    ReadingImage(
                        Modifier.fillMaxSize().graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        },
                        route.label.ifBlank { "原图" }, file = file, maxPixels = 2400,
                    )
                }
                Row(
                    Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { adjust(.8f) }, enabled = scale > .25f, modifier = Modifier.testTag("media-zoom-out")) { Text("缩小") }
                    TextButton(onClick = { scale = 1f; offset = Offset.Zero }, modifier = Modifier.testTag("media-zoom-reset")) {
                        Text("缩放 ${(scale * 100).toInt()}%")
                    }
                    TextButton(onClick = { adjust(1.25f) }, enabled = scale < 4f, modifier = Modifier.testTag("media-zoom-in")) { Text("放大") }
                }
            } else {
                Text(fileName, style = MaterialTheme.typography.titleLarge)
            }
            if (saveError.isNotEmpty()) ReadingFailure(saveError, "media-save-error")
            Button(
                onClick = { launcher.launch(fileName) },
                enabled = !saving,
                modifier = Modifier.fillMaxWidth().testTag("media-save"),
            ) {
                Text(if (saving) "正在保存…" else if (route.target == "file") "保存附件" else "保存原图")
            }
        }
    }
}

private data class ImageContent(val drawable: Drawable? = null, val movie: Movie? = null)

@Composable
private fun ReadingImage(
    modifier: Modifier,
    label: String,
    file: File? = null,
    asset: String? = null,
    maxPixels: Int,
    crop: Boolean = false,
) {
    val context = LocalContext.current
    var content by remember(file, asset, maxPixels) { mutableStateOf<ImageContent?>(null) }
    LaunchedEffect(file, asset, maxPixels) {
        content = withContext(Dispatchers.IO) {
            runCatching { decodeReadingImage(context, file, asset, maxPixels) }.getOrNull()
        }
    }
    val image = content
    if (image == null) {
        Box(modifier, contentAlignment = Alignment.Center) { Text(label, style = MaterialTheme.typography.bodySmall) }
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
