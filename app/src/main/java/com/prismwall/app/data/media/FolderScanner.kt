package com.prismwall.app.data.media

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.prismwall.app.data.local.WallpaperItemDao
import com.prismwall.app.data.local.WallpaperItemEntity
import com.prismwall.app.data.local.WatchedFolderDao
import com.prismwall.app.data.local.WatchedFolderEntity
import com.prismwall.app.domain.model.MediaType
import com.prismwall.app.domain.model.ScanSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class FolderScanner(
    private val context: Context,
    private val inspector: MediaInspector,
    private val itemDao: WallpaperItemDao,
    private val folderDao: WatchedFolderDao
) {
    suspend fun scanAllFolders(): ScanSummary = withContext(Dispatchers.IO) {
        val folders = folderDao.getAll()
        var totalAdded = 0
        var totalRemoved = 0
        var lastError: String? = null
        for (folder in folders) {
            val res = scanFolder(folder)
            totalAdded += res.addedCount
            totalRemoved += res.removedCount
            if (res.error != null) lastError = res.error
        }
        ScanSummary(
            addedCount = totalAdded,
            removedCount = totalRemoved,
            scannedFolders = folders.size,
            error = lastError
        )
    }

    suspend fun scanAlbumFolders(albumId: Long): ScanSummary = withContext(Dispatchers.IO) {
        val folders = folderDao.getByAlbum(albumId)
        var totalAdded = 0
        var totalRemoved = 0
        var lastError: String? = null
        for (folder in folders) {
            val res = scanFolder(folder)
            totalAdded += res.addedCount
            totalRemoved += res.removedCount
            if (res.error != null) lastError = res.error
        }
        ScanSummary(
            addedCount = totalAdded,
            removedCount = totalRemoved,
            scannedFolders = folders.size,
            error = lastError
        )
    }

    suspend fun scanFolder(folder: WatchedFolderEntity): ScanSummary = withContext(Dispatchers.IO) {
        val treeUri = runCatching { Uri.parse(folder.treeUri) }.getOrNull()
            ?: return@withContext ScanSummary(0, 0, 0, "Invalid folder URI")

        val root = runCatching { DocumentFile.fromTreeUri(context, treeUri) }.getOrNull()
        if (root == null || !root.exists() || !root.canRead()) {
            return@withContext ScanSummary(0, 0, 0, "Folder unavailable: ${folder.displayPath}")
        }

        val discoveredUris = LinkedHashSet<String>()
        val existingByUri = itemDao.getByFolder(folder.id).associateBy { it.uri }
        val toInsert = mutableListOf<WallpaperItemEntity>()

        fun traverse(dir: DocumentFile, depth: Int) {
            if (depth > 8) return // Prevent symlink/path runaway
            val children = runCatching { dir.listFiles() }.getOrNull() ?: return
            for (child in children) {
                val name = child.name ?: continue
                if (name.startsWith(".")) continue
                if (child.isDirectory) {
                    if (folder.includeSubfolders) {
                        traverse(child, depth + 1)
                    }
                } else if (child.isFile) {
                    val detectedType = inspector.isSupportedMimeOrName(child.type, name) ?: continue
                    val allowed = when (detectedType) {
                        MediaType.VIDEO -> folder.includeVideos
                        MediaType.IMAGE, MediaType.ANIMATED_IMAGE -> folder.includeImages
                    }
                    if (!allowed) continue

                    val uriStr = child.uri.toString()
                    discoveredUris.add(uriStr)
                    if (!existingByUri.containsKey(uriStr)) {
                        // Light-weight fast entity creation (avoid expensive MediaMetadataRetriever per file if huge folder)
                        val entity = WallpaperItemEntity(
                            albumId = folder.albumId,
                            uri = uriStr,
                            displayName = name,
                            mediaType = detectedType,
                            mimeType = child.type ?: if (detectedType == MediaType.VIDEO) "video/mp4" else "image/jpeg",
                            fileSizeBytes = child.length(),
                            sourceFolderId = folder.id
                        )
                        toInsert.add(entity)
                    }
                }
            }
        }

        traverse(root, 0)

        // Enrich newly found items with dimensions/duration in small bounded batch if <= 60 files
        val enriched = if (toInsert.size <= 60) {
            toInsert.map { raw ->
                val info = inspector.inspect(Uri.parse(raw.uri))
                if (info != null) inspector.toEntity(folder.albumId, info, folder.id) else raw
            }
        } else {
            toInsert
        }

        val insertedIds = if (enriched.isNotEmpty()) {
            itemDao.insertAll(enriched).count { it != -1L }
        } else 0

        // Remove items from this folder that no longer exist on disk
        val missingIds = existingByUri.values
            .filter { it.uri !in discoveredUris }
            .map { it.id }

        if (missingIds.isNotEmpty()) {
            itemDao.deleteByIds(missingIds)
        }

        folderDao.updateScanStats(
            id = folder.id,
            time = System.currentTimeMillis(),
            added = insertedIds,
            removed = missingIds.size
        )

        ScanSummary(
            addedCount = insertedIds,
            removedCount = missingIds.size,
            scannedFolders = 1
        )
    }
}
