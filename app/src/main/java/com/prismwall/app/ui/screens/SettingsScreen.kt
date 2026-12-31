package com.prismwall.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.prismwall.app.R
import com.prismwall.app.domain.engine.ActiveWallpaperSnapshot
import com.prismwall.app.domain.model.AppSettings
import com.prismwall.app.domain.model.IntervalUnit
import com.prismwall.app.domain.model.MediaType
import com.prismwall.app.domain.model.ScaleMode
import com.prismwall.app.domain.model.VideoLoopMode
import com.prismwall.app.ui.components.MediaThumbnail
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    settings: AppSettings,
    activeSnapshot: ActiveWallpaperSnapshot,
    isBatteryUnrestricted: Boolean,
    isScanning: Boolean,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onScanAllFolders: () -> Unit,
    onEnableLiveWallpaper: () -> Unit,
    onRequestBatteryOptimization: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showAutomationDialog by remember { mutableStateOf(false) }
    var intervalText by remember(settings.intervalValue) { mutableStateOf(settings.intervalValue.toString()) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // --- 1. Rotation & Triggers ---
        SettingsGroupCard(title = stringResource(R.string.section_rotation)) {
            ToggleRow(
                label = stringResource(R.string.pref_interval_enable),
                checked = settings.rotationEnabled,
                onCheckedChange = { enabled -> onUpdateSettings { it.copy(rotationEnabled = enabled) } }
            )

            if (settings.rotationEnabled) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = intervalText,
                        onValueChange = { raw ->
                            val clean = raw.filter(Char::isDigit).take(4)
                            intervalText = clean
                            clean.toIntOrNull()?.takeIf { it > 0 }?.let { v ->
                                onUpdateSettings { it.copy(intervalValue = v) }
                            }
                        },
                        label = { Text(stringResource(R.string.pref_interval_every)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.width(120.dp)
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(IntervalUnit.entries) { unit ->
                            FilterChip(
                                selected = settings.intervalUnit == unit,
                                onClick = { onUpdateSettings { it.copy(intervalUnit = unit) } },
                                label = { Text(intervalUnitLabel(unit)) }
                            )
                        }
                    }
                }
            }

            ToggleRow(
                label = stringResource(R.string.pref_change_on_unlock),
                checked = settings.changeOnUnlock,
                onCheckedChange = { v -> onUpdateSettings { it.copy(changeOnUnlock = v) } }
            )
            ToggleRow(
                label = stringResource(R.string.pref_double_tap),
                checked = settings.changeOnDoubleTap,
                onCheckedChange = { v -> onUpdateSettings { it.copy(changeOnDoubleTap = v) } }
            )
            ToggleRow(
                label = stringResource(R.string.pref_random_order),
                checked = settings.randomOrder,
                onCheckedChange = { v -> onUpdateSettings { it.copy(randomOrder = v) } }
            )
            ToggleRow(
                label = stringResource(R.string.pref_sync_lockscreen),
                checked = settings.syncLockscreenStatic,
                onCheckedChange = { v -> onUpdateSettings { it.copy(syncLockscreenStatic = v) } }
            )
        }

        // --- 2. Display & Visuals ---
        SettingsGroupCard(title = stringResource(R.string.section_display)) {
            // Live interactive preview of visual grading
            activeSnapshot.item?.let { item ->
                val cm = remember(settings.saturation, settings.brightness) {
                    val satMatrix = ColorMatrix().apply { setToSaturation(settings.saturation) }
                    val b = settings.brightness * 255f
                    val brightMatrix = ColorMatrix(
                        floatArrayOf(
                            1f, 0f, 0f, 0f, b,
                            0f, 1f, 0f, 0f, b,
                            0f, 0f, 1f, 0f, b,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                    satMatrix.timesAssign(brightMatrix)
                    satMatrix
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(14.dp))
                ) {
                    MediaThumbnail(
                        uri = item.uri,
                        mediaType = item.mediaType,
                        showTypeBadge = false,
                        contentScale = if (settings.scaleMode == ScaleMode.FIT || settings.scaleMode == ScaleMode.FIT_BLUR) {
                            ContentScale.Fit
                        } else {
                            ContentScale.Crop
                        },
                        colorFilter = ColorFilter.colorMatrix(cm),
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                if (settings.blurAmount > 0.01f) {
                                    Modifier.blur((settings.blurAmount * 18f).dp)
                                } else Modifier
                            )
                    )
                    if (settings.darkenAmount > 0.005f) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = settings.darkenAmount))
                        )
                    }
                }
            }

            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text(
                    text = stringResource(R.string.pref_scale_mode),
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ScaleMode.entries) { mode ->
                        FilterChip(
                            selected = settings.scaleMode == mode,
                            onClick = { onUpdateSettings { it.copy(scaleMode = mode) } },
                            label = { Text(scaleModeLabel(mode)) }
                        )
                    }
                }
            }

            ToggleRow(
                label = stringResource(R.string.pref_parallax),
                checked = settings.parallaxEnabled,
                onCheckedChange = { v -> onUpdateSettings { it.copy(parallaxEnabled = v) } }
            )
            ToggleRow(
                label = stringResource(R.string.pref_force_portrait),
                checked = settings.forcePortrait,
                onCheckedChange = { v -> onUpdateSettings { it.copy(forcePortrait = v) } }
            )

            SliderRow(
                label = stringResource(R.string.pref_transition_ms, settings.transitionDurationMs),
                value = settings.transitionDurationMs.toFloat(),
                valueRange = 0f..1500f,
                onValueChange = { v ->
                    val snapped = (v / 50f).roundToInt() * 50
                    onUpdateSettings { it.copy(transitionDurationMs = snapped) }
                }
            )
            SliderRow(
                label = stringResource(R.string.pref_darken, (settings.darkenAmount * 100).roundToInt()),
                value = settings.darkenAmount,
                valueRange = 0f..0.85f,
                onValueChange = { v -> onUpdateSettings { it.copy(darkenAmount = v) } }
            )
            SliderRow(
                label = stringResource(R.string.pref_brightness, settings.brightness * 100f),
                value = settings.brightness,
                valueRange = -0.4f..0.4f,
                onValueChange = { v -> onUpdateSettings { it.copy(brightness = v) } }
            )
            SliderRow(
                label = stringResource(R.string.pref_saturation, (settings.saturation * 100).roundToInt()),
                value = settings.saturation,
                valueRange = 0f..2f,
                onValueChange = { v -> onUpdateSettings { it.copy(saturation = v) } }
            )
            SliderRow(
                label = stringResource(R.string.pref_hue, settings.hueDegrees),
                value = settings.hueDegrees,
                valueRange = -180f..180f,
                onValueChange = { v -> onUpdateSettings { it.copy(hueDegrees = v) } }
            )
            SliderRow(
                label = stringResource(R.string.pref_blur, (settings.blurAmount * 100).roundToInt()),
                value = settings.blurAmount,
                valueRange = 0f..1f,
                onValueChange = { v -> onUpdateSettings { it.copy(blurAmount = v) } }
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                TextButton(
                    onClick = {
                        onUpdateSettings {
                            it.copy(
                                darkenAmount = 0f,
                                brightness = 0f,
                                saturation = 1f,
                                hueDegrees = 0f,
                                blurAmount = 0f
                            )
                        }
                    }
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.pref_reset_visuals))
                }
            }
        }

        // --- 3. Video Engine ---
        SettingsGroupCard(title = stringResource(R.string.section_video)) {
            ToggleRow(
                label = stringResource(R.string.pref_video_mute),
                checked = settings.videoMuted,
                onCheckedChange = { v -> onUpdateSettings { it.copy(videoMuted = v) } }
            )
            if (!settings.videoMuted) {
                SliderRow(
                    label = stringResource(R.string.pref_video_volume, (settings.videoVolume * 100).roundToInt()),
                    value = settings.videoVolume,
                    valueRange = 0f..1f,
                    onValueChange = { v -> onUpdateSettings { it.copy(videoVolume = v) } }
                )
            }
            SliderRow(
                label = stringResource(R.string.pref_video_speed, settings.videoSpeed),
                value = settings.videoSpeed,
                valueRange = 0.25f..2.0f,
                onValueChange = { v ->
                    val snapped = (v * 20f).roundToInt() / 20f
                    onUpdateSettings { it.copy(videoSpeed = snapped) }
                }
            )
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text(
                    text = stringResource(R.string.pref_video_loop_mode),
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = settings.videoLoopMode == VideoLoopMode.INFINITE,
                        onClick = { onUpdateSettings { it.copy(videoLoopMode = VideoLoopMode.INFINITE) } },
                        label = { Text(stringResource(R.string.loop_infinite)) }
                    )
                    FilterChip(
                        selected = settings.videoLoopMode == VideoLoopMode.ADVANCE_AFTER_LOOPS,
                        onClick = { onUpdateSettings { it.copy(videoLoopMode = VideoLoopMode.ADVANCE_AFTER_LOOPS) } },
                        label = { Text(stringResource(R.string.loop_advance)) }
                    )
                }
            }
            if (settings.videoLoopMode == VideoLoopMode.ADVANCE_AFTER_LOOPS) {
                SliderRow(
                    label = stringResource(R.string.pref_video_loop_count, settings.videoLoopCountBeforeAdvance),
                    value = settings.videoLoopCountBeforeAdvance.toFloat(),
                    valueRange = 1f..10f,
                    onValueChange = { v -> onUpdateSettings { it.copy(videoLoopCountBeforeAdvance = v.roundToInt()) } }
                )
            }
            ToggleRow(
                label = stringResource(R.string.pref_pause_power_saver),
                checked = settings.pauseVideoOnPowerSaver,
                onCheckedChange = { v -> onUpdateSettings { it.copy(pauseVideoOnPowerSaver = v) } }
            )
            ToggleRow(
                label = stringResource(R.string.pref_video_monet),
                checked = settings.computeDynamicColorsForVideo,
                onCheckedChange = { v -> onUpdateSettings { it.copy(computeDynamicColorsForVideo = v) } }
            )
        }

        // --- 4. Folder Sync ---
        SettingsGroupCard(title = stringResource(R.string.section_folders)) {
            ToggleRow(
                label = stringResource(R.string.pref_auto_rescan),
                checked = settings.autoRescanEnabled,
                onCheckedChange = { v -> onUpdateSettings { it.copy(autoRescanEnabled = v) } }
            )
            if (settings.autoRescanEnabled) {
                SliderRow(
                    label = stringResource(R.string.pref_auto_rescan_hours, settings.autoRescanIntervalHours),
                    value = settings.autoRescanIntervalHours.toFloat(),
                    valueRange = 1f..48f,
                    onValueChange = { v -> onUpdateSettings { it.copy(autoRescanIntervalHours = v.roundToInt()) } }
                )
            }
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                OutlinedButton(
                    onClick = onScanAllFolders,
                    enabled = !isScanning,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isScanning) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.action_scan_now))
                }
            }
        }

        // --- 5. System & Automation ---
        SettingsGroupCard(title = stringResource(R.string.section_system)) {
            ListItem(
                headlineContent = { Text(stringResource(R.string.action_enable_live_wallpaper)) },
                leadingContent = { Icon(Icons.Rounded.Wallpaper, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onEnableLiveWallpaper)
            )
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            ListItem(
                headlineContent = { Text(stringResource(R.string.pref_battery_optimization)) },
                supportingContent = {
                    Text(
                        stringResource(
                            if (isBatteryUnrestricted) R.string.pref_battery_unrestricted
                            else R.string.pref_battery_optimized_desc
                        )
                    )
                },
                leadingContent = { Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null) },
                modifier = Modifier.clickable(enabled = !isBatteryUnrestricted, onClick = onRequestBatteryOptimization)
            )
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            ListItem(
                headlineContent = { Text(stringResource(R.string.pref_automation_intents)) },
                leadingContent = { Icon(Icons.Rounded.Code, contentDescription = null) },
                modifier = Modifier.clickable { showAutomationDialog = true }
            )
        }

        Spacer(Modifier.height(16.dp))
    }

    if (showAutomationDialog) {
        AlertDialog(
            onDismissRequest = { showAutomationDialog = false },
            title = { Text(stringResource(R.string.pref_automation_intents)) },
            text = { Text(stringResource(R.string.automation_dialog_body)) },
            confirmButton = {
                TextButton(onClick = { showAutomationDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }
}

@Composable
private fun SettingsGroupCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp)
        )
        Surface(
            shape = RoundedCornerShape(18.dp),
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
            ) {
                content()
            }
        }
    }
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange
        )
    }
}

@Composable
fun scaleModeLabel(mode: ScaleMode): String = when (mode) {
    ScaleMode.FILL -> stringResource(R.string.scale_fill)
    ScaleMode.FIT -> stringResource(R.string.scale_fit)
    ScaleMode.FIT_BLUR -> stringResource(R.string.scale_fit_blur)
    ScaleMode.STRETCH -> stringResource(R.string.scale_stretch)
    ScaleMode.ORIGINAL -> stringResource(R.string.scale_original)
}

@Composable
private fun intervalUnitLabel(unit: IntervalUnit): String = when (unit) {
    IntervalUnit.MINUTES -> stringResource(R.string.unit_minutes)
    IntervalUnit.HOURS -> stringResource(R.string.unit_hours)
    IntervalUnit.DAYS -> stringResource(R.string.unit_days)
}
