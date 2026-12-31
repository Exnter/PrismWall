package com.prismwall.app.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.FileOutputStream
import com.prismwall.app.data.local.AlbumDao
import com.prismwall.app.data.local.AlbumEntity
import com.prismwall.app.data.local.PlaybackHistoryDao
import com.prismwall.app.data.local.PrismWallDatabase
import com.prismwall.app.data.local.RuleDao
import com.prismwall.app.data.local.RuleEntity
import com.prismwall.app.data.local.WallpaperItemDao
import com.prismwall.app.data.local.WallpaperItemEntity
import com.prismwall.app.data.local.WatchedFolderDao
import com.prismwall.app.data.local.WatchedFolderEntity
import com.prismwall.app.data.local.WidgetConfigDao
import com.prismwall.app.data.local.WidgetConfigEntity
import com.prismwall.app.data.media.FolderScanner
import com.prismwall.app.data.media.MediaInspector
import com.prismwall.app.data.prefs.SettingsRepository
import com.prismwall.app.domain.model.AlbumWithStats
import com.prismwall.app.domain.model.AppSettings
import com.prismwall.app.domain.model.MediaType
import com.prismwall.app.domain.model.ScaleMode
import com.prismwall.app.domain.model.ScanSummary
import com.prismwall.app.domain.model.ScreenTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class WallpaperRepository(
    private val context: Context,
    database: PrismWallDatabase,
    val settings: SettingsRepository,
    val inspector: MediaInspector,
    val folderScanner: FolderScanner
) {
    val albumDao: AlbumDao = database.albumDao()
    val itemDao: WallpaperItemDao = database.wallpaperItemDao()
    val folderDao: WatchedFolderDao = database.watchedFolderDao()
    val ruleDao: RuleDao = database.ruleDao()
    val widgetConfigDao: WidgetConfigDao = database.widgetConfigDao()
    val historyDao: PlaybackHistoryDao = database.playbackHistoryDao()

    val settingsFlow: Flow<AppSettings> = settings.settingsFlow

    val albumsWithStatsFlow: Flow<List<AlbumWithStats>> = combine(
        albumDao.observeAll(),
        itemDao.observeAll()
    ) { albums, items ->
        val grouped = items.groupBy { it.albumId }
        albums.map { album ->
            val albumItems = grouped[album.id].orEmpty()
            val images = albumItems.count { it.mediaType != MediaType.VIDEO }
            val videos = albumItems.count { it.mediaType == MediaType.VIDEO }
            val cover = albumItems.firstOrNull { !it.isMissing } ?: albumItems.firstOrNull()
            AlbumWithStats(
                id = album.id,
                name = album.name,
                isEnabled = album.isEnabled,
                sortOrder = album.sortOrder,
                createdAt = album.createdAt,
                screenTarget = album.screenTarget,
                itemCount = albumItems.size,
                imageCount = images,
                videoCount = videos,
                coverUri = cover?.uri,
                coverMediaType = cover?.mediaType
            )
        }
    }

    val rulesFlow: Flow<List<RuleEntity>> = ruleDao.observeAll()

    val allItemsFlow: Flow<List<WallpaperItemEntity>> = itemDao.observeAll()

    fun observeAlbum(albumId: Long): Flow<AlbumEntity?> = albumDao.observeById(albumId)

    fun observeItemsInAlbum(albumId: Long): Flow<List<WallpaperItemEntity>> = itemDao.observeByAlbum(albumId)

    fun observeFoldersInAlbum(albumId: Long): Flow<List<WatchedFolderEntity>> = folderDao.observeByAlbum(albumId)

    private val defaultAlbumMutex = Mutex()

    suspend fun ensureDefaultAlbum(defaultName: String = "Default"): AlbumEntity = defaultAlbumMutex.withLock {
        val all = albumDao.getAll()
        if (all.isNotEmpty()) return@withLock all.first()
        val id = albumDao.insert(AlbumEntity(name = defaultName, isEnabled = true))
        albumDao.getById(id) ?: AlbumEntity(id = id, name = defaultName)
    }

    suspend fun createAlbum(name: String, screenTarget: ScreenTarget = ScreenTarget.ALL): Long {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "Album name cannot be blank" }
        return albumDao.insert(
            AlbumEntity(
                name = trimmed,
                isEnabled = true,
                sortOrder = albumDao.count(),
                screenTarget = screenTarget
            )
        )
    }

    suspend fun renameAlbum(albumId: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isNotEmpty()) {
            albumDao.rename(albumId, trimmed)
        }
    }

    suspend fun setAlbumEnabled(albumId: Long, enabled: Boolean) {
        albumDao.setEnabled(albumId, enabled)
    }

    suspend fun setAlbumScreenTarget(albumId: Long, target: ScreenTarget) {
        albumDao.setScreenTarget(albumId, target)
    }

    suspend fun deleteAlbum(albumId: Long) {
        val items = itemDao.getAvailableByAlbum(albumId)
        albumDao.deleteById(albumId)
        cleanupOrphanedInternalFiles(items.map { it.uri })
    }

    suspend fun addMediaUris(albumId: Long, uris: List<Uri>): Int = withContext(Dispatchers.IO) {
        var added = 0
        for (uri in uris) {
            val rawUriStr = uri.toString()
            if (itemDao.existsInAlbum(albumId, rawUriStr)) continue
            val persisted = takePersistableReadPermission(uri)
            val inspected = inspector.inspect(uri) ?: continue
            val keepDirect = persisted ||
                uri.authority == "${context.packageName}.fileprovider" ||
                uri.scheme == "file"

            val effectiveUri = if (keepDirect) {
                uri
            } else {
                // Avoid duplicating disk copies when the user re-selects the same photo/video
                if (inspected.fileSizeBytes > 0L &&
                    itemDao.existsByNameAndSize(albumId, inspected.displayName, inspected.fileSizeBytes)
                ) {
                    continue
                }
                copyToInternalStorage(uri, inspected.displayName) ?: uri
            }
            val uriStr = effectiveUri.toString()
            if (itemDao.existsInAlbum(albumId, uriStr)) continue
            val entity = inspector.toEntity(albumId, inspected.copy(uri = uriStr))
            val id = itemDao.insert(entity)
            if (id != -1L) added++
        }
        added
    }

    suspend fun linkFolderAndScan(
        albumId: Long,
        treeUri: Uri,
        includeSubfolders: Boolean = true,
        includeImages: Boolean = true,
        includeVideos: Boolean = true
    ): ScanSummary = withContext(Dispatchers.IO) {
        takePersistableReadPermission(treeUri)
        val doc = DocumentFile.fromTreeUri(context, treeUri)
        val displayPath = doc?.name ?: treeUri.lastPathSegment ?: treeUri.toString()
        val insertedId = folderDao.insert(
            WatchedFolderEntity(
                albumId = albumId,
                treeUri = treeUri.toString(),
                displayPath = displayPath,
                includeSubfolders = includeSubfolders,
                includeImages = includeImages,
                includeVideos = includeVideos
            )
        )
        val folder = if (insertedId != -1L) {
            folderDao.getByAlbum(albumId).firstOrNull { it.id == insertedId }
        } else {
            folderDao.getByAlbum(albumId).firstOrNull { it.treeUri == treeUri.toString() }
        }
        if (folder != null) {
            folderScanner.scanFolder(folder)
        } else {
            ScanSummary(0, 0, 0, "Could not register folder")
        }
    }

    suspend fun removeWatchedFolder(folderId: Long, removeSyncedItems: Boolean = true) {
        if (removeSyncedItems) {
            itemDao.deleteByFolder(folderId)
        }
        folderDao.deleteById(folderId)
    }

    suspend fun scanAllFolders(): ScanSummary = folderScanner.scanAllFolders()

    suspend fun scanAlbumFolders(albumId: Long): ScanSummary = folderScanner.scanAlbumFolders(albumId)

    suspend fun updateItemOverrides(
        itemId: Long,
        screenTarget: ScreenTarget,
        coverCrop: String?,
        mainCrop: String?,
        trimStartMs: Long,
        trimEndMs: Long,
        speedOverride: Float?,
        scaleModeOverride: ScaleMode?
    ) {
        itemDao.updateOverrides(
            itemId,
            screenTarget,
            coverCrop,
            mainCrop,
            trimStartMs,
            trimEndMs,
            speedOverride,
            scaleModeOverride
        )
    }

    suspend fun updateItemCrops(itemId: Long, coverCrop: String?, mainCrop: String?) {
        itemDao.updateCrops(itemId, coverCrop, mainCrop)
    }

    suspend fun updateItemScreenTarget(itemId: Long, screenTarget: ScreenTarget) {
        itemDao.updateScreenTarget(itemId, screenTarget)
    }

    suspend fun deleteItems(ids: List<Long>) {
        if (ids.isEmpty()) return
        val targets = itemDao.getByIds(ids)
        itemDao.deleteByIds(ids)
        cleanupOrphanedInternalFiles(targets.map { it.uri })
    }

    private suspend fun cleanupOrphanedInternalFiles(uris: List<String>) = withContext(Dispatchers.IO) {
        val providerPrefix = "content://${context.packageName}.fileprovider/"
        for (uriStr in uris.distinct()) {
            if (!uriStr.startsWith(providerPrefix)) continue
            if (itemDao.countByUri(uriStr) > 0) continue
            val parsed = runCatching { Uri.parse(uriStr) }.getOrNull() ?: continue
            val segments = parsed.pathSegments
            if (segments.size >= 2) {
                val subDir = when (segments[0]) {
                    "imported_wallpapers" -> "imported"
                    "cropped_wallpapers" -> "cropped"
                    else -> null
                }
                if (subDir != null) {
                    val fileName = segments.last()
                    runCatching { File(File(context.filesDir, subDir), fileName).delete() }
                }
            }
        }
    }

    suspend fun upsertRule(rule: RuleEntity): Long = ruleDao.upsert(rule)

    suspend fun setRuleEnabled(ruleId: Long, enabled: Boolean) = ruleDao.setEnabled(ruleId, enabled)

    suspend fun deleteRule(ruleId: Long) = ruleDao.deleteById(ruleId)

    suspend fun getWidgetConfig(appWidgetId: Int): WidgetConfigEntity? = widgetConfigDao.getById(appWidgetId)

    suspend fun saveWidgetConfig(config: WidgetConfigEntity) = widgetConfigDao.upsert(config)

    suspend fun deleteWidgetConfig(appWidgetId: Int) = widgetConfigDao.deleteById(appWidgetId)

    private fun takePersistableReadPermission(uri: Uri): Boolean {
        return runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            true
        }.getOrDefault(false)
    }

    private fun copyToInternalStorage(uri: Uri, displayName: String): Uri? {
        return runCatching {
            val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val outDir = File(context.filesDir, "imported").apply { mkdirs() }
            val outFile = File(outDir, "${System.currentTimeMillis()}_$safeName")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            } ?: return null
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        }.getOrNull()
    }
}
