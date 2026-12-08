package cn.byr.bbs.byrclient

import android.net.Uri
import java.io.File
import java.io.InputStream
import java.util.Locale

/**
 * Kind of a reading media route as presented by the media page. The enum is
 * deliberately small: the page only has to distinguish a picture viewer, an
 * inline audio player and the ordinary "save through the system picker" file.
 */
internal enum class ReadingMediaKind { Image, Audio, File }

internal const val READING_AUDIO_MIME = "audio/*"

private val audioExtensions = mapOf(
    "mp3" to "audio/mpeg",
    "m4a" to "audio/mp4",
    "aac" to "audio/aac",
    "wav" to "audio/x-wav",
    "ogg" to "audio/ogg",
    "oga" to "audio/ogg",
    "opus" to "audio/ogg",
    "flac" to "audio/flac",
    "amr" to "audio/amr",
    "wma" to "audio/x-ms-wma",
    "mid" to "audio/midi",
    "midi" to "audio/midi",
    "ape" to "audio/x-ape",
    "weba" to "audio/webm",
)

private val imageExtensions = setOf(
    "png", "jpg", "jpeg", "gif", "webp", "bmp", "heic", "heif", "avif", "svg",
)

/** Extension of the last path segment, ignoring a query string or fragment. */
internal fun readingExtension(raw: String): String {
    val path = runCatching { Uri.parse(raw).lastPathSegment }.getOrNull().orEmpty()
        .ifBlank { raw.substringBefore('?').substringBefore('#') }
    val name = path.substringAfterLast('/').substringAfterLast('\\')
    return name.substringAfterLast('.', "").lowercase(Locale.ROOT)
}

internal fun readingAudioMime(raw: String, displayName: String = ""): String? {
    val fromUrl = audioExtensions[readingExtension(raw)]
    if (fromUrl != null) return fromUrl
    return audioExtensions[readingExtension(displayName)]
}

internal fun readingLooksLikeImage(raw: String, displayName: String = ""): Boolean =
    readingExtension(raw) in imageExtensions || readingExtension(displayName) in imageExtensions

/**
 * Classifies a route without touching the network. Routes explicitly opened
 * as attachments (`target == "file"`) stay files unless they are recognised
 * audio, which the reader plays inline while still offering 保存附件.
 */
internal fun readingMediaKind(url: String, label: String, target: String): ReadingMediaKind {
    if (target == "audio") return ReadingMediaKind.Audio
    if (readingAudioMime(url, label) != null) return ReadingMediaKind.Audio
    if (target == "file") return ReadingMediaKind.File
    return ReadingMediaKind.Image
}

internal fun readingImageMimeFor(url: String, label: String): String =
    when (readingExtension(url).ifBlank { readingExtension(label) }) {
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "bmp" -> "image/bmp"
        "heic", "heif" -> "image/heic"
        "avif" -> "image/avif"
        "svg" -> "image/svg+xml"
        else -> "image/jpeg"
    }

/**
 * Reads the leading bytes of a downloaded asset and returns an audio MIME when
 * the signature matches a format MediaPlayer understands. This covers links
 * whose URL has no extension (for example a forum attachment download).
 */
internal fun sniffAudioMime(file: File?): String? {
    if (file == null || file.length() < 12L) return null
    val header = ByteArray(16)
    val read = runCatching { file.inputStream().use { it.readAtMost(header) } }.getOrDefault(0)
    if (read < 8) return null
    return sniffAudioHeader(header, read)
}

private fun InputStream.readAtMost(buffer: ByteArray): Int {
    var total = 0
    while (total < buffer.size) {
        val count = read(buffer, total, buffer.size - total)
        if (count <= 0) break
        total += count
    }
    return total
}

internal fun sniffAudioHeader(bytes: ByteArray, length: Int = bytes.size): String? {
    fun at(index: Int): Int = if (index < length) bytes[index].toInt() and 0xFF else -1

    fun ascii(start: Int, count: Int): String =
        buildString { for (i in start until start + count) append(at(i).takeIf { it >= 0 }?.toChar() ?: '\u0000') }

    val begin = String(bytes, 0, minOf(length, 4), Charsets.ISO_8859_1)
    when {
        begin.startsWith("ID3") -> return "audio/mpeg"
        // MPEG frame sync: 11 set bits. Layer bits exclude reserved values.
        at(0) == 0xFF && at(1) and 0xE0 == 0xE0 -> return "audio/mpeg"
        begin == "fLaC" -> return "audio/flac"
        begin == "OggS" -> return "audio/ogg"
        begin == "RIFF" && ascii(8, 4) == "WAVE" -> return "audio/x-wav"
        begin == "FORM" && ascii(8, 4) in setOf("AIFF", "AIFC") -> return "audio/aiff"
        begin == "#!AMR" || begin == "#!AMR-WB" -> return "audio/amr"
        ascii(4, 4) == "ftyp" -> {
            // Only audio-specific brands; isom/mp42 are also used by video.
            val brand = ascii(8, 4).lowercase(Locale.ROOT)
            if (brand in setOf("m4a ", "m4b ", "m4p ")) return "audio/mp4"
        }
        ascii(0, 4) == "MAC " -> return "audio/x-ape"
        begin == "MThd" -> return "audio/midi"
    }
    return null
}
