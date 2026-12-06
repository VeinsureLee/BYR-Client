package cn.byr.bbs.byrclient

import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Audio page for a downloaded forum asset. The file is fetched through the
 * authenticated reading asset path into the private cache, then played from
 * that local file; the OAuth token never leaves the app. Saving still uses the
 * system document picker so the audio file behaves like an ordinary
 * attachment when the user wants a copy.
 */
@Composable
internal fun ReadingAudioScene(route: Route, model: ForumViewModel, result: MediaResult, retry: () -> Unit) {
    val context = LocalContext.current
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val epoch by model.sessionEpoch.collectAsState()
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val fileName = remember(route.id, route.label) { mediaFileName(route.id, route.label) }
    val mime = remember(route.id, route.label) {
        readingAudioMime(route.id, route.label)
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(readingExtension(fileName))
            ?: "audio/*"
    }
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
    Column(
        Modifier.fillMaxSize().testTag("media-audio-screen").padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Routes opened as audio or as an attachment keep the root app bar,
        // which already shows the title and return action. A sniffed audio
        // download arrives through the picture route with that bar hidden, so
        // only then does the scene paint its own return row.
        if (route.target != "file" && route.target != "audio") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { backDispatcher?.onBackPressed() }, modifier = Modifier.testTag("media-back")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
                Text(
                    route.label.ifBlank { fileName.ifBlank { "音频" } },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        val file = result.file
        if (file == null) {
            if (result.error.isNotEmpty()) ReadingFailure(result.error, "media-retry", retry)
            else LinearProgressIndicator(Modifier.fillMaxWidth().testTag("media-loading"))
        } else {
            ReadingAudioPlayer(file, route.label.ifBlank { fileName }, epoch, retry)
            if (saveError.isNotEmpty()) ReadingFailure(saveError, "media-save-error")
            Button(
                onClick = { launcher.launch(fileName) },
                enabled = !saving,
                modifier = Modifier.fillMaxWidth().testTag("media-save"),
            ) {
                Text(if (saving) "正在保存…" else "保存音频")
            }
        }
    }
}
