package cn.byr.bbs.byrclient

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * One playback slot shared by every audio row of a thread body. Attachments
 * and rich-text audio links announce themselves before anything is fetched;
 * activating one releases the previous player, and the slot lives only as
 * long as the thread is open.
 */
internal class ReadingAudioSession {
    var active by mutableStateOf<String?>(null)
        private set

    fun activate(key: String) {
        active = key
    }

    fun release(key: String) {
        if (active == key) active = null
    }

    fun stop() {
        active = null
    }
}

/**
 * In-place audio row for a post body. Until [ReadingAudioSession.activate] is
 * called it shows only the file name and a 48dp play button, so the asset is
 * not downloaded and no player exists. A press fetches the file once and hands
 * it to [ReadingAudioPlayer], which autoplays and keeps pause, progress and
 * resume in this same row.
 */
@Composable
internal fun ReadingInlineAudio(
    session: ReadingAudioSession,
    key: String,
    url: String,
    label: String,
    model: ForumViewModel,
) {
    val epoch by model.sessionEpoch.collectAsState()
    val name = remember(url, label) { label.ifBlank { mediaFileName(url, "音频") } }
    val active = session.active == key
    // Inactive rows are addressed by their unique key. While loading or
    // failed, the active row also carries the shared `media-audio` tag; once
    // the player is built that tag comes from ReadingAudioPlayer itself, so
    // it never appears twice in the tree.
    val containerTag = if (active) "media-audio" else "media-audio-$key"
    // The URL is part of the identity: an edited floor can shift the group
    // order, and the row must then load the new file instead of replaying the
    // previous one.
    var revision by remember(key, url, epoch) { mutableIntStateOf(0) }
    var result by remember(key, url, epoch) { mutableStateOf<MediaResult?>(null) }

    // Leaving the thread, changing account or scrolling this row out of the
    // list drops the slot so the player cannot keep playing in the background.
    DisposableEffect(key, url) { onDispose { session.release(key) } }

    if (!active) {
        // Tapping the row or its play button starts the same flow; nothing is
        // fetched until one of them is pressed.
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clickable(enabled = url.isNotBlank()) { session.activate(key) }
                .testTag(containerTag),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                name,
                Modifier.weight(1f).testTag("media-audio-file-$key"),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            OutlinedButton(
                onClick = { session.activate(key) },
                enabled = url.isNotBlank(),
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("media-audio-play-$key"),
            ) { Text("播放") }
        }
        return
    }

    LaunchedEffect(key, url, active, revision, epoch) {
        if (!active || result?.file != null) return@LaunchedEffect
        result = null
        result = readingFetch(model, url)
    }

    val loaded = result
    val file = loaded?.file
    when {
        file != null -> Column(Modifier.fillMaxWidth().testTag("media-audio-$key")) {
            ReadingAudioPlayer(file, name, epoch) {
                result = null
                revision++
            }
        }
        loaded?.error?.isNotEmpty() == true -> Column(
            Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag(containerTag),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                name,
                Modifier.fillMaxWidth().testTag("media-audio-file-$key"),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                loaded.error,
                Modifier.testTag("media-audio-error-$key"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { revision++ },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("media-audio-retry-$key"),
                ) { Text("重试") }
                OutlinedButton(
                    onClick = { session.release(key) },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("media-audio-cancel-$key"),
                ) { Text("取消") }
            }
        }
        else -> Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(containerTag),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                name,
                Modifier.weight(1f).testTag("media-audio-file-$key"),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            LinearProgressIndicator(Modifier.testTag("media-audio-loading-$key"))
        }
    }
}
