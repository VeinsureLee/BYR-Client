package cn.byr.bbs.byrclient

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.io.File

private enum class AudioStatus { Loading, Ready, Playing, Failed }

/**
 * Inline audio player for a single downloaded file. The file is played from
 * the private cache through a local file descriptor only, so the OAuth token
 * never reaches a third-party player. The player is created on the main thread
 * inside [DisposableEffect] so it can never outlive the page: a cancelled job
 * could otherwise leak a prepared MediaPlayer. Playback stops whenever the
 * composable leaves the page or the account generation changes.
 */
@Composable
internal fun ReadingAudioPlayer(file: File, label: String, epoch: Int, retry: () -> Unit) {
    var status by remember(file, epoch) { mutableStateOf(AudioStatus.Loading) }
    var failure by remember(file, epoch) { mutableStateOf("") }
    var position by remember(file, epoch) { mutableIntStateOf(0) }
    var duration by remember(file, epoch) { mutableIntStateOf(0) }
    var dragging by remember(file, epoch) { mutableStateOf(false) }
    var dragPosition by remember(file, epoch) { mutableFloatStateOf(0f) }
    var player by remember(file, epoch) { mutableStateOf<MediaPlayer?>(null) }
    // A failed song keeps the same cached file, so the retry button must
    // rebuild the player rather than only re-fetching the asset.
    var attempt by remember(file, epoch) { mutableIntStateOf(0) }

    DisposableEffect(file, epoch, attempt) {
        status = AudioStatus.Loading
        failure = ""
        position = 0
        duration = 0
        val media = MediaPlayer()
        var preparing = true
        var released = false

        fun release() {
            if (released) return
            released = true
            preparing = false
            runCatching { media.release() }
            player = null
        }

        fun fail(message: String) {
            if (released) return
            preparing = false
            failure = message
            status = AudioStatus.Failed
        }

        try {
            // Source comes from the private cache; the descriptor may be
            // closed as soon as setDataSource has taken it.
            media.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            file.inputStream().use { media.setDataSource(it.fd) }
            media.setOnPreparedListener { prepared ->
                if (released || !preparing) return@setOnPreparedListener
                preparing = false
                player = prepared
                duration = runCatching { prepared.duration }.getOrDefault(0).coerceAtLeast(0)
                status = AudioStatus.Playing
                runCatching { prepared.start() }.onFailure {
                    fail(it.message.orEmpty().ifBlank { "无法播放这段音频" })
                }
            }
            media.setOnCompletionListener { if (!released) status = AudioStatus.Ready }
            media.setOnErrorListener { _, _, _ ->
                fail("音频播放失败，可能格式不受支持")
                true
            }
            media.prepareAsync()
        } catch (error: Exception) {
            fail(error.message.orEmpty().ifBlank { "无法播放这段音频" })
            release()
        }

        onDispose { release() }
    }

    // Poll the player only while something is audible; a paused player keeps
    // its last reported position.
    LaunchedEffect(status, player) {
        val media = player ?: return@LaunchedEffect
        while (status == AudioStatus.Playing) {
            delay(250)
            position = runCatching { media.currentPosition }.getOrDefault(position)
            duration = runCatching { media.duration }.getOrDefault(duration).coerceAtLeast(duration)
        }
    }

    Column(Modifier.fillMaxWidth().testTag("media-audio").padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when {
            status == AudioStatus.Loading -> {
                Text("正在加载音频…", style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(Modifier.fillMaxWidth().testTag("media-audio-loading"))
            }
            status == AudioStatus.Failed -> {
                ReadingFailure(failure.ifBlank { "无法播放这段音频" }, "media-audio-retry") {
                    attempt++
                    retry()
                }
            }
            else -> {
                Text(label.ifBlank { "音频" }, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val total = duration.toFloat().coerceAtLeast(1f)
                    val shown = if (dragging) dragPosition else position.toFloat()
                    Slider(
                        value = shown.coerceIn(0f, total),
                        onValueChange = { dragging = true; dragPosition = it },
                        onValueChangeFinished = {
                            player?.runCatching {
                                seekTo(dragPosition.toInt())
                                position = dragPosition.toInt()
                            }
                            dragging = false
                        },
                        valueRange = 0f..total,
                        modifier = Modifier.weight(1f).testTag("media-audio-progress"),
                    )
                    Text(
                        "${formatAudioTime(if (dragging) dragPosition.toInt() else position)} / ${formatAudioTime(duration)}",
                        Modifier.padding(start = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                OutlinedButton(
                    onClick = {
                        val media = player ?: return@OutlinedButton
                        if (status == AudioStatus.Playing) {
                            media.runCatching { pause() }
                            status = AudioStatus.Ready
                        } else {
                            media.runCatching {
                                if (media.currentPosition >= media.duration && media.duration > 0) seekTo(0)
                                start()
                            }
                            status = AudioStatus.Playing
                        }
                    },
                    modifier = Modifier.testTag("media-audio-toggle"),
                ) {
                    Text(if (status == AudioStatus.Playing) "暂停" else "播放")
                }
            }
        }
    }
}

private fun formatAudioTime(millis: Int): String {
    val total = (millis / 1000).coerceAtLeast(0)
    val minutes = total / 60
    val seconds = total % 60
    return "%d:%02d".format(minutes, seconds)
}
