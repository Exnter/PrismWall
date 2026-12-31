package com.prismwall.app.data.media

import android.content.ContentResolver
import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import com.prismwall.app.data.local.WallpaperItemEntity
import com.prismwall.app.domain.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

data class InspectedMedia(
    val uri: String,
    val displayName: String,
    val mediaType: MediaType,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val fileSizeBytes: Long
)

class MediaInspector(private val context: Context) {

    private val resolver: ContentResolver = context.contentResolver

    suspend fun inspect(uri: Uri): InspectedMedia? = withContext(Dispatchers.IO) {
        val docFile = runCatching { DocumentFile.fromSingleUri(context, uri) }.getOrNull()
        val displayName = queryDisplayName(uri)
            ?: docFile?.name
            ?: uri.lastPathSegment?.substringAfterLast('/')
            ?: "wallpaper_${System.currentTimeMillis()}"

        val rawMime = resolver.getType(uri)
            ?: docFile?.type
            ?: guessMimeFromName(displayName)
            ?: return@withContext null

        val mime = rawMime.lowercase(Locale.US)
        val mediaType = classifyMediaType(mime, displayName) ?: return@withContext null

        val fileSize = queryFileSize(uri) ?: docFile?.length() ?: 0L

        return@withContext when (mediaType) {
            MediaType.VIDEO -> inspectVideo(uri, displayName, mime, fileSize)
            MediaType.IMAGE, MediaType.ANIMATED_IMAGE -> inspectImage(uri, displayName, mediaType, mime, fileSize)
        }
    }

    fun isSupportedMimeOrName(mime: String?, name: String?): MediaType? {
        val effectiveMime = mime?.lowercase(Locale.US)
            ?: name?.let { guessMimeFromName(it) }
            ?: return null
        return classifyMediaType(effectiveMime, name.orEmpty())
    }

    private fun classifyMediaType(mime: String, name: String): MediaType? {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return when {
            mime == "image/gif" || ext == "gif" -> MediaType.ANIMATED_IMAGE
            mime == "image/webp" || ext == "webp" -> {
                // Treat webp as IMAGE by default; renderer detects animated webp automatically
                MediaType.IMAGE
            }
            mime.startsWith("video/") || ext in VIDEO_EXTENSIONS -> MediaType.VIDEO
            mime.startsWith("image/") || ext in IMAGE_EXTENSIONS -> MediaType.IMAGE
            else -> null
        }
    }

    private fun guessMimeFromName(name: String): String? {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext.isEmpty()) return null
        return when (ext) {
            "mp4", "m4v" -> "video/mp4"
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            "mov" -> "video/quicktime"
            "3gp", "3gpp" -> "video/3gpp"
            "avi" -> "video/x-msvideo"
            "ts", "m2ts" -> "video/mp2t"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "avif" -> "image/avif"
            "heic", "heif" -> "image/heif"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "bmp" -> "image/bmp"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        }
    }

    private fun inspectImage(
        uri: Uri,
        displayName: String,
        mediaType: MediaType,
        mime: String,
        fileSize: Long
    ): InspectedMedia? {
        var width = 0
        var height = 0
        var detectedType = mediaType
        runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeStream(stream, null, opts)
                width = opts.outWidth.coerceAtLeast(0)
                height = opts.outHeight.coerceAtLeast(0)
            }
        }
        // Detect animated WebP header ("ANIM" chunk) cleanly without decoding frames
        if (mime == "image/webp" || displayName.endsWith(".webp", ignoreCase = true)) {
            if (isAnimatedWebP(uri)) {
                detectedType = MediaType.ANIMATED_IMAGE
            }
        }
        return InspectedMedia(
            uri = uri.toString(),
            displayName = displayName,
            mediaType = detectedType,
            mimeType = mime,
            width = width,
            height = height,
            durationMs = 0L,
            fileSizeBytes = fileSize
        )
    }

    private fun isAnimatedWebP(uri: Uri): Boolean {
        return runCatching {
            resolver.openInputStream(uri)?.use { input ->
                val header = ByteArray(1024)
                val read = input.read(header)
                if (read < 32) return@use false
                val text = String(header, 0, read, Charsets.ISO_8859_1)
                text.contains("ANIM") || text.contains("ANMF")
            } ?: false
        }.getOrDefault(false)
    }

    private fun inspectVideo(
        uri: Uri,
        displayName: String,
        mime: String,
        fileSize: Long
    ): InspectedMedia {
        var width = 0
        var height = 0
        var duration = 0L
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            if (rot == 90 || rot == 270) {
                width = rawH
                height = rawW
            } else {
                width = rawW
                height = rawH
            }
        } catch (_: Throwable) {
            // Keep metadata as 0 if extractor cannot inspect (ExoPlayer can still decode many formats)
        } finally {
            runCatching { retriever.release() }
        }
        return InspectedMedia(
            uri = uri.toString(),
            displayName = displayName,
            mediaType = MediaType.VIDEO,
            mimeType = mime,
            width = width,
            height = height,
            durationMs = duration.coerceAtLeast(0L),
            fileSizeBytes = fileSize
        )
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private fun queryFileSize(uri: Uri): Long? {
        return runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
            }
        }.getOrNull()
    }

    fun toEntity(albumId: Long, info: InspectedMedia, sourceFolderId: Long? = null): WallpaperItemEntity {
        return WallpaperItemEntity(
            albumId = albumId,
            uri = info.uri,
            displayName = info.displayName,
            mediaType = info.mediaType,
            mimeType = info.mimeType,
            width = info.width,
            height = info.height,
            durationMs = info.durationMs,
            fileSizeBytes = info.fileSizeBytes,
            sourceFolderId = sourceFolderId
        )
    }

    companion object {
        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "bmp", "heic", "heif", "avif")
        private val VIDEO_EXTENSIONS = setOf("mp4", "m4v", "webm", "mkv", "mov", "3gp", "3gpp", "avi", "ts")
    }
}
