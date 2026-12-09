package cn.byr.bbs.byrclient

import android.Manifest
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

private val ViewerBackground = Color.Black
private const val MinImageScale = 1f
private const val MaxImageScale = 4f

/**
 * Zoom and pan state for the full-screen picture viewport. Scale never drops
 * below 1 so the picture keeps a FIT_CENTER baseline, and panning is bounded
 * to the scaled overflow at any zoom level.
 */
internal class ImageZoomState {
    var scale by mutableFloatStateOf(1f)
    var offset by mutableStateOf(Offset.Zero)
    var viewport by mutableStateOf(IntSize.Zero)

    fun adjust(factor: Float, pan: Offset = Offset.Zero) {
        scale = (scale * factor).coerceIn(MinImageScale, MaxImageScale)
        val boundsX = viewport.width * ((scale - 1f) / 2f).coerceAtLeast(0f)
        val boundsY = viewport.height * ((scale - 1f) / 2f).coerceAtLeast(0f)
        offset = Offset(
            (offset.x + pan.x).coerceIn(-boundsX, boundsX),
            (offset.y + pan.y).coerceIn(-boundsY, boundsY),
        )
    }

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }
}

/**
 * Minimalist, immersive full-screen picture viewer:
 * - Shows only Exit and Save controls (no filename hashes or zoom bars).
 * - Single tap toggles control visibility so the picture can be viewed cleanly.
 * - Double tap or pinch zooms and pans; at 1x scale, horizontal swipe left or
 *   right smoothly dismisses the viewer.
 * - Uses the already-cached inline preview as an immediate placeholder/fallback
 *   so multi-photo floors never flash errors or raw filenames.
 */
