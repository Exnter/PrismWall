package com.prismwall.app.integration

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.prismwall.app.PrismWallApplication
import com.prismwall.app.R
import com.prismwall.app.domain.engine.ChangeReason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class PrismWallTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartListening() {
        super.onStartListening()
        refreshTileState()
    }

    override fun onClick() {
        super.onClick()
        val app = application as? PrismWallApplication ?: return
        scope.launch {
            app.container.rotationCoordinator.nextWallpaper(ChangeReason.QS_TILE)
            PrismWallWidgetProvider.refreshAllWidgets(applicationContext)
            refreshTileState()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun refreshTileState() {
        val tile = qsTile ?: return
        val app = application as? PrismWallApplication ?: return
        scope.launch {
            val settings = app.container.repository.settings.getSettings()
            val snap = app.container.rotationCoordinator.activeWallpaper.value
            tile.label = getString(R.string.qs_tile_label)
            tile.state = if (settings.isPaused) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = when {
                    settings.isPaused -> getString(R.string.status_paused)
                    !snap.albumName.isNullOrBlank() -> snap.albumName
                    else -> getString(R.string.status_active)
                }
            }
            tile.updateTile()
        }
    }
}
