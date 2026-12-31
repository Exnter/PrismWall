package com.prismwall.app.ui.screens

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.prismwall.app.R
import com.prismwall.app.data.local.AlbumEntity
import com.prismwall.app.data.local.WallpaperItemEntity
import com.prismwall.app.data.local.WatchedFolderEntity
import com.prismwall.app.domain.model.MediaType
import com.prismwall.app.domain.model.NormalizedCropRect
import com.prismwall.app.domain.model.ScaleMode
import com.prismwall.app.domain.model.ScreenPosture
import com.prismwall.app.domain.model.ScreenTarget
import com.prismwall.app.engine.StaticTarget
import com.prismwall.app.ui.components.MediaThumbnail
import com.prismwall.app.ui.components.formatDuration
import com.prismwall.app.ui.components.formatFileSize
import java.util.Locale
import kotlin.math.roundToInt

private enum class MediaFilter { ALL, IMAGES, VIDEOS }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun AlbumDetailScreen(
    album: AlbumEntity?,
    items: List<WallpaperItemEntity>,
    folders: List<WatchedFolderEntity>,
    currentItemId: Long,
    isScanning: Boolean,
    isExpandedWidth: Boolean,
    onBack: () -> Unit,
    onAddMediaUris: (List<Uri>) -> Unit,
    onLinkFolder: (Uri) -> Unit,
    onRemoveFolder: (Long) -> Unit,
    onScanFolders: () -> Unit,
    onSetCurrentItem: (Long) -> Unit,
    onApplyStatic: (WallpaperItemEntity, StaticTarget) -> Unit,
    onUpdateItemOverrides: (Long, ScreenTarget, String?, String?, Long, Long, Float?, ScaleMode?) -> Unit,
    onUpdateItemScreenTarget: (Long, ScreenTarget) -> Unit,
    onUpdateItemCrops: (Long, String?, String?) -> Unit,
    onDeleteItems: (List<Long>) -> Unit
) {
    val context = LocalContext.current
    var filter by remember { mutableStateOf(MediaFilter.ALL) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var inspectItem by remember { mutableStateOf<WallpaperItemEntity?>(null) }
    var cropItem by remember { mutableStateOf<WallpaperItemEntity?>(null) }
    var showDeleteSelectedDialog by remember { mutableStateOf(false) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) onAddMediaUris(uris)
    }

    val fallbackGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val data = result.data ?: return@rememberLauncherForActivityResult
            val picked = buildList {
                data.clipData?.let { clip ->
                    for (i in 0 until clip.itemCount) {
                        clip.getItemAt(i)?.uri?.let(::add)
                    }
                }
                if (isEmpty()) {
                    data.data?.let(::add)
                }
            }
            if (picked.isNotEmpty()) onAddMediaUris(picked)
        }
    }

    val launchGalleryPicker: () -> Unit = {
        runCatching {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
            )
        }.onFailure {
            val galleryIntent = Intent(Intent.ACTION_PICK).apply {
                type = "image/*"
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*"))
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
            runCatching { fallbackGalleryLauncher.launch(galleryIntent) }
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) onLinkFolder(treeUri)
    }

    val filteredItems = remember(items, filter) {
        when (filter) {
            MediaFilter.ALL -> items
            MediaFilter.IMAGES -> items.filter { it.mediaType != MediaType.VIDEO }
            MediaFilter.VIDEOS -> items.filter { it.mediaType == MediaType.VIDEO }
        }
    }

    val inSelectionMode = selectedIds.isNotEmpty()

    Scaffold(
        topBar = {
            if (inSelectionMode) {
                TopAppBar(
                    title = { Text(stringResource(R.string.selected_count, selectedIds.size)) },
                    navigationIcon = {
                        IconButton(onClick = { selectedIds = emptySet() }) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_close))
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            selectedIds = if (selectedIds.size == filteredItems.size) {
                                emptySet()
                            } else {
                                filteredItems.map { it.id }.toSet()
                            }
                        }) {
                            Icon(Icons.Rounded.SelectAll, contentDescription = stringResource(R.string.select_all))
                        }
                        IconButton(onClick = { showDeleteSelectedDialog = true }) {
                            Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.action_delete))
                        }
                    }
                )
            } else {
                TopAppBar(
                    title = {
                        Text(
                            text = album?.name ?: stringResource(R.string.albums_title),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
                        }
                    },
                    actions = {
                        if (folders.isNotEmpty()) {
                            IconButton(onClick = onScanFolders, enabled = !isScanning) {
                                if (isScanning) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Rounded.Sync, contentDescription = stringResource(R.string.action_scan_now))
                                }
                            }
                        }
                        IconButton(onClick = { folderPickerLauncher.launch(null) }) {
                            Icon(Icons.Rounded.CreateNewFolder, contentDescription = stringResource(R.string.album_add_folder))
                        }
                        IconButton(onClick = launchGalleryPicker) {
                            Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = stringResource(R.string.album_add_media))
                        }
                    }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Filter + Add action bar
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(
                        selected = filter == MediaFilter.ALL,
                        onClick = { filter = MediaFilter.ALL },
                        label = { Text("${stringResource(R.string.album_filter_all)} (${items.size})") }
                    )
                }
                item {
                    val imgCount = items.count { it.mediaType != MediaType.VIDEO }
                    FilterChip(
                        selected = filter == MediaFilter.IMAGES,
                        onClick = { filter = MediaFilter.IMAGES },
                        label = { Text("${stringResource(R.string.album_filter_images)} ($imgCount)") }
                    )
                }
                item {
                    val vidCount = items.count { it.mediaType == MediaType.VIDEO }
                    FilterChip(
                        selected = filter == MediaFilter.VIDEOS,
                        onClick = { filter = MediaFilter.VIDEOS },
                        label = { Text("${stringResource(R.string.album_filter_videos)} ($vidCount)") }
                    )
                }
            }

            // Linked SAF folders strip (hidden when none exist)
            if (folders.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(folders, key = { it.id }) { folder ->
                        InputChip(
                            selected = false,
                            onClick = onScanFolders,
                            label = {
                                Text(
                                    text = folder.displayPath,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = {
                                Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            trailingIcon = {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.action_delete),
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable { onRemoveFolder(folder.id) }
                                )
                            }
                        )
                    }
                }
            }

            if (filteredItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.album_empty_hint),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = launchGalleryPicker) {
                                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.album_add_media))
                            }
                            OutlinedButton(onClick = { folderPickerLauncher.launch(null) }) {
                                Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.album_add_folder))
                            }
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(if (isExpandedWidth) 4 else 2),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredItems, key = { it.id }) { item ->
                        val isSelected = item.id in selectedIds
                        val isCurrent = item.id == currentItemId
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            border = when {
                                isSelected -> BorderStroke(3.dp, MaterialTheme.colorScheme.primary)
                                isCurrent -> BorderStroke(2.dp, MaterialTheme.colorScheme.tertiary)
                                else -> null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(0.75f)
                                .combinedClickable(
                                    onClick = {
                                        if (inSelectionMode) {
                                            selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                                        } else {
                                            inspectItem = item
                                        }
                                    },
                                    onLongClick = {
                                        selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                                    }
                                )
                        ) {
                            Box(Modifier.fillMaxSize()) {
                                MediaThumbnail(
                                    uri = item.uri,
                                    mediaType = item.mediaType,
                                    durationMs = item.durationMs,
                                    contentDescription = item.displayName,
                                    modifier = Modifier.fillMaxSize()
                                )
                                // Show badge ONLY when restricted to a single screen (never for default ALL)
                                if (item.screenTarget != ScreenTarget.ALL) {
                                    Surface(
                                        color = Color(0xC0000000),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(6.dp)
                                    ) {
                                        Text(
                                            text = if (item.screenTarget == ScreenTarget.COMPACT_COVER) {
                                                stringResource(R.string.screen_badge_cover)
                                            } else {
                                                stringResource(R.string.screen_badge_main)
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(8.dp)
                                            .background(Color.White, CircleShape)
                                            .size(22.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Media Inspector & Per-Item Screen Target / Crop / Video Overrides Sheet
    inspectItem?.let { selected ->
        // Always reflect latest Room state (e.g. after instant screenTarget or crop update)
        val liveItem = items.firstOrNull { it.id == selected.id } ?: selected
        MediaInspectorSheet(
            item = liveItem,
            onDismiss = { inspectItem = null },
            onSetNow = {
                onSetCurrentItem(liveItem.id)
                inspectItem = null
            },
            onApplyStatic = { target ->
                onApplyStatic(liveItem, target)
            },
            onOpenExternal = {
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse(liveItem.uri), liveItem.mimeType)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching { context.startActivity(intent) }.onFailure {
                    Toast.makeText(context, R.string.error_no_viewer, Toast.LENGTH_SHORT).show()
                }
            },
            onChangeScreenTarget = { target ->
                onUpdateItemScreenTarget(liveItem.id, target)
            },
            onOpenCrop = {
                cropItem = liveItem
            },
            onSaveOverrides = { target, trimStart, trimEnd, speed, scaleOverride ->
                onUpdateItemOverrides(
                    liveItem.id,
                    target,
                    liveItem.coverCrop,
                    liveItem.mainCrop,
                    trimStart,
                    trimEnd,
                    speed,
                    scaleOverride
                )
                inspectItem = null
            },
            onDelete = {
                onDeleteItems(listOf(liveItem.id))
                inspectItem = null
            }
        )
    }

    cropItem?.let { selected ->
        val liveItem = items.firstOrNull { it.id == selected.id } ?: selected
        DualScreenCropDialog(
            item = liveItem,
            onDismiss = { cropItem = null },
            onSaveCrops = { coverCrop, mainCrop ->
                onUpdateItemCrops(liveItem.id, coverCrop, mainCrop)
                cropItem = null
            }
        )
    }

    if (showDeleteSelectedDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteSelectedDialog = false },
            title = { Text(stringResource(R.string.action_delete)) },
            text = { Text(stringResource(R.string.delete_selected_confirm, selectedIds.size)) },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteItems(selectedIds.toList())
                    selectedIds = emptySet()
                    showDeleteSelectedDialog = false
                }) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteSelectedDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaInspectorSheet(
    item: WallpaperItemEntity,
    onDismiss: () -> Unit,
    onSetNow: () -> Unit,
    onApplyStatic: (StaticTarget) -> Unit,
    onOpenExternal: () -> Unit,
    onChangeScreenTarget: (ScreenTarget) -> Unit,
    onOpenCrop: () -> Unit,
    onSaveOverrides: (ScreenTarget, Long, Long, Float?, ScaleMode?) -> Unit,
    onDelete: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val durationSec = (item.durationMs / 1000f).coerceAtLeast(1f)
    var screenTarget by remember(item.id, item.screenTarget) { mutableStateOf(item.screenTarget) }
    var trimRange by remember(item.id) {
        val start = (item.trimStartMs / 1000f).coerceIn(0f, durationSec)
        val end = if (item.trimEndMs > item.trimStartMs) {
            (item.trimEndMs / 1000f).coerceIn(start, durationSec)
        } else {
            durationSec
        }
        mutableStateOf(start..end)
    }
    var useCustomSpeed by remember(item.id) { mutableStateOf(item.playbackSpeedOverride != null) }
    var customSpeed by remember(item.id) { mutableFloatStateOf(item.playbackSpeedOverride ?: 1.0f) }
    var scaleOverride by remember(item.id) { mutableStateOf(item.scaleModeOverride) }
    var showStaticChooser by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MediaThumbnail(
                    uri = item.uri,
                    mediaType = item.mediaType,
                    durationMs = item.durationMs,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = item.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val metaParts = buildList {
                        if (item.width > 0 && item.height > 0) add("${item.width}×${item.height}")
                        if (item.mediaType == MediaType.VIDEO && item.durationMs > 0L) add(formatDuration(item.durationMs))
                        val sizeStr = formatFileSize(item.fileSizeBytes)
                        if (sizeStr.isNotEmpty()) add(sizeStr)
                    }
                    if (metaParts.isNotEmpty()) {
                        Text(
                            text = metaParts.joinToString("   "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Primary action
            Button(
                onClick = onSetNow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Wallpaper, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.media_set_now))
            }

            // Secondary actions (Crop works non-destructively for BOTH images and videos!)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    AssistChip(
                        onClick = onOpenCrop,
                        label = { Text(stringResource(R.string.media_crop_copy)) },
                        leadingIcon = { Icon(Icons.Rounded.Crop, null, Modifier.size(16.dp)) }
                    )
                }
                item {
                    AssistChip(
                        onClick = { showStaticChooser = !showStaticChooser },
                        label = { Text(stringResource(R.string.action_apply_static)) },
                        leadingIcon = { Icon(Icons.Rounded.Wallpaper, null, Modifier.size(16.dp)) }
                    )
                }
                item {
                    AssistChip(
                        onClick = onOpenExternal,
                        label = { Text(stringResource(R.string.media_open_external)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(16.dp)) }
                    )
                }
                item {
                    AssistChip(
                        onClick = onDelete,
                        label = { Text(stringResource(R.string.action_delete)) },
                        leadingIcon = { Icon(Icons.Rounded.Delete, null, Modifier.size(16.dp)) }
                    )
                }
            }

            if (showStaticChooser) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = { onApplyStatic(StaticTarget.HOME) },
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.apply_static_home), maxLines = 1) }
                    FilledTonalButton(
                        onClick = { onApplyStatic(StaticTarget.LOCK) },
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.apply_static_lock), maxLines = 1) }
                    FilledTonalButton(
                        onClick = { onApplyStatic(StaticTarget.BOTH) },
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.apply_static_both), maxLines = 1) }
                }
            }

            HorizontalDivider()

            // Simple 3-option Screen Target selector (instant save on tap)
            Text(
                text = stringResource(R.string.album_screen_target),
                style = MaterialTheme.typography.titleSmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ScreenTarget.entries.forEach { target ->
                    FilterChip(
                        selected = screenTarget == target,
                        onClick = {
                            screenTarget = target
                            onChangeScreenTarget(target)
                        },
                        label = { Text(screenTargetLabel(target)) }
                    )
                }
            }

            // Per-item Scale Mode Override (hidden only when unnecessary; kept concise)
            Text(
                text = stringResource(R.string.media_scale_override),
                style = MaterialTheme.typography.titleSmall
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = scaleOverride == null,
                        onClick = { scaleOverride = null },
                        label = { Text(stringResource(R.string.media_use_global)) }
                    )
                }
                items(ScaleMode.entries) { mode ->
                    FilterChip(
                        selected = scaleOverride == mode,
                        onClick = { scaleOverride = mode },
                        label = { Text(scaleModeLabel(mode)) }
                    )
                }
            }

            // Video-specific Trim & Playback Speed Overrides
            if (item.mediaType == MediaType.VIDEO) {
                if (item.durationMs > 2000L) {
                    Text(
                        text = "${stringResource(R.string.media_trim_start)}: ${String.format(Locale.US, "%.1fs", trimRange.start)}   " +
                            "${stringResource(R.string.media_trim_end)}: ${String.format(Locale.US, "%.1fs", trimRange.endInclusive)}",
                        style = MaterialTheme.typography.titleSmall
                    )
                    RangeSlider(
                        value = trimRange,
                        onValueChange = { range ->
                            if (range.endInclusive - range.start >= 0.5f) {
                                trimRange = range
                            }
                        },
                        valueRange = 0f..durationSec
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (useCustomSpeed) {
                            "${stringResource(R.string.media_speed_override)}: ${String.format(Locale.US, "%.2fx", customSpeed)}"
                        } else {
                            "${stringResource(R.string.media_speed_override)}: ${stringResource(R.string.media_use_global)}"
                        },
                        style = MaterialTheme.typography.titleSmall
                    )
                    TextButton(onClick = { useCustomSpeed = !useCustomSpeed }) {
                        Text(if (useCustomSpeed) stringResource(R.string.media_use_global) else stringResource(R.string.action_edit))
                    }
                }
                if (useCustomSpeed) {
                    Slider(
                        value = customSpeed,
                        onValueChange = { customSpeed = (it * 20f).roundToInt() / 20f },
                        valueRange = 0.25f..2.0f
                    )
                }
            }

            OutlinedButton(
                onClick = {
                    val startMs = if (item.mediaType == MediaType.VIDEO && item.durationMs > 2000L) {
                        (trimRange.start * 1000L).toLong()
                    } else 0L
                    val endMs = if (item.mediaType == MediaType.VIDEO && item.durationMs > 2000L && trimRange.endInclusive < durationSec - 0.1f) {
                        (trimRange.endInclusive * 1000L).toLong()
                    } else 0L
                    onSaveOverrides(
                        screenTarget,
                        startMs,
                        endMs,
                        if (item.mediaType == MediaType.VIDEO && useCustomSpeed) customSpeed else null,
                        scaleOverride
                    )
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.action_save))
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

