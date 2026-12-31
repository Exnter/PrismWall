package com.prismwall.app.integration

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.widget.RemoteViews
import android.widget.Toast
import com.prismwall.app.MainActivity
import com.prismwall.app.PrismWallApplication
import com.prismwall.app.R
import com.prismwall.app.data.local.WidgetConfigEntity
import com.prismwall.app.domain.engine.ChangeReason
import com.prismwall.app.domain.model.WidgetActionType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PrismWallWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                for (id in appWidgetIds) {
                    updateSingleWidget(context, appWidgetManager, id)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val app = context.applicationContext as? PrismWallApplication ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                for (id in appWidgetIds) {
                    app.container.repository.deleteWidgetConfig(id)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action != ACTION_WIDGET_CLICK) return

        val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val app = context.applicationContext as? PrismWallApplication ?: return
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val config = app.container.repository.getWidgetConfig(appWidgetId)
                    ?: WidgetConfigEntity(appWidgetId = appWidgetId)
                val coordinator = app.container.rotationCoordinator

                when (config.actionType) {
                    WidgetActionType.NEXT_WALLPAPER -> {
                        coordinator.nextWallpaper(ChangeReason.WIDGET)
                    }
                    WidgetActionType.PREVIOUS_WALLPAPER -> {
                        coordinator.previousWallpaper()
                    }
                    WidgetActionType.PAUSE_RESUME -> {
                        val paused = coordinator.togglePause()
                        withContext(Dispatchers.Main) {
                            Toast.makeText(
                                context,
                                if (paused) R.string.toast_paused else R.string.toast_resumed,
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                    WidgetActionType.NEXT_ALBUM -> {
                        val snap = coordinator.switchToNextAlbum(ChangeReason.WIDGET)
                        snap.albumName?.let { name ->
                            withContext(Dispatchers.Main) {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.toast_switched_album, name),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                    WidgetActionType.SWITCH_ALBUM -> {
                        val targetId = config.targetAlbumId
                        if (targetId != null && targetId > 0L) {
                            val snap = coordinator.switchToAlbum(targetId, ChangeReason.WIDGET)
                            snap.albumName?.let { name ->
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.toast_switched_album, name),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        }
                    }
                    WidgetActionType.OPEN_CURRENT -> {
                        val snap = coordinator.activeWallpaper.value
                        val item = snap.item
                        if (item != null) {
                            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(Uri.parse(item.uri), item.mimeType)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            withContext(Dispatchers.Main) {
                                runCatching { context.startActivity(viewIntent) }.onFailure {
                                    Toast.makeText(context, R.string.error_no_viewer, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                    WidgetActionType.OPEN_APP -> {
                        val launchIntent = Intent(context, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        withContext(Dispatchers.Main) {
                            context.startActivity(launchIntent)
                        }
                    }
                }
                refreshAllWidgets(context)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_WIDGET_CLICK = "com.prismwall.app.WIDGET_CLICK"

        suspend fun updateSingleWidget(
            context: Context,
            manager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val app = context.applicationContext as? PrismWallApplication ?: return
            val config = app.container.repository.getWidgetConfig(appWidgetId)
                ?: WidgetConfigEntity(appWidgetId = appWidgetId)

            val views = RemoteViews(context.packageName, R.layout.widget_prismwall)

            val label = config.label.ifBlank { defaultLabelForAction(context, config.actionType) }
            views.setTextViewText(R.id.widget_label, label)
            views.setTextColor(R.id.widget_label, config.textColor)
            views.setInt(
                R.id.widget_root,
                "setBackgroundResource",
                if (config.showBackground) R.drawable.ic_widget_bg else android.R.color.transparent
            )
            views.setImageViewResource(
                R.id.widget_icon,
                if (config.actionType == WidgetActionType.PAUSE_RESUME) R.drawable.ic_shortcut_pause else R.drawable.ic_tile_next
            )
            views.setInt(R.id.widget_icon, "setColorFilter", config.textColor)

            val clickIntent = Intent(context, PrismWallWidgetProvider::class.java).apply {
                action = ACTION_WIDGET_CLICK
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                data = Uri.parse("prismwall://widget/$appWidgetId")
            }
            val pi = PendingIntent.getBroadcast(
                context,
                appWidgetId,
                clickIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, pi)
            manager.updateAppWidget(appWidgetId, views)
        }

        suspend fun refreshAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, PrismWallWidgetProvider::class.java))
            for (id in ids) {
                updateSingleWidget(context, manager, id)
            }
        }

        fun defaultLabelForAction(context: Context, action: WidgetActionType): String = when (action) {
            WidgetActionType.NEXT_WALLPAPER -> context.getString(R.string.action_next_short)
            WidgetActionType.PREVIOUS_WALLPAPER -> context.getString(R.string.action_previous_wallpaper)
            WidgetActionType.PAUSE_RESUME -> context.getString(R.string.action_pause_short)
            WidgetActionType.NEXT_ALBUM -> context.getString(R.string.action_next_album)
            WidgetActionType.SWITCH_ALBUM -> context.getString(R.string.albums_title)
            WidgetActionType.OPEN_CURRENT -> context.getString(R.string.action_open_current)
            WidgetActionType.OPEN_APP -> context.getString(R.string.app_name)
        }

        val PRESET_TEXT_COLORS = listOf(
            Color.WHITE,
            Color.BLACK,
            0xFF90CAF9.toInt(),
            0xFFA5D6A7.toInt(),
            0xFFFFCC80.toInt()
        )
    }
}
