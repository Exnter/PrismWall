package com.prismwall.app.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.prismwall.app.domain.model.DayMask
import com.prismwall.app.domain.model.MediaType
import com.prismwall.app.domain.model.NormalizedCropRect
import com.prismwall.app.domain.model.RuleType
import com.prismwall.app.domain.model.ScaleMode
import com.prismwall.app.domain.model.ScreenPosture
import com.prismwall.app.domain.model.ScreenTarget
import com.prismwall.app.domain.model.WidgetActionType

@Entity(tableName = "albums")
data class AlbumEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val isEnabled: Boolean = true,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val screenTarget: ScreenTarget = ScreenTarget.ALL
)

@Entity(
    tableName = "wallpaper_items",
    foreignKeys = [
        ForeignKey(
            entity = AlbumEntity::class,
            parentColumns = ["id"],
            childColumns = ["albumId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["albumId"]),
        Index(value = ["albumId", "uri"], unique = true),
        Index(value = ["sourceFolderId"])
    ]
)
data class WallpaperItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val albumId: Long,
    val uri: String,
    val displayName: String,
    val mediaType: MediaType,
    val mimeType: String,
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0L,
    val fileSizeBytes: Long = 0L,
    val dateAdded: Long = System.currentTimeMillis(),
    val sourceFolderId: Long? = null,
    // Flexible per-item overrides (screen target, dual-screen GPU crop, video trim & speed)
    val screenTarget: ScreenTarget = ScreenTarget.ALL,
    val coverCrop: String? = null,
    val mainCrop: String? = null,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L, // 0 means full length
    val playbackSpeedOverride: Float? = null,
    val scaleModeOverride: ScaleMode? = null,
    val lastShownAt: Long = 0L,
    val playCount: Int = 0,
    val isMissing: Boolean = false
) {
    fun cropFor(posture: ScreenPosture): NormalizedCropRect? = when (posture) {
        ScreenPosture.COMPACT_COVER -> NormalizedCropRect.parse(coverCrop)
        ScreenPosture.EXPANDED_MAIN -> NormalizedCropRect.parse(mainCrop)
    }
}

@Entity(
    tableName = "watched_folders",
    foreignKeys = [
        ForeignKey(
            entity = AlbumEntity::class,
            parentColumns = ["id"],
            childColumns = ["albumId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["albumId"]),
        Index(value = ["albumId", "treeUri"], unique = true)
    ]
)
data class WatchedFolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val albumId: Long,
    val treeUri: String,
    val displayPath: String,
    val includeSubfolders: Boolean = true,
    val includeImages: Boolean = true,
    val includeVideos: Boolean = true,
    val lastScannedAt: Long = 0L,
    val lastAddedCount: Int = 0,
    val lastRemovedCount: Int = 0
)

@Entity(
    tableName = "rules",
    foreignKeys = [
        ForeignKey(
            entity = AlbumEntity::class,
            parentColumns = ["id"],
            childColumns = ["targetAlbumId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["targetAlbumId"])]
)
data class RuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val type: RuleType,
    val targetAlbumId: Long,
    val isEnabled: Boolean = true,
    val priority: Int = 0,
    // Time rule fields
    val daysOfWeekMask: Int = DayMask.EVERYDAY,
    val startMinuteOfDay: Int = 8 * 60,
    val endMinuteOfDay: Int = 18 * 60,
    // Location rule fields
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val radiusMeters: Float = 300f,
    // Posture rule field
    val postureTarget: ScreenPosture = ScreenPosture.EXPANDED_MAIN,
    // Dark mode rule field
    val darkModeTarget: Boolean = true
)

@Entity(tableName = "widget_configs")
data class WidgetConfigEntity(
    @PrimaryKey val appWidgetId: Int,
    val actionType: WidgetActionType = WidgetActionType.NEXT_WALLPAPER,
    val targetAlbumId: Long? = null,
    val label: String = "",
    val textColor: Int = 0xFFFFFFFF.toInt(),
    val showBackground: Boolean = true
)

@Entity(
    tableName = "playback_history",
    indices = [Index(value = ["shownAt"])]
)
data class PlaybackHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val itemId: Long,
    val albumId: Long,
    val shownAt: Long = System.currentTimeMillis()
)
