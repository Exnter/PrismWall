package com.prismwall.app.domain.model

enum class MediaType {
    IMAGE,
    VIDEO,
    ANIMATED_IMAGE
}

enum class ScaleMode {
    FILL,
    FIT,
    FIT_BLUR,
    STRETCH,
    ORIGINAL
}

enum class IntervalUnit(val millisMultiplier: Long) {
    MINUTES(60_000L),
    HOURS(3_600_000L),
    DAYS(86_400_000L)
}

enum class VideoLoopMode {
    INFINITE,
    ADVANCE_AFTER_LOOPS
}

enum class ScreenTarget {
    ALL,
    COMPACT_COVER,
    EXPANDED_MAIN
}

enum class ScreenPosture {
    COMPACT_COVER,
    EXPANDED_MAIN
}

enum class RuleType {
    TIME,
    LOCATION,
    SCREEN_POSTURE,
    DARK_MODE
}

enum class WidgetActionType {
    NEXT_WALLPAPER,
    PREVIOUS_WALLPAPER,
    PAUSE_RESUME,
    NEXT_ALBUM,
    SWITCH_ALBUM,
    OPEN_CURRENT,
    OPEN_APP
}

data class AppSettings(
    // Rotation & triggers
    val rotationEnabled: Boolean = true,
    val isPaused: Boolean = false,
    val intervalValue: Int = 30,
    val intervalUnit: IntervalUnit = IntervalUnit.MINUTES,
    val changeOnUnlock: Boolean = false,
    val changeOnDoubleTap: Boolean = true,
    val randomOrder: Boolean = true,
    val syncLockscreenStatic: Boolean = false,

    // Display & visuals
    val scaleMode: ScaleMode = ScaleMode.FILL,
    val parallaxEnabled: Boolean = true,
    val forcePortrait: Boolean = false,
    val transitionDurationMs: Int = 450,
    val darkenAmount: Float = 0.0f,       // 0.0 .. 0.85
    val brightness: Float = 0.0f,         // -0.5 .. 0.5
    val saturation: Float = 1.0f,         // 0.0 .. 2.0
    val hueDegrees: Float = 0.0f,         // -180 .. 180
    val blurAmount: Float = 0.0f,         // 0.0 .. 1.0

    // Video engine
    val videoMuted: Boolean = true,
    val videoVolume: Float = 0.0f,        // 0.0 .. 1.0
    val videoSpeed: Float = 1.0f,         // 0.25 .. 2.0
    val videoLoopMode: VideoLoopMode = VideoLoopMode.INFINITE,
    val videoLoopCountBeforeAdvance: Int = 2,
    val pauseVideoOnPowerSaver: Boolean = true,
    val computeDynamicColorsForVideo: Boolean = true,

    // Folder sync
    val autoRescanEnabled: Boolean = true,
    val autoRescanIntervalHours: Int = 6,

    // Runtime state (independent cover & main screen slots for foldables)
    val currentItemId: Long = -1L,
    val currentAlbumId: Long = -1L,
    val lastChangeTimestamp: Long = 0L,
    val activeRuleId: Long = -1L,
    val coverCurrentItemId: Long = -1L,
    val coverLastChangeTimestamp: Long = 0L,
    val mainCurrentItemId: Long = -1L,
    val mainLastChangeTimestamp: Long = 0L,
    val lastError: String? = null
) {
    val intervalMillis: Long
        get() = intervalValue.coerceAtLeast(1).toLong() * intervalUnit.millisMultiplier

    fun itemIdFor(posture: ScreenPosture): Long = when (posture) {
        ScreenPosture.COMPACT_COVER -> if (coverCurrentItemId > 0L) coverCurrentItemId else currentItemId
        ScreenPosture.EXPANDED_MAIN -> if (mainCurrentItemId > 0L) mainCurrentItemId else currentItemId
    }

    fun lastChangeFor(posture: ScreenPosture): Long = when (posture) {
        ScreenPosture.COMPACT_COVER -> if (coverLastChangeTimestamp > 0L) coverLastChangeTimestamp else lastChangeTimestamp
        ScreenPosture.EXPANDED_MAIN -> if (mainLastChangeTimestamp > 0L) mainLastChangeTimestamp else lastChangeTimestamp
    }
}

