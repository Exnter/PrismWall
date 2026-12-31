package com.prismwall.app.integration

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.prismwall.app.PrismWallApplication
import com.prismwall.app.R
import com.prismwall.app.data.local.WidgetConfigEntity
import com.prismwall.app.domain.model.WidgetActionType
import com.prismwall.app.ui.theme.PrismWallTheme
import kotlinx.coroutines.launch

class WidgetConfigActivity : ComponentActivity() {

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        setResult(Activity.RESULT_CANCELED)
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        val container = (application as PrismWallApplication).container

        setContent {
            PrismWallTheme {
                val albums by container.repository.albumsWithStatsFlow.collectAsState(initial = emptyList())
                val scope = rememberCoroutineScope()

                var selectedAction by remember { mutableStateOf(WidgetActionType.NEXT_WALLPAPER) }
                var selectedAlbumId by remember { mutableStateOf<Long?>(null) }
                var labelText by remember { mutableStateOf("") }
                var textColor by remember { mutableIntStateOf(PrismWallWidgetProvider.PRESET_TEXT_COLORS.first()) }
                var showBackground by remember { mutableStateOf(true) }

                Scaffold(
                    topBar = {
                        TopAppBar(title = { Text(stringResource(R.string.widget_config_title)) })
                    }
                ) { padding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.widget_action_label),
                            style = MaterialTheme.typography.titleMedium
                        )

                        WidgetActionType.entries.forEach { actionType ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedAction = actionType }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selectedAction == actionType,
                                    onClick = { selectedAction = actionType }
                                )
                                Text(
                                    text = PrismWallWidgetProvider.defaultLabelForAction(this@WidgetConfigActivity, actionType),
                                    modifier = Modifier.padding(start = 8.dp)
                                )
                            }
                        }

                        if (selectedAction == WidgetActionType.SWITCH_ALBUM && albums.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.rule_target_album),
                                style = MaterialTheme.typography.titleSmall
                            )
                            albums.forEach { album ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { selectedAlbumId = album.id }
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = selectedAlbumId == album.id,
                                        onClick = { selectedAlbumId = album.id }
                                    )
                                    Text(album.name, modifier = Modifier.padding(start = 8.dp))
                                }
                            }
                        }

                        OutlinedTextField(
                            value = labelText,
                            onValueChange = { labelText = it },
                            label = { Text(stringResource(R.string.widget_text_label)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(stringResource(R.string.widget_show_bg))
                            Switch(checked = showBackground, onCheckedChange = { showBackground = it })
                        }

                        Text(
                            text = stringResource(R.string.widget_text_color),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            PrismWallWidgetProvider.PRESET_TEXT_COLORS.forEach { argb ->
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(Color(argb))
                                        .border(
                                            width = if (textColor == argb) 3.dp else 1.dp,
                                            color = if (textColor == argb) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                            shape = CircleShape
                                        )
                                        .clickable { textColor = argb }
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        Button(
                            onClick = {
                                scope.launch {
                                    val config = WidgetConfigEntity(
                                        appWidgetId = appWidgetId,
                                        actionType = selectedAction,
                                        targetAlbumId = selectedAlbumId ?: albums.firstOrNull()?.id,
                                        label = labelText.trim(),
                                        textColor = textColor,
                                        showBackground = showBackground
                                    )
                                    container.repository.saveWidgetConfig(config)
                                    PrismWallWidgetProvider.updateSingleWidget(
                                        this@WidgetConfigActivity,
                                        AppWidgetManager.getInstance(this@WidgetConfigActivity),
                                        appWidgetId
                                    )
                                    val resultIntent = Intent().apply {
                                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                                    }
                                    setResult(Activity.RESULT_OK, resultIntent)
                                    finish()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.action_save))
                        }
                    }
                }
            }
        }
    }
}
