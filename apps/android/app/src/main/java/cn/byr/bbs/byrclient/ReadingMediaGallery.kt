package cn.byr.bbs.byrclient

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Pictures album used for both the MediaStore and the pre-scoped-storage path. */
internal const val READING_PICTURES_ALBUM = "BYR Client"

internal class GalleryPermissionDenied : Exception("需要存储权限才能保存到相册")

/**
 * Saves a downloaded image into the system picture library. Android 10+ uses
 * MediaStore with the pending flag so a half-written file never appears in the
 * gallery; Android 7–9 writes to the public Pictures album and asks the media
 * scanner to index it, which needs the legacy storage permission.
 */
internal object ReadingGallery {
    fun hasLegacyPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 29 ||
            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    suspend fun save(context: Context, source: File, displayName: String, mime: String): Uri =
        withContext(Dispatchers.IO) {
            // The download URL often carries no usable extension (a forum
            // attachment path or a proxied avatar), so trust the bytes rather
            // than the route when choosing the name and MIME type.
            val detected = detectPictureMime(source) ?: mime
            val name = safePictureName(displayName, detected)
            if (Build.VERSION.SDK_INT >= 29) saveToMediaStore(context, source, name, detected)
            else saveToLegacyPictures(context, source, name, detected)
        }

    private fun saveToMediaStore(context: Context, source: File, name: String, mime: String): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$READING_PICTURES_ALBUM")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("无法创建相册文件")
        try {
            val output = resolver.openOutputStream(uri) ?: throw IllegalStateException("无法写入相册文件")
            output.use { target -> source.inputStream().use { it.copyTo(target) } }
            val publish = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            if (resolver.update(uri, publish, null, null) <= 0) throw IllegalStateException("无法完成相册文件")
            return uri
        } catch (failure: Exception) {
            // Remove the incomplete row so the gallery never keeps a 0-byte
            // or truncated picture after a failed copy.
            runCatching { resolver.delete(uri, null, null) }
            throw failure
        }
    }

    @Suppress("DEPRECATION")
    private fun saveToLegacyPictures(context: Context, source: File, name: String, mime: String): Uri {
        if (!hasLegacyPermission(context)) throw GalleryPermissionDenied()
        val album = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), READING_PICTURES_ALBUM)
        if (!album.isDirectory && !album.mkdirs()) throw IllegalStateException("无法创建相册目录")
        val stem = name.substringBeforeLast('.', name)
        val extension = name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
        // Reserve the name atomically so a concurrent save can never overwrite
        // an existing picture.
        var target: File? = null
        var index = 0
        while (index < 1_000) {
            val candidate = File(album, if (index == 0) name else "$stem (${index})$extension")
            if (candidate.createNewFile()) {
                target = candidate
                break
            }
            index++
        }
        val destination = target ?: throw IllegalStateException("相册中同名文件过多，请重命名后重试")
        try {
            source.inputStream().use { input -> destination.outputStream().use { input.copyTo(it) } }
        } catch (failure: Exception) {
            destination.delete()
            throw failure
        }
        MediaScannerConnection.scanFile(context, arrayOf(destination.absolutePath), arrayOf(mime), null)
        return Uri.fromFile(destination)
    }

    /** Real image MIME from the decoded header, or null when unknown. */
    private fun detectPictureMime(source: File): String? = runCatching {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        source.inputStream().use { BitmapFactory.decodeStream(it, null, options) }
        options.outMimeType
    }.getOrNull()

    private fun safePictureName(displayName: String, mime: String): String {
        val cleaned = displayName.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "-").trim().trim('.')
        val base = cleaned.ifBlank { "BYR 图片" }
        val stem = base.substringBeforeLast('.', base).trimEnd('.').ifBlank { "BYR 图片" }
        val extension = when (mime) {
            "image/png" -> "png"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            "image/bmp" -> "bmp"
            "image/heic" -> "heic"
            "image/avif" -> "avif"
            "image/svg+xml" -> "svg"
            else -> "jpg"
        }
        // Always use the extension that matches the detected format so a PNG
        // saved from an extensionless route lands as .png, not .jpg.
        return "$stem.$extension"
    }
}