/**
 * Normalized [0f..1f] top-down crop rectangle applied non-destructively in OpenGL ES
 * for both images and videos.
 */
data class NormalizedCropRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0.05f)
    val height: Float get() = (bottom - top).coerceAtLeast(0.05f)

    fun serialize(): String = "$left,$top,$right,$bottom"

    companion object {
        val FULL = NormalizedCropRect(0f, 0f, 1f, 1f)

        fun parse(raw: String?): NormalizedCropRect? {
            if (raw.isNullOrBlank()) return null
            val parts = raw.split(',')
            if (parts.size != 4) return null
            val l = parts[0].toFloatOrNull() ?: return null
            val t = parts[1].toFloatOrNull() ?: return null
            val r = parts[2].toFloatOrNull() ?: return null
            val b = parts[3].toFloatOrNull() ?: return null
            if (r - l < 0.05f || b - t < 0.05f) return null
            return NormalizedCropRect(
                left = l.coerceIn(0f, 0.95f),
                top = t.coerceIn(0f, 0.95f),
                right = r.coerceIn(0.05f, 1f),
                bottom = b.coerceIn(0.05f, 1f)
            )
        }

        /**
         * Computes the largest centered crop rectangle inside a [mediaAspect] frame
         * that matches [targetAspect], scaled down by [zoom] (>= 1f).
         */
        fun centeredForAspect(
            mediaAspect: Float,
            targetAspect: Float,
            zoom: Float = 1f,
            centerX: Float = 0.5f,
            centerY: Float = 0.5f
        ): NormalizedCropRect {
            val safeMedia = mediaAspect.coerceIn(0.1f, 10f)
            val safeTarget = targetAspect.coerceIn(0.1f, 10f)
            val safeZoom = zoom.coerceIn(1f, 4f)
            val baseW: Float
            val baseH: Float
            if (safeMedia > safeTarget) {
                baseH = 1f
                baseW = (safeTarget / safeMedia).coerceIn(0.05f, 1f)
            } else {
                baseW = 1f
                baseH = (safeMedia / safeTarget).coerceIn(0.05f, 1f)
            }
            val w = (baseW / safeZoom).coerceIn(0.05f, 1f)
            val h = (baseH / safeZoom).coerceIn(0.05f, 1f)
            val l = (centerX - w / 2f).coerceIn(0f, 1f - w)
            val t = (centerY - h / 2f).coerceIn(0f, 1f - h)
            return NormalizedCropRect(l, t, l + w, t + h)
        }
    }
}

fun ScreenTarget.allows(posture: ScreenPosture): Boolean = when (this) {
    ScreenTarget.ALL -> true
    ScreenTarget.COMPACT_COVER -> posture == ScreenPosture.COMPACT_COVER
    ScreenTarget.EXPANDED_MAIN -> posture == ScreenPosture.EXPANDED_MAIN
}

data class AlbumWithStats(
    val id: Long,
    val name: String,
    val isEnabled: Boolean,
    val sortOrder: Int,
    val createdAt: Long,
    val screenTarget: ScreenTarget,
    val itemCount: Int,
    val imageCount: Int,
    val videoCount: Int,
    val coverUri: String?,
    val coverMediaType: MediaType?
)

data class ScanSummary(
    val addedCount: Int,
    val removedCount: Int,
    val scannedFolders: Int,
    val error: String? = null
)

data class EvaluationContext(
    val nowMillis: Long = System.currentTimeMillis(),
    val dayOfWeekBit: Int, // 1=Mon, 2=Tue, 4=Wed, 8=Thu, 16=Fri, 32=Sat, 64=Sun
    val minuteOfDay: Int,  // 0..1439
    val latitude: Double? = null,
    val longitude: Double? = null,
    val posture: ScreenPosture = ScreenPosture.COMPACT_COVER,
    val isDarkMode: Boolean = false
)

object DayMask {
    const val MON = 1 shl 0
    const val TUE = 1 shl 1
    const val WED = 1 shl 2
    const val THU = 1 shl 3
    const val FRI = 1 shl 4
    const val SAT = 1 shl 5
    const val SUN = 1 shl 6
    const val WEEKDAYS = MON or TUE or WED or THU or FRI
    const val WEEKENDS = SAT or SUN
    const val EVERYDAY = WEEKDAYS or WEEKENDS
}
