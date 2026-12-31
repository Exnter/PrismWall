package com.prismwall.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prismwall.app.R
import com.prismwall.app.domain.engine.ActiveWallpaperSnapshot
import com.prismwall.app.domain.model.AlbumWithStats
import com.prismwall.app.domain.model.AppSettings
import com.prismwall.app.domain.model.MediaType
import com.prismwall.app.ui.components.MediaThumbnail
import com.prismwall.app.ui.components.formatDuration

@Composable
fun DashboardScreen(
    settings: AppSettings,
    activeSnapshot: ActiveWallpaperSnapshot,
    albums: List<AlbumWithStats>,
    isLiveWallpaperActive: Boolean,
    isExpandedWidth: Boolean,
    onEnableLiveWallpaper: () -> Unit,
    onNextWallpaper: () -> Unit,
    onPreviousWallpaper: () -> Unit,
    onTogglePause: () -> Unit,
    onSwitchAlbum: (Long) -> Unit,
    onOpenAlbums: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val totalItems = albums.sumOf { it.itemCount }
    val totalImages = albums.sumOf { it.imageCount }
    val totalVideos = albums.sumOf { it.videoCount }
    val activeAlbumCount = albums.count { it.isEnabled }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Show activation banner ONLY when live wallpaper is not currently active
        if (!isLiveWallpaperActive) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer
                ),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = stringResource(R.string.live_wallpaper_inactive_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    Text(
                        text = stringResource(R.string.live_wallpaper_inactive_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Button(onClick = onEnableLiveWallpaper) {
                        Icon(Icons.Rounded.Wallpaper, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.action_enable_live_wallpaper))
                    }
                }
            }
        }

        // Dominant Element: Current Wallpaper Hero Card
        val currentItem = activeSnapshot.item
        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(if (isExpandedWidth) 16f / 9f else 4f / 3f)
                        .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (currentItem != null) {
                        MediaThumbnail(
                            uri = currentItem.uri,
                            mediaType = currentItem.mediaType,
                            durationMs = currentItem.durationMs,
                            contentDescription = currentItem.displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoLibrary,
                                contentDescription = null,
                                modifier = Modifier.size(40.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = stringResource(R.string.no_wallpaper_set),
                                style = MaterialTheme.typography.titleMedium
                            )
                            if (totalItems == 0) {
                                Text(
                                    text = stringResource(R.string.no_albums_hint),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                FilledTonalButton(onClick = onOpenAlbums) {
                                    Text(stringResource(R.string.albums_title))
                                }
                            }
                        }
                    }

                    // Show exception/override badge only when paused or a rule is active
                    if (settings.isPaused || !activeSnapshot.activeRuleName.isNullOrBlank()) {
                        Surface(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(12.dp),
                            shape = RoundedCornerShape(10.dp),
                            color = if (settings.isPaused) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.primaryContainer
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (settings.isPaused) Icons.Rounded.Pause else Icons.Rounded.AutoMode,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (settings.isPaused) {
                                        stringResource(R.string.status_paused)
                                    } else {
                                        stringResource(R.string.status_active_rule, activeSnapshot.activeRuleName.orEmpty())
                                    },
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                }

                // Metadata + Action Controls
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (currentItem != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = currentItem.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                activeSnapshot.albumName?.let { albumName ->
                                    Text(
                                        text = stringResource(R.string.status_album, albumName),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (currentItem.width > 0 && currentItem.height > 0) {
                                    Text(
                                        text = "${currentItem.width}×${currentItem.height}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (currentItem.mediaType == MediaType.VIDEO && currentItem.durationMs > 0L) {
                                    Text(
                                        text = formatDuration(currentItem.durationMs),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalIconButton(
                            onClick = onPreviousWallpaper,
                            enabled = totalItems > 1
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipPrevious,
                                contentDescription = stringResource(R.string.action_previous_wallpaper)
                            )
                        }

                        FilledTonalIconButton(onClick = onTogglePause) {
                            Icon(
                                imageVector = if (settings.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                contentDescription = stringResource(
                                    if (settings.isPaused) R.string.action_resume else R.string.action_pause
                                )
                            )
                        }

                        // Primary filled button (one filled primary CTA per view when live wallpaper is active)
                        if (isLiveWallpaperActive) {
                            Button(
                                onClick = onNextWallpaper,
                                enabled = totalItems > 0,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.SkipNext, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.action_next_wallpaper))
                            }
                        } else {
                            OutlinedButton(
                                onClick = onNextWallpaper,
                                enabled = totalItems > 0,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.SkipNext, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.action_next_wallpaper))
                            }
                        }

                        if (currentItem != null) {
                            FilledTonalIconButton(
                                onClick = {
                                    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(Uri.parse(currentItem.uri), currentItem.mimeType)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    runCatching { context.startActivity(viewIntent) }.onFailure {
                                        Toast.makeText(context, R.string.error_no_viewer, Toast.LENGTH_SHORT).show()
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = stringResource(R.string.action_open_current)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Quick Album Switcher
        if (albums.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.quick_albums),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(end = 8.dp)
                ) {
                    items(albums, key = { it.id }) { album ->
                        val isCurrent = activeSnapshot.item?.albumId == album.id
                        FilterChip(
                            selected = isCurrent,
                            onClick = { onSwitchAlbum(album.id) },
                            label = {
                                Text("${album.name} (${album.itemCount})")
                            }
                        )
                    }
                }
            }
        }

        // Compact Rotation Summary
        Surface(
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.status_active_albums_count, activeAlbumCount),
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = stringResource(R.string.status_total_items, totalItems, totalImages, totalVideos),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!settings.lastError.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = settings.lastError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}
