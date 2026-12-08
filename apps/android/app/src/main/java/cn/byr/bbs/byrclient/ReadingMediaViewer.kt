package cn.byr.bbs.byrclient

import android.Manifest
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val ViewerBackground = Color.Black
private const val MinImageScale = 1f
private const val MaxImageScale = 4f

/**
 * Zoom and pan shared by the picture viewport and its header/footer controls.
 * Scale never drops below 1 so the picture keeps a meaningful FIT_CENTER
 * baseline, and panning is bounded to the scaled overflow at any zoom level.
 */
internal class ImageZoomState {
    var scale by mutableFloatStateOf(1f)
    var offset by mutableStateOf(Offset.Zero)
    var viewport by mutableStateOf(IntSize.Zero)

    fun adjust(factor: Float, pan: Offset = Offset.Zero) {
        scale = (scale * factor).coerceIn(MinImageScale, MaxImageScale)
        val boundsX = viewport.width * ((scale - 1f) / 2).coerceAtLeast(0f)
        val boundsY = viewport.height * ((scale - 1f) / 2).coerceAtLeast(0f)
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
 * Full-screen picture viewer shown without the root app bar. The image is
 * decoded from the original downloaded bytes, presented FIT_CENTER over a
 * black viewport that fills the available screen, and keeps pinch/pan zoom
 * across save and rotation. Saving goes to the system gallery by default,
 * with the system document picker as a visible fallback when permission is
 * refused or the gallery write fails.
 */
@Composable
internal fun ReadingImageViewer(route: Route, model: ForumViewModel, result: MediaResult, retry: () -> Unit) {
    val context = LocalContext.current
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val returnBack: () -> Unit = { backDispatcher?.onBackPressed() }
    val zoom = remember(route.id) { ImageZoomState() }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf("") }
    var offerPicker by remember { mutableStateOf(false) }
    var savedToGallery by remember(route.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val fileName = remember(route.id, route.label) { mediaFileName(route.id, route.label) }
    val imageMime = remember(route.id, route.label) { readingImageMimeFor(route.id, route.label) }

    fun saveToGallery() {
        val source = result.file ?: return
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
    val requestSave: () -> Unit = {
        if (!saving && result.file != null) {
            if (ReadingGallery.hasLegacyPermission(context)) saveToGallery()
            else permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    Box(Modifier.fillMaxSize().background(ViewerBackground).testTag("media-screen")) {
        val file = result.file
        when {
            file != null -> Box(
                Modifier.fillMaxSize().onSizeChanged { zoom.viewport = it }
                    .pointerInput(route.id) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (zoom.scale > 1.05f) zoom.reset() else zoom.adjust(2.5f)
                            },
                        )
                    }
                    .transformable(rememberTransformableState { factor, pan, _ -> zoom.adjust(factor, pan) })
                    .testTag("media-image"),
            ) {
                ReadingImage(
                    Modifier.fillMaxSize().graphicsLayer {
                        scaleX = zoom.scale
                        scaleY = zoom.scale
                        translationX = zoom.offset.x
                        translationY = zoom.offset.y
                    },
                    route.label.ifBlank { "原图" }, file = file, maxPixels = 4096,
                )
            }
            result.error.isNotEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ReadingFailure(result.error, "media-retry") { retry() }
            }
            else -> Box(Modifier.fillMaxSize().testTag("media-loading"), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
        }

        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color.Black.copy(alpha = .62f))
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = returnBack, modifier = Modifier.testTag("media-back")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
            }
            Text(
                route.label.ifBlank { "原图" },
                Modifier.weight(1f).padding(horizontal = 4.dp),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val saveEnabled = result.file != null && !saving
            TextButton(
                onClick = requestSave,
                enabled = saveEnabled,
                modifier = Modifier.testTag("media-save"),
            ) {
                Text(
                    if (saving) "正在保存…" else "保存",
                    color = if (saveEnabled) Color.White else Color.White.copy(alpha = 0.38f),
                )
            }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = .62f))
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (savedToGallery) {
                Text(
                    "已保存到相册",
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).testTag("media-save-success"),
                    color = Color.White,
                )
            }
            if (saveError.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) { ReadingFailure(saveError, "media-save-error") }
                    if (offerPicker && result.file != null && !saving) {
                        TextButton(
                            onClick = { pickerLauncher.launch(fileName) },
                            modifier = Modifier.testTag("media-save-picker"),
                        ) { Text("改用系统保存", color = Color.White) }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val canZoomOut = zoom.scale > MinImageScale
                val canZoomIn = zoom.scale < MaxImageScale
                TextButton(
                    onClick = { zoom.adjust(.8f) },
                    enabled = canZoomOut,
                    modifier = Modifier.testTag("media-zoom-out"),
                ) { Text("缩小", color = if (canZoomOut) Color.White else Color.White.copy(alpha = 0.38f)) }
                TextButton(onClick = zoom::reset, modifier = Modifier.testTag("media-zoom-reset")) {
                    Text("缩放 ${(zoom.scale * 100).toInt()}%", color = Color.White)
                }
                TextButton(
                    onClick = { zoom.adjust(1.25f) },
                    enabled = canZoomIn,
                    modifier = Modifier.testTag("media-zoom-in"),
                ) { Text("放大", color = if (canZoomIn) Color.White else Color.White.copy(alpha = 0.38f)) }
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
