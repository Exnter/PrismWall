package com.prismwall.app.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.prismwall.app.domain.model.MediaType
import com.prismwall.app.domain.model.ScaleMode
import com.prismwall.app.domain.model.ScreenTarget
import kotlinx.coroutines.flow.Flow

@Dao
interface AlbumDao {
    @Query("SELECT * FROM albums ORDER BY sortOrder ASC, createdAt ASC")
    fun observeAll(): Flow<List<AlbumEntity>>

    @Query("SELECT * FROM albums ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun getAll(): List<AlbumEntity>

    @Query("SELECT * FROM albums WHERE isEnabled = 1 ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun getEnabled(): List<AlbumEntity>

    @Query("SELECT * FROM albums WHERE id = :id")
    suspend fun getById(id: Long): AlbumEntity?

    @Query("SELECT * FROM albums WHERE id = :id")
    fun observeById(id: Long): Flow<AlbumEntity?>

    @Query("SELECT * FROM albums WHERE LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun findByName(name: String): AlbumEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(album: AlbumEntity): Long

    @Update
    suspend fun update(album: AlbumEntity)

    @Query("UPDATE albums SET isEnabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE albums SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("UPDATE albums SET screenTarget = :target WHERE id = :id")
    suspend fun setScreenTarget(id: Long, target: ScreenTarget)

    @Query("DELETE FROM albums WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT COUNT(*) FROM albums")
    suspend fun count(): Int
}

@Dao
interface WallpaperItemDao {
    @Query("SELECT * FROM wallpaper_items ORDER BY dateAdded DESC")
    fun observeAll(): Flow<List<WallpaperItemEntity>>

    @Query("SELECT * FROM wallpaper_items WHERE albumId = :albumId ORDER BY dateAdded DESC, id DESC")
    fun observeByAlbum(albumId: Long): Flow<List<WallpaperItemEntity>>

    @Query("SELECT * FROM wallpaper_items WHERE albumId = :albumId AND isMissing = 0 ORDER BY dateAdded ASC, id ASC")
    suspend fun getAvailableByAlbum(albumId: Long): List<WallpaperItemEntity>

    @Query("SELECT * FROM wallpaper_items WHERE albumId IN (:albumIds) AND isMissing = 0 ORDER BY albumId ASC, dateAdded ASC, id ASC")
    suspend fun getAvailableByAlbums(albumIds: List<Long>): List<WallpaperItemEntity>

    @Query("SELECT * FROM wallpaper_items WHERE id = :id")
    suspend fun getById(id: Long): WallpaperItemEntity?

    @Query("SELECT * FROM wallpaper_items WHERE id = :id")
    fun observeById(id: Long): Flow<WallpaperItemEntity?>

    @Query("SELECT * FROM wallpaper_items WHERE sourceFolderId = :folderId")
    suspend fun getByFolder(folderId: Long): List<WallpaperItemEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM wallpaper_items WHERE albumId = :albumId AND uri = :uri)")
    suspend fun existsInAlbum(albumId: Long, uri: String): Boolean

    @Query(
        "SELECT EXISTS(SELECT 1 FROM wallpaper_items " +
            "WHERE albumId = :albumId AND displayName = :displayName AND fileSizeBytes = :fileSizeBytes)"
    )
    suspend fun existsByNameAndSize(albumId: Long, displayName: String, fileSizeBytes: Long): Boolean

    @Query("SELECT * FROM wallpaper_items WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<WallpaperItemEntity>

    @Query("SELECT COUNT(*) FROM wallpaper_items WHERE uri = :uri")
    suspend fun countByUri(uri: String): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(item: WallpaperItemEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<WallpaperItemEntity>): List<Long>

    @Update
    suspend fun update(item: WallpaperItemEntity)

    @Query("UPDATE wallpaper_items SET lastShownAt = :timestamp, playCount = playCount + 1, isMissing = 0 WHERE id = :id")
    suspend fun markShown(id: Long, timestamp: Long)

    @Query("UPDATE wallpaper_items SET isMissing = :missing WHERE id = :id")
    suspend fun markMissing(id: Long, missing: Boolean)

    @Query(
        "UPDATE wallpaper_items SET screenTarget = :screenTarget, coverCrop = :coverCrop, mainCrop = :mainCrop, " +
            "trimStartMs = :trimStartMs, trimEndMs = :trimEndMs, " +
            "playbackSpeedOverride = :speedOverride, scaleModeOverride = :scaleModeOverride WHERE id = :id"
    )
    suspend fun updateOverrides(
        id: Long,
        screenTarget: ScreenTarget,
        coverCrop: String?,
        mainCrop: String?,
        trimStartMs: Long,
        trimEndMs: Long,
        speedOverride: Float?,
        scaleModeOverride: ScaleMode?
    )

    @Query("UPDATE wallpaper_items SET coverCrop = :coverCrop, mainCrop = :mainCrop WHERE id = :id")
    suspend fun updateCrops(id: Long, coverCrop: String?, mainCrop: String?)

    @Query("UPDATE wallpaper_items SET screenTarget = :screenTarget WHERE id = :id")
    suspend fun updateScreenTarget(id: Long, screenTarget: ScreenTarget)

    @Query("DELETE FROM wallpaper_items WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM wallpaper_items WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM wallpaper_items WHERE sourceFolderId = :folderId")
    suspend fun deleteByFolder(folderId: Long)

    @Query("SELECT COUNT(*) FROM wallpaper_items WHERE albumId = :albumId AND mediaType = :type")
    suspend fun countByAlbumAndType(albumId: Long, type: MediaType): Int
}

@Dao
interface WatchedFolderDao {
    @Query("SELECT * FROM watched_folders ORDER BY id ASC")
    fun observeAll(): Flow<List<WatchedFolderEntity>>

    @Query("SELECT * FROM watched_folders ORDER BY id ASC")
    suspend fun getAll(): List<WatchedFolderEntity>

    @Query("SELECT * FROM watched_folders WHERE albumId = :albumId ORDER BY id ASC")
    fun observeByAlbum(albumId: Long): Flow<List<WatchedFolderEntity>>

    @Query("SELECT * FROM watched_folders WHERE albumId = :albumId")
    suspend fun getByAlbum(albumId: Long): List<WatchedFolderEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(folder: WatchedFolderEntity): Long

    @Query("UPDATE watched_folders SET lastScannedAt = :time, lastAddedCount = :added, lastRemovedCount = :removed WHERE id = :id")
    suspend fun updateScanStats(id: Long, time: Long, added: Int, removed: Int)

    @Query("DELETE FROM watched_folders WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface RuleDao {
    @Query("SELECT * FROM rules ORDER BY priority DESC, id ASC")
    fun observeAll(): Flow<List<RuleEntity>>

    @Query("SELECT * FROM rules WHERE isEnabled = 1 ORDER BY priority DESC, id ASC")
    suspend fun getEnabled(): List<RuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: RuleEntity): Long

    @Query("UPDATE rules SET isEnabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("DELETE FROM rules WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface WidgetConfigDao {
    @Query("SELECT * FROM widget_configs WHERE appWidgetId = :id")
    suspend fun getById(id: Int): WidgetConfigEntity?

    @Query("SELECT * FROM widget_configs")
    suspend fun getAll(): List<WidgetConfigEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(config: WidgetConfigEntity)

    @Query("DELETE FROM widget_configs WHERE appWidgetId = :id")
    suspend fun deleteById(id: Int)
}

@Dao
interface PlaybackHistoryDao {
    @Insert
    suspend fun insert(entry: PlaybackHistoryEntity)

    @Query("SELECT * FROM playback_history ORDER BY shownAt DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 50): List<PlaybackHistoryEntity>

    @Query("DELETE FROM playback_history WHERE id NOT IN (SELECT id FROM playback_history ORDER BY shownAt DESC LIMIT 100)")
    suspend fun trimHistory()
}