/**
 * Clean, non-destructive GPU framing dialog supporting BOTH images and videos.
 * Locks the framing rectangle to the Cover (~9:21) or Inner (~10:11) screen aspect ratio;
 * shows only the applicable tab(s) based on the item's ScreenTarget.
 */
@Composable
private fun DualScreenCropDialog(
    item: WallpaperItemEntity,
    onDismiss: () -> Unit,
    onSaveCrops: (coverCrop: String?, mainCrop: String?) -> Unit
) {
    val showCover = item.screenTarget != ScreenTarget.EXPANDED_MAIN
    val showMain = item.screenTarget != ScreenTarget.COMPACT_COVER

    var activePosture by remember(item.id, item.screenTarget) {
        mutableStateOf(
            if (showCover) ScreenPosture.COMPACT_COVER else ScreenPosture.EXPANDED_MAIN
        )
    }

    val mediaAspect = remember(item.width, item.height) {
        if (item.width > 0 && item.height > 0) {
            (item.width.toFloat() / item.height.toFloat()).coerceIn(0.35f, 2.5f)
        } else {
            9f / 16f
        }
    }

    // Standard foldable ratios matching Fold7 Cover (1080x2520) & Main (1968x2184)
    val coverAspect = 1080f / 2520f
    val mainAspect = 1968f / 2184f

    var coverRect by remember(item.id) { mutableStateOf(NormalizedCropRect.parse(item.coverCrop)) }
    var mainRect by remember(item.id) { mutableStateOf(NormalizedCropRect.parse(item.mainCrop)) }

    val targetAspect = if (activePosture == ScreenPosture.COMPACT_COVER) coverAspect else mainAspect
    val currentRect = if (activePosture == ScreenPosture.COMPACT_COVER) coverRect else mainRect
    val displayedRect = currentRect ?: NormalizedCropRect.centeredForAspect(mediaAspect, targetAspect, zoom = 1f)

    // Derive current zoom level from rect width vs max unzoomed base width
    val baseRect = remember(mediaAspect, targetAspect) {
        NormalizedCropRect.centeredForAspect(mediaAspect, targetAspect, zoom = 1f)
    }
    val currentZoom = (baseRect.width / displayedRect.width).coerceIn(1f, 3f)

    fun updateActiveRect(newRect: NormalizedCropRect?) {
        if (activePosture == ScreenPosture.COMPACT_COVER) {
            coverRect = newRect
        } else {
            mainRect = newRect
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.media_crop_copy)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Show screen selector ONLY when item applies to both screens
                if (showCover && showMain) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = activePosture == ScreenPosture.COMPACT_COVER,
                            onClick = { activePosture = ScreenPosture.COMPACT_COVER },
                            label = { Text(stringResource(R.string.crop_tab_cover)) },
                            leadingIcon = if (coverRect != null) {
                                { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else null
                        )
                        FilterChip(
                            selected = activePosture == ScreenPosture.EXPANDED_MAIN,
                            onClick = { activePosture = ScreenPosture.EXPANDED_MAIN },
                            label = { Text(stringResource(R.string.crop_tab_main)) },
                            leadingIcon = if (mainRect != null) {
                                { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else null
                        )
                    }
                }

                // Aspect-accurate preview canvas with dimmed mask outside the crop box
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    BoxWithConstraints(
                        modifier = Modifier
                            .aspectRatio(mediaAspect)
                            .fillMaxSize()
                    ) {
                        val boxW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                        val boxH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                        val density = LocalDensity.current

                        MediaThumbnail(
                            uri = item.uri,
                            mediaType = item.mediaType,
                            contentScale = ContentScale.FillBounds,
                            showTypeBadge = false,
                            modifier = Modifier.fillMaxSize()
                        )

                        // Dim everything outside the selected crop box
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val l = displayedRect.left * size.width
                            val t = displayedRect.top * size.height
                            val r = displayedRect.right * size.width
                            val b = displayedRect.bottom * size.height
                            val scrim = Color(0x99000000)
                            drawRect(scrim, Offset(0f, 0f), Size(size.width, t))
                            drawRect(scrim, Offset(0f, b), Size(size.width, size.height - b))
                            drawRect(scrim, Offset(0f, t), Size(l, b - t))
                            drawRect(scrim, Offset(r, t), Size(size.width - r, b - t))
                        }

                        val cropWdp = with(density) { (boxW * displayedRect.width).toDp() }
                        val cropHdp = with(density) { (boxH * displayedRect.height).toDp() }

                        Box(
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        (displayedRect.left * boxW).roundToInt(),
                                        (displayedRect.top * boxH).roundToInt()
                                    )
                                }
                                .size(cropWdp, cropHdp)
                                .border(2.dp, Color.White, RoundedCornerShape(4.dp))
                                .pointerInput(activePosture, displayedRect.width, displayedRect.height) {
                                    detectDragGestures { change, dragAmount ->
                                        change.consume()
                                        val cur = (if (activePosture == ScreenPosture.COMPACT_COVER) coverRect else mainRect)
                                            ?: displayedRect
                                        val newL = (cur.left + dragAmount.x / boxW).coerceIn(0f, 1f - cur.width)
                                        val newT = (cur.top + dragAmount.y / boxH).coerceIn(0f, 1f - cur.height)
                                        updateActiveRect(
                                            NormalizedCropRect(newL, newT, newL + cur.width, newT + cur.height)
                                        )
                                    }
                                }
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.crop_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Single Zoom slider keeping exact screen aspect ratio
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.crop_zoom, currentZoom),
                            style = MaterialTheme.typography.labelLarge
                        )
                        if (currentRect != null) {
                            TextButton(onClick = { updateActiveRect(null) }) {
                                Text(stringResource(R.string.crop_reset))
                            }
                        }
                    }
                    Slider(
                        value = currentZoom,
                        onValueChange = { z ->
                            val cx = (displayedRect.left + displayedRect.right) / 2f
                            val cy = (displayedRect.top + displayedRect.bottom) / 2f
                            updateActiveRect(
                                NormalizedCropRect.centeredForAspect(
                                    mediaAspect = mediaAspect,
                                    targetAspect = targetAspect,
                                    zoom = z,
                                    centerX = cx,
                                    centerY = cy
                                )
                            )
                        },
                        valueRange = 1f..3f
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSaveCrops(coverRect?.serialize(), mainRect?.serialize())
            }) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
