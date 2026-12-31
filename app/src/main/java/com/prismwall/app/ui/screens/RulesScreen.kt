package com.prismwall.app.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.prismwall.app.R
import com.prismwall.app.data.local.RuleEntity
import com.prismwall.app.domain.model.AlbumWithStats
import com.prismwall.app.domain.model.DayMask
import com.prismwall.app.domain.model.RuleType
import com.prismwall.app.domain.model.ScreenPosture
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun RulesScreen(
    rules: List<RuleEntity>,
    albums: List<AlbumWithStats>,
    activeRuleId: Long,
    onSaveRule: (RuleEntity) -> Unit,
    onSetRuleEnabled: (Long, Boolean) -> Unit,
    onDeleteRule: (Long) -> Unit,
    onGetCurrentLocation: () -> Pair<Double, Double>?,
    modifier: Modifier = Modifier
) {
    var editingRule by remember { mutableStateOf<RuleEntity?>(null) }
    var isCreatingNew by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<RuleEntity?>(null) }

    val albumNames = remember(albums) { albums.associate { it.id to it.name } }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            if (albums.isNotEmpty()) {
                FloatingActionButton(onClick = {
                    isCreatingNew = true
                    editingRule = RuleEntity(
                        name = "",
                        type = RuleType.TIME,
                        targetAlbumId = albums.first().id,
                        priority = rules.size
                    )
                }) {
                    Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.rule_add))
                }
            }
        }
    ) { padding ->
        if (rules.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoMode,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = stringResource(R.string.rules_empty_hint),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(rules, key = { it.id }) { rule ->
                    val isActive = rule.id == activeRuleId && rule.isEnabled
                    ElevatedCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                isCreatingNew = false
                                editingRule = rule
                            },
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = when (rule.type) {
                                    RuleType.TIME -> Icons.Rounded.Schedule
                                    RuleType.LOCATION -> Icons.Rounded.LocationOn
                                    RuleType.SCREEN_POSTURE -> Icons.Rounded.Devices
                                    RuleType.DARK_MODE -> Icons.Rounded.DarkMode
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(26.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = rule.name.ifBlank { ruleTypeLabel(rule.type) },
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    if (isActive) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = stringResource(R.string.rule_active_badge),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = ruleSummary(rule, albumNames[rule.targetAlbumId] ?: "#${rule.targetAlbumId}"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = rule.isEnabled,
                                onCheckedChange = { onSetRuleEnabled(rule.id, it) }
                            )
                            IconButton(onClick = { deleteTarget = rule }) {
                                Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.action_delete))
                            }
                        }
                    }
                }
            }
        }
    }

    editingRule?.let { initial ->
        RuleEditorSheet(
            initial = initial,
            isNew = isCreatingNew,
            albums = albums,
            onDismiss = { editingRule = null },
            onSave = { updated ->
                onSaveRule(updated)
                editingRule = null
            },
            onGetCurrentLocation = onGetCurrentLocation
        )
    }

    deleteTarget?.let { rule ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.action_delete)) },
            text = { Text(stringResource(R.string.rule_delete_confirm, rule.name.ifBlank { ruleTypeLabel(rule.type) })) },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteRule(rule.id)
                    deleteTarget = null
                }) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RuleEditorSheet(
    initial: RuleEntity,
    isNew: Boolean,
    albums: List<AlbumWithStats>,
    onDismiss: () -> Unit,
    onSave: (RuleEntity) -> Unit,
    onGetCurrentLocation: () -> Pair<Double, Double>?
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by remember(initial) { mutableStateOf(initial.name) }
    var type by remember(initial) { mutableStateOf(initial.type) }
    var targetAlbumId by remember(initial) { mutableStateOf(initial.targetAlbumId) }

    // Time fields
    var dayMask by remember(initial) { mutableIntStateOf(initial.daysOfWeekMask) }
    var startHourText by remember(initial) { mutableStateOf((initial.startMinuteOfDay / 60).toString()) }
    var startMinText by remember(initial) { mutableStateOf(String.format(Locale.US, "%02d", initial.startMinuteOfDay % 60)) }
    var endHourText by remember(initial) { mutableStateOf((initial.endMinuteOfDay / 60).toString()) }
    var endMinText by remember(initial) { mutableStateOf(String.format(Locale.US, "%02d", initial.endMinuteOfDay % 60)) }

    // Location fields
    var latText by remember(initial) { mutableStateOf(if (initial.latitude == 0.0) "" else String.format(Locale.US, "%.5f", initial.latitude)) }
    var lonText by remember(initial) { mutableStateOf(if (initial.longitude == 0.0) "" else String.format(Locale.US, "%.5f", initial.longitude)) }
    var radiusMeters by remember(initial) { mutableFloatStateOf(initial.radiusMeters.coerceIn(100f, 5000f)) }

    // Posture & Dark Mode fields
    var postureTarget by remember(initial) { mutableStateOf(initial.postureTarget) }
    var darkModeTarget by remember(initial) { mutableStateOf(initial.darkModeTarget) }

    val locPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.any { it }) {
            onGetCurrentLocation()?.let { (lat, lon) ->
                latText = String.format(Locale.US, "%.5f", lat)
                lonText = String.format(Locale.US, "%.5f", lon)
            }
        }
    }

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
            Text(
                text = stringResource(if (isNew) R.string.rule_add else R.string.rule_edit),
                style = MaterialTheme.typography.titleLarge
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.rule_name_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Text(stringResource(R.string.rule_type_label), style = MaterialTheme.typography.titleSmall)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(RuleType.entries) { option ->
                    FilterChip(
                        selected = type == option,
                        onClick = { type = option },
                        label = { Text(ruleTypeLabel(option)) }
                    )
                }
            }

            when (type) {
                RuleType.TIME -> {
                    Text(stringResource(R.string.rule_days), style = MaterialTheme.typography.titleSmall)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = dayMask == DayMask.EVERYDAY,
                                onClick = { dayMask = DayMask.EVERYDAY },
                                label = { Text(stringResource(R.string.rule_days_everyday)) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = dayMask == DayMask.WEEKDAYS,
                                onClick = { dayMask = DayMask.WEEKDAYS },
                                label = { Text(stringResource(R.string.rule_days_weekdays)) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = dayMask == DayMask.WEEKENDS,
                                onClick = { dayMask = DayMask.WEEKENDS },
                                label = { Text(stringResource(R.string.rule_days_weekends)) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = startHourText,
                            onValueChange = { startHourText = it.filter(Char::isDigit).take(2) },
                            label = { Text("${stringResource(R.string.rule_start_time)} (H)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = startMinText,
                            onValueChange = { startMinText = it.filter(Char::isDigit).take(2) },
                            label = { Text("Min") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = endHourText,
                            onValueChange = { endHourText = it.filter(Char::isDigit).take(2) },
                            label = { Text("${stringResource(R.string.rule_end_time)} (H)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = endMinText,
                            onValueChange = { endMinText = it.filter(Char::isDigit).take(2) },
                            label = { Text("Min") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                RuleType.LOCATION -> {
                    FilledTonalButton(
                        onClick = {
                            val current = onGetCurrentLocation()
                            if (current != null) {
                                latText = String.format(Locale.US, "%.5f", current.first)
                                lonText = String.format(Locale.US, "%.5f", current.second)
                            } else {
                                locPermissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.rule_use_current_location))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = latText,
                            onValueChange = { latText = it },
                            label = { Text(stringResource(R.string.rule_latitude)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = lonText,
                            onValueChange = { lonText = it },
                            label = { Text(stringResource(R.string.rule_longitude)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Text(stringResource(R.string.rule_radius, radiusMeters.roundToInt()))
                    Slider(
                        value = radiusMeters,
                        onValueChange = { radiusMeters = (it / 50f).roundToInt() * 50f },
                        valueRange = 100f..5000f
                    )
                }

                RuleType.SCREEN_POSTURE -> {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { postureTarget = ScreenPosture.COMPACT_COVER },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = postureTarget == ScreenPosture.COMPACT_COVER,
                                onClick = { postureTarget = ScreenPosture.COMPACT_COVER }
                            )
                            Text(stringResource(R.string.rule_posture_cover), modifier = Modifier.padding(start = 6.dp))
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { postureTarget = ScreenPosture.EXPANDED_MAIN },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = postureTarget == ScreenPosture.EXPANDED_MAIN,
                                onClick = { postureTarget = ScreenPosture.EXPANDED_MAIN }
                            )
                            Text(stringResource(R.string.rule_posture_main), modifier = Modifier.padding(start = 6.dp))
                        }
                    }
                }

                RuleType.DARK_MODE -> {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { darkModeTarget = true },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = darkModeTarget, onClick = { darkModeTarget = true })
                            Text(stringResource(R.string.rule_theme_dark), modifier = Modifier.padding(start = 6.dp))
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { darkModeTarget = false },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = !darkModeTarget, onClick = { darkModeTarget = false })
                            Text(stringResource(R.string.rule_theme_light), modifier = Modifier.padding(start = 6.dp))
                        }
                    }
                }
            }

            Text(stringResource(R.string.rule_target_album), style = MaterialTheme.typography.titleSmall)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(albums, key = { it.id }) { album ->
                    FilterChip(
                        selected = targetAlbumId == album.id,
                        onClick = { targetAlbumId = album.id },
                        label = { Text(album.name) }
                    )
                }
            }

            Button(
                onClick = {
                    val sh = (startHourText.toIntOrNull() ?: 8).coerceIn(0, 23)
                    val sm = (startMinText.toIntOrNull() ?: 0).coerceIn(0, 59)
                    val eh = (endHourText.toIntOrNull() ?: 18).coerceIn(0, 23)
                    val em = (endMinText.toIntOrNull() ?: 0).coerceIn(0, 59)
                    val rule = initial.copy(
                        name = name.trim(),
                        type = type,
                        targetAlbumId = targetAlbumId,
                        daysOfWeekMask = dayMask,
                        startMinuteOfDay = sh * 60 + sm,
                        endMinuteOfDay = eh * 60 + em,
                        latitude = latText.toDoubleOrNull() ?: 0.0,
                        longitude = lonText.toDoubleOrNull() ?: 0.0,
                        radiusMeters = radiusMeters,
                        postureTarget = postureTarget,
                        darkModeTarget = darkModeTarget
                    )
                    onSave(rule)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.action_save))
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ruleTypeLabel(type: RuleType): String = when (type) {
    RuleType.TIME -> stringResource(R.string.rule_type_time)
    RuleType.LOCATION -> stringResource(R.string.rule_type_location)
    RuleType.SCREEN_POSTURE -> stringResource(R.string.rule_type_posture)
    RuleType.DARK_MODE -> stringResource(R.string.rule_type_dark_mode)
}

@Composable
private fun ruleSummary(rule: RuleEntity, albumName: String): String {
    val cond = when (rule.type) {
        RuleType.TIME -> {
            val s = String.format(Locale.US, "%02d:%02d", rule.startMinuteOfDay / 60, rule.startMinuteOfDay % 60)
            val e = String.format(Locale.US, "%02d:%02d", rule.endMinuteOfDay / 60, rule.endMinuteOfDay % 60)
            "$s – $e"
        }
        RuleType.LOCATION -> {
            String.format(Locale.US, "%.4f, %.4f (%dm)", rule.latitude, rule.longitude, rule.radiusMeters.roundToInt())
        }
        RuleType.SCREEN_POSTURE -> {
            if (rule.postureTarget == ScreenPosture.COMPACT_COVER) {
                stringResource(R.string.rule_posture_cover)
            } else {
                stringResource(R.string.rule_posture_main)
            }
        }
        RuleType.DARK_MODE -> {
            if (rule.darkModeTarget) stringResource(R.string.rule_theme_dark) else stringResource(R.string.rule_theme_light)
        }
    }
    return "$cond  →  $albumName"
}
