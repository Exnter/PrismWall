package com.prismwall.app.integration

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.prismwall.app.PrismWallApplication
import com.prismwall.app.domain.engine.ChangeReason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class WallpaperActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val app = context.applicationContext as? PrismWallApplication ?: return
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val container = app.container
                when (action) {
                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_MY_PACKAGE_REPLACED -> {
                        val settings = container.repository.settings.getSettings()
                        container.rotationScheduler.syncSchedules(settings)
                        container.rotationCoordinator.hydrateCurrentState()
                    }
                    ACTION_TIMER_TICK -> {
                        container.rotationCoordinator.checkIntervalAndRotateIfDue()
                        val settings = container.repository.settings.getSettings()
                        container.rotationScheduler.syncRotationSchedule(settings)
                    }
                    ACTION_NEXT -> {
                        container.rotationCoordinator.nextWallpaper(ChangeReason.EXTERNAL_INTENT)
                    }
                    ACTION_PREVIOUS -> {
                        container.rotationCoordinator.previousWallpaper()
                    }
                    ACTION_PAUSE_RESUME -> {
                        container.rotationCoordinator.togglePause()
                    }
                    ACTION_NEXT_ALBUM -> {
                        container.rotationCoordinator.switchToNextAlbum(ChangeReason.EXTERNAL_INTENT)
                    }
                    ACTION_SWITCH_ALBUM -> {
                        val albumId = intent.getLongExtra(EXTRA_ALBUM_ID, -1L)
                        val albumName = intent.getStringExtra(EXTRA_ALBUM_NAME)
                        when {
                            albumId > 0L -> container.rotationCoordinator.switchToAlbum(albumId, ChangeReason.EXTERNAL_INTENT)
                            !albumName.isNullOrBlank() -> container.rotationCoordinator.switchToAlbumByName(albumName, ChangeReason.EXTERNAL_INTENT)
                        }
                    }
                }
                PrismWallWidgetProvider.refreshAllWidgets(context)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_NEXT = "com.prismwall.app.action.NEXT"
        const val ACTION_PREVIOUS = "com.prismwall.app.action.PREVIOUS"
        const val ACTION_PAUSE_RESUME = "com.prismwall.app.action.PAUSE_RESUME"
        const val ACTION_NEXT_ALBUM = "com.prismwall.app.action.NEXT_ALBUM"
        const val ACTION_SWITCH_ALBUM = "com.prismwall.app.action.SWITCH_ALBUM"
        const val ACTION_TIMER_TICK = "com.prismwall.app.action.TIMER_TICK"

        const val EXTRA_ALBUM_ID = "album_id"
        const val EXTRA_ALBUM_NAME = "album_name"
    }
}
