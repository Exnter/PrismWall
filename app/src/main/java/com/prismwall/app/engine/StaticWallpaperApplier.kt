package com.prismwall.app.engine

import android.app.WallpaperManager
import android.content.Context
import android.net.Uri
import android.os.Build
import com.prismwall.app.data.media.MediaBitmapLoader
import com.prismwall.app.domain.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class StaticTarget {
    HOME,
    LOCK,
    BOTH
}

class StaticWallpaperApplier(
    private val context: Context,
    private val bitmapLoader: MediaBitmapLoader
) {
    suspend fun applyStatic(
        uri: Uri,
        mediaType: MediaType,
        target: StaticTarget
    ): Boolean = withContext(Dispatchers.IO) {
        val bitmap = bitmapLoader.loadSampledBitmap(uri, mediaType, maxDim = 2560) ?: return@withContext false
        try {
            val wm = WallpaperManager.getInstance(context)
            val flags = when (target) {
                StaticTarget.HOME -> WallpaperManager.FLAG_SYSTEM
                StaticTarget.LOCK -> WallpaperManager.FLAG_LOCK
                StaticTarget.BOTH -> WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                wm.setBitmap(bitmap, null, true, flags)
            } else {
                wm.setBitmap(bitmap)
            }
            true
        } catch (_: Throwable) {
            false
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }
}