@Composable
internal fun ReadingImageViewer(route: Route, model: ForumViewModel, result: MediaResult, retry: () -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val returnBack: () -> Unit = { backDispatcher?.onBackPressed() }
    val returnBackState = rememberUpdatedState(returnBack)
    val zoom = remember(route.id) { ImageZoomState() }
    var controlsVisible by remember(route.id) { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf("") }
    var offerPicker by remember { mutableStateOf(false) }
    var savedToGallery by remember(route.id) { mutableStateOf(false) }
    var decodeFailed by remember(route.id, result.file) { mutableStateOf(false) }
    var swipeOffsetX by remember(route.id) { mutableFloatStateOf(0f) }
    var swipeSnapJob by remember(route.id) { mutableStateOf<Job?>(null) }
    var dismissed by remember(route.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val fileName = remember(route.id, route.label) { mediaFileName(route.id, route.label) }
    val imageMime = remember(route.id, route.label) { readingImageMimeFor(route.id, route.label) }
    val previewFile = remember(route.id, model) {
        model.readingCache.getMediaPreview(route.id)?.let { model.cachedAssetFile(it) }
    }
    val displayFile = when {
        result.file != null && !decodeFailed -> result.file
        previewFile != null -> previewFile
        else -> null
    }
    val saveSource = result.file?.takeUnless { decodeFailed } ?: previewFile

    LaunchedEffect(savedToGallery) {
        if (savedToGallery) {
            delay(1800)
            savedToGallery = false
        }
    }

    fun saveToGallery() {
        val source = saveSource ?: return
        saving = true
        saveError = ""
        offerPicker = false
        savedToGallery = false
        scope.launch {
            try {
                ReadingGallery.save(context, source, fileName, imageMime)
                savedToGallery = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (denied: GalleryPermissionDenied) {
                saveError = "没有存储权限，无法写入相册"
                offerPicker = true
            } catch (failure: Exception) {
                saveError = failure.message.orEmpty().ifBlank { "保存到相册失败，请重试" }
                offerPicker = true
            } finally {
                saving = false
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) saveToGallery() else {
            saveError = "没有存储权限，无法写入相册"
            offerPicker = true
        }
    }
    val pickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(imageMime)) { destination ->
        val source = saveSource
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
    val requestSave: () -> Unit = {
        if (!saving && saveSource != null) {
            if (ReadingGallery.hasLegacyPermission(context)) saveToGallery()
            else permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    val dismissThresholdPx = with(density) { 72.dp.toPx() }
    val viewportWidthPx = zoom.viewport.width.toFloat().coerceAtLeast(1f)
    val backdropAlpha = (1f - abs(swipeOffsetX) / (viewportWidthPx * 1.45f)).coerceIn(0.28f, 1f)

    Box(
        Modifier
            .fillMaxSize()
            .background(ViewerBackground.copy(alpha = backdropAlpha))
            .onSizeChanged { zoom.viewport = it }
            .pointerInput(route.id, dismissThresholdPx) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var mode = 0 // 0=undecided, 1=pinch/zoom, 2=pan-zoomed, 3=swipe-dismiss
                    var lastPos = down.position
                    var lastTime = down.uptimeMillis
                    var travelX = 0f
                    var travelY = 0f
                    var velocityX = 0f

                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val active = event.changes.filter { it.pressed }
                        if (active.isEmpty()) break

                        if (active.size >= 2) {
                            mode = 1
                            if (swipeOffsetX != 0f) {
                                swipeSnapJob?.cancel()
                                swipeOffsetX = 0f
                            }
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            if (zoomChange != 1f || panChange != Offset.Zero) {
                                zoom.adjust(zoomChange, panChange)
                            }
                            event.changes.forEach { it.consume() }
                            continue
                        }

                        if (mode == 1) {
                            // Transitioned back from multi-touch to one finger; reset anchor.
                            val ch = active.first()
                            lastPos = ch.position
                            lastTime = ch.uptimeMillis
                            mode = if (zoom.scale > 1.02f) 2 else 0
                            continue
                        }

                        val ch = active.firstOrNull { it.id == down.id } ?: active.first()
                        val delta = ch.position - lastPos
                        val dtMs = (ch.uptimeMillis - lastTime).coerceAtLeast(1L)
                        lastPos = ch.position
                        lastTime = ch.uptimeMillis
                        travelX += delta.x
                        travelY += delta.y

                        if (mode == 0) {
                            if (abs(travelX) > slop || abs(travelY) > slop) {
                                if (zoom.scale > 1.02f) {
                                    mode = 2
                                } else if (abs(travelX) > abs(travelY) * 1.15f) {
                                    mode = 3
                                    swipeSnapJob?.cancel()
                                } else {
                                    // Vertical drag at 1x does not dismiss (only horizontal swipe exits).
                                    break
                                }
                            }
                        }

                        when (mode) {
                            2 -> {
                                zoom.adjust(1f, delta)
                                ch.consume()
                            }
                            3 -> {
                                swipeOffsetX += delta.x
                                velocityX = delta.x * 1000f / dtMs
                                ch.consume()
                            }
                        }
                    }

                    if (mode == 3 && !dismissed) {
                        val committed = abs(swipeOffsetX) >= dismissThresholdPx ||
                            (abs(velocityX) >= 900f && swipeOffsetX * velocityX > 0f)
                        if (committed) {
                            dismissed = true
                            returnBackState.value()
                        } else {
                            val from = swipeOffsetX
                            swipeSnapJob?.cancel()
                            swipeSnapJob = scope.launch {
                                animate(from, 0f, animationSpec = tween(180)) { v, _ ->
                                    swipeOffsetX = v
                                }
                            }
                        }
                    }
                }
            }
            .pointerInput(route.id) {
                detectTapGestures(
                    onTap = { controlsVisible = !controlsVisible },
                    onDoubleTap = {
                        if (displayFile != null) {
                            if (zoom.scale > 1.05f) zoom.reset() else zoom.adjust(2.5f)
                        }
                    },
                )
            }
            .testTag("media-screen"),
    ) {
        when {
            displayFile != null -> Box(
                Modifier
                    .fillMaxSize()
                    .testTag("media-image"),
            ) {
                val showingFull = result.file != null && !decodeFailed && displayFile == result.file
                ReadingImage(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = zoom.scale
                            scaleY = zoom.scale
                            translationX = zoom.offset.x + swipeOffsetX
                            translationY = zoom.offset.y
                        },
                    label = "图片",
                    file = displayFile,
                    maxPixels = if (showingFull) 4096 else 1200,
                    onDecodeFailed = {
                        if (showingFull) {
                            model.invalidateCachedAsset(result.file)
                            decodeFailed = true
                        }
                    },
                )
                if (!showingFull && result.error.isEmpty()) {
                    CircularProgressIndicator(
                        color = Color.White.copy(alpha = 0.85f),
                        strokeWidth = 2.dp,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.End))
                            .padding(16.dp)
                            .size(20.dp),
                    )
                }
            }
            result.error.isNotEmpty() || decodeFailed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ReadingFailure(
                    result.error.ifBlank { "图片加载失败，请重试" },
                    "media-retry",
                ) {
                    decodeFailed = false
                    retry()
                }
            }
            else -> Box(Modifier.fillMaxSize().testTag("media-loading"), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
        }

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.48f),
                ) {
                    IconButton(
                        onClick = returnBack,
                        modifier = Modifier.size(44.dp).testTag("media-back"),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "退出",
                            tint = Color.White,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                val saveEnabled = saveSource != null && !saving
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = Color.Black.copy(alpha = 0.48f),
                ) {
                    TextButton(
                        onClick = requestSave,
                        enabled = saveEnabled,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("media-save"),
                    ) {
                        Text(
                            if (saving) "保存中…" else "保存",
                            color = if (saveEnabled) Color.White else Color.White.copy(alpha = 0.42f),
                        )
                    }
                }
            }
        }

        if (savedToGallery || saveError.isNotEmpty()) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (savedToGallery) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(20.dp),
                    ) {
                        Text(
                            "已保存到相册",
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("media-save-success"),
                            color = Color.White,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (saveError.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) { ReadingFailure(saveError, "media-save-error") }
                        if (offerPicker && saveSource != null && !saving) {
                            TextButton(
                                onClick = { pickerLauncher.launch(fileName) },
                                modifier = Modifier.testTag("media-save-picker"),
                            ) { Text("改用系统保存", color = Color.White) }
                        }
                    }
                }
            }
        }
    }
}

/** Ordinary attachment: keep the system document picker and Ask-to-save flow. */
@Composable
internal fun ReadingFileScene(route: Route, model: ForumViewModel, result: MediaResult, retry: () -> Unit) {
    val context = LocalContext.current
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val fileName = remember(route.id, route.label) { mediaFileName(route.id, route.label) }
    val extension = readingExtension(fileName)
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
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
    Column(Modifier.fillMaxSize().testTag("media-file-screen").padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val file = result.file
        if (file == null) {
            if (result.error.isNotEmpty()) ReadingFailure(result.error, "media-retry", retry)
            else LinearProgressIndicator(Modifier.fillMaxWidth().testTag("media-loading"))
        } else {
            Text(fileName, style = MaterialTheme.typography.titleLarge)
            if (saveError.isNotEmpty()) ReadingFailure(saveError, "media-save-error")
            Button(
                onClick = { launcher.launch(fileName) },
                enabled = !saving,
                modifier = Modifier.fillMaxWidth().testTag("media-save"),
            ) {
                Text(if (saving) "正在保存…" else "保存附件")
            }
        }
    }
}
