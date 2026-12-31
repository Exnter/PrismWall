package com.prismwall.app.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.prismwall.app.domain.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

class MediaBitmapLoader(private val context: Context) {

    /**
     * Decodes a bitmap safely with inSampleSize + EXIF rotation applied, never exceeding [maxDim]
     * on its longer side to avoid OOM crashes on high-megapixel camera photos.
     */
    suspend fun loadSampledBitmap(
        uri: Uri,
        mediaType: MediaType,
        maxDim: Int = 2560
    ): Bitmap? = withContext(Dispatchers.IO) {
        return@withContext when (mediaType) {
            MediaType.VIDEO -> extractVideoFrame(uri, maxDim)
            MediaType.IMAGE, MediaType.ANIMATED_IMAGE -> decodeImageBitmap(uri, maxDim)
        }
    }

    fun decodeImageBitmap(uri: Uri, maxDim: Int = 2560): Bitmap? {
        return runCatching {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return@runCatching null

            val orientation = readExifOrientation(uri)
            val oriented = applyExifOrientation(decoded, orientation)

            // Final exact downscale if still larger than maxDim
            val longest = max(oriented.width, oriented.height)
            if (longest > maxDim) {
                val scale = maxDim.toFloat() / longest.toFloat()
                val scaled = Bitmap.createScaledBitmap(
                    oriented,
                    (oriented.width * scale).roundToInt().coerceAtLeast(1),
                    (oriented.height * scale).roundToInt().coerceAtLeast(1),
                    true
                )
                if (scaled !== oriented) oriented.recycle()
                scaled
            } else {
                oriented
            }
        }.getOrNull()
    }

    fun extractVideoFrame(uri: Uri, maxDim: Int = 1080, timeUs: Long = 500_000L): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return null
            val longest = max(raw.width, raw.height)
            if (longest > maxDim) {
                val scale = maxDim.toFloat() / longest.toFloat()
                val scaled = Bitmap.createScaledBitmap(
                    raw,
                    (raw.width * scale).roundToInt().coerceAtLeast(1),
                    (raw.height * scale).roundToInt().coerceAtLeast(1),
                    true
                )
                if (scaled !== raw) raw.recycle()
                scaled
            } else {
                raw
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Crops an image using normalized [cropRect] in [0f..1f] coordinates and saves to internal
     * files/cropped/, returning a readable FileProvider URI.
     */
    suspend fun saveCroppedCopy(sourceUri: Uri, cropRect: RectF): Uri? = withContext(Dispatchers.IO) {
        val bitmap = decodeImageBitmap(sourceUri, maxDim = 3200) ?: return@withContext null
        try {
            val left = (cropRect.left.coerceIn(0f, 0.95f) * bitmap.width).roundToInt()
            val top = (cropRect.top.coerceIn(0f, 0.95f) * bitmap.height).roundToInt()
            val right = (cropRect.right.coerceIn(0.05f, 1f) * bitmap.width).roundToInt()
            val bottom = (cropRect.bottom.coerceIn(0.05f, 1f) * bitmap.height).roundToInt()
            val w = (right - left).coerceAtLeast(16).coerceAtMost(bitmap.width - left)
            val h = (bottom - top).coerceAtLeast(16).coerceAtMost(bitmap.height - top)

            val cropped = Bitmap.createBitmap(bitmap, left, top, w, h)
            val outDir = File(context.filesDir, "cropped").apply { mkdirs() }
            val outFile = File(outDir, "crop_${System.currentTimeMillis()}.jpg")
            FileOutputStream(outFile).use { fos ->
                cropped.compress(Bitmap.CompressFormat.JPEG, 94, fos)
            }
            if (cropped !== bitmap) cropped.recycle()
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        } catch (_: Throwable) {
            null
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun readExifOrientation(uri: Uri): Int {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return runCatching {
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap) bitmap.recycle()
            rotated
        }.getOrDefault(bitmap)
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        var longest = max(width, height)
        while (longest / 2 >= maxDim) {
            sample *= 2
            longest /= 2
        }
        return sample
    }
}
