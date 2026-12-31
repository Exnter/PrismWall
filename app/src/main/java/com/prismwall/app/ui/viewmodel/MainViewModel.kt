package com.prismwall.app.ui.viewmodel

import android.app.Application
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.RectF
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.prismwall.app.PrismWallApplication
import com.prismwall.app.R
import com.prismwall.app.data.local.RuleEntity
import com.prismwall.app.data.local.WallpaperItemEntity
import com.prismwall.app.data.local.WatchedFolderEntity
import com.prismwall.app.domain.engine.ActiveWallpaperSnapshot
import com.prismwall.app.domain.engine.ChangeReason
import com.prismwall.app.domain.model.AlbumWithStats
import com.prismwall.app.domain.model.AppSettings
import com.prismwall.app.domain.model.ScaleMode
import com.prismwall.app.domain.model.ScreenPosture
import com.prismwall.app.domain.model.ScreenTarget
import com.prismwall.app.engine.PrismWallpaperService
import com.prismwall.app.engine.StaticTarget
import com.prismwall.app.integration.PrismWallWidgetProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as PrismWallApplication
    private val container = app.container
    private val repo = container.repository
    private val coordinator = container.rotationCoordinator

    val settings: StateFlow<AppSettings> = repo.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AppSettings()
    )

    val albums: StateFlow<List<AlbumWithStats>> = repo.albumsWithStatsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val rules: StateFlow<List<RuleEntity>> = repo.rulesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val activeWallpaper: StateFlow<ActiveWallpaperSnapshot> = coordinator.activeWallpaper
    val coverWallpaper: StateFlow<ActiveWallpaperSnapshot> = coordinator.coverWallpaper
    val mainWallpaper: StateFlow<ActiveWallpaperSnapshot> = coordinator.mainWallpaper

    fun onAppPostureChanged(posture: ScreenPosture) {
        coordinator.onActivePostureChanged(posture)
    }

    private val _isLiveWallpaperActive = MutableStateFlow(checkLiveWallpaperActive())
    val isLiveWallpaperActive: StateFlow<Boolean> = _isLiveWallpaperActive.asStateFlow()

    private val _isBatteryUnrestricted = MutableStateFlow(checkBatteryUnrestricted())
    val isBatteryUnrestricted: StateFlow<Boolean> = _isBatteryUnrestricted.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _snackbarMessage = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarMessage: SharedFlow<String> = _snackbarMessage.asSharedFlow()

    init {
        viewModelScope.launch {
            repo.ensureDefaultAlbum(app.getString(R.string.default_album_name))
            coordinator.hydrateCurrentState()
        }
    }

    fun refreshSystemStatus() {
        _isLiveWallpaperActive.value = checkLiveWallpaperActive()
        _isBatteryUnrestricted.value = checkBatteryUnrestricted()
    }

    fun observeAlbum(albumId: Long) = repo.observeAlbum(albumId)

    fun observeItemsInAlbum(albumId: Long): Flow<List<WallpaperItemEntity>> = repo.observeItemsInAlbum(albumId)

    fun observeFoldersInAlbum(albumId: Long): Flow<List<WatchedFolderEntity>> = repo.observeFoldersInAlbum(albumId)

    // --- Wallpaper Controls ---

    fun nextWallpaper(posture: ScreenPosture = coordinator.currentPosture) {
        viewModelScope.launch {
            coordinator.nextWallpaper(ChangeReason.MANUAL, posture = posture)
            PrismWallWidgetProvider.refreshAllWidgets(app)
        }
    }

    fun previousWallpaper(posture: ScreenPosture = coordinator.currentPosture) {
        viewModelScope.launch {
            coordinator.previousWallpaper(posture = posture)
            PrismWallWidgetProvider.refreshAllWidgets(app)
        }
    }

    fun togglePause() {
        viewModelScope.launch {
            val paused = coordinator.togglePause()
            PrismWallWidgetProvider.refreshAllWidgets(app)
            emitMsg(app.getString(if (paused) R.string.toast_paused else R.string.toast_resumed))
        }
    }

    fun setCurrentItem(itemId: Long) {
        viewModelScope.launch {
            coordinator.setSpecificItem(itemId, ChangeReason.MANUAL)
            PrismWallWidgetProvider.refreshAllWidgets(app)
        }
    }

    fun switchToAlbum(albumId: Long) {
        viewModelScope.launch {
            val snap = coordinator.switchToAlbum(albumId, ChangeReason.MANUAL)
            snap.albumName?.let {
                emitMsg(app.getString(R.string.toast_switched_album, it))
            }
            PrismWallWidgetProvider.refreshAllWidgets(app)
        }
    }

    fun applyStaticWallpaper(item: WallpaperItemEntity, target: StaticTarget) {
        viewModelScope.launch {
            val ok = container.staticApplier.applyStatic(Uri.parse(item.uri), item.mediaType, target)
            emitMsg(app.getString(if (ok) R.string.static_applied else R.string.error_file_unreadable))
        }
    }

    // --- Album Management ---

    fun createAlbum(name: String, screenTarget: ScreenTarget = ScreenTarget.ALL) {
        viewModelScope.launch {
            if (name.isBlank()) return@launch
            repo.createAlbum(name, screenTarget)
        }
    }

    fun renameAlbum(albumId: Long, newName: String) {
        viewModelScope.launch {
            repo.renameAlbum(albumId, newName)
        }
    }

    fun setAlbumEnabled(albumId: Long, enabled: Boolean) {
        viewModelScope.launch {
            repo.setAlbumEnabled(albumId, enabled)
        }
    }

    fun setAlbumScreenTarget(albumId: Long, target: ScreenTarget) {
        viewModelScope.launch {
            repo.setAlbumScreenTarget(albumId, target)
        }
    }

    fun deleteAlbum(albumId: Long) {
        viewModelScope.launch {
            repo.deleteAlbum(albumId)
            coordinator.hydrateCurrentState()
        }
    }

    fun addMediaToAlbum(albumId: Long, uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val added = repo.addMediaUris(albumId, uris)
            emitMsg(app.getString(R.string.added_items_count, added))
            if (activeWallpaper.value.item == null && added > 0) {
                coordinator.hydrateCurrentState()
            }
        }
    }

    fun linkFolderToAlbum(albumId: Long, treeUri: Uri) {
        viewModelScope.launch {
            _isScanning.value = true
            try {
                val res = repo.linkFolderAndScan(albumId, treeUri)
                if (res.error != null) {
                    emitMsg(res.error)
                } else {
                    emitMsg(app.getString(R.string.scan_result, res.addedCount, res.removedCount))
                }
                if (activeWallpaper.value.item == null && res.addedCount > 0) {
                    coordinator.hydrateCurrentState()
                }
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun removeWatchedFolder(folderId: Long) {
        viewModelScope.launch {
            repo.removeWatchedFolder(folderId, removeSyncedItems = true)
        }
    }

    fun scanAlbumFolders(albumId: Long) {
        viewModelScope.launch {
            _isScanning.value = true
            try {
                val res = repo.scanAlbumFolders(albumId)
                emitMsg(res.error ?: app.getString(R.string.scan_result, res.addedCount, res.removedCount))
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun scanAllFolders() {
        viewModelScope.launch {
            _isScanning.value = true
            try {
                val res = repo.scanAllFolders()
                emitMsg(res.error ?: app.getString(R.string.scan_result, res.addedCount, res.removedCount))
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun deleteItems(ids: List<Long>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            repo.deleteItems(ids)
            emitMsg(app.getString(R.string.deleted_items_count, ids.size))
            if (activeWallpaper.value.item?.id in ids) {
                coordinator.nextWallpaper(ChangeReason.MANUAL)
            }
        }
    }

    fun updateItemOverrides(
        itemId: Long,
        screenTarget: ScreenTarget,
        coverCrop: String?,
        mainCrop: String?,
        trimStartMs: Long,
        trimEndMs: Long,
        speedOverride: Float?,
        scaleModeOverride: ScaleMode?
    ) {
        viewModelScope.launch {
            repo.updateItemOverrides(
                itemId,
                screenTarget,
                coverCrop,
                mainCrop,
                trimStartMs,
                trimEndMs,
                speedOverride,
                scaleModeOverride
            )
            coordinator.refreshItemInPlace(itemId)
        }
    }

    fun updateItemScreenTarget(itemId: Long, target: ScreenTarget) {
        viewModelScope.launch {
            repo.updateItemScreenTarget(itemId, target)
            coordinator.refreshItemInPlace(itemId)
        }
    }

    fun updateItemCrops(itemId: Long, coverCrop: String?, mainCrop: String?) {
        viewModelScope.launch {
            repo.updateItemCrops(itemId, coverCrop, mainCrop)
            coordinator.refreshItemInPlace(itemId)
            emitMsg(app.getString(R.string.crop_applied))
        }
    }

    fun cropAndAddCopy(albumId: Long, sourceUri: Uri, normalizedCrop: RectF) {
        viewModelScope.launch {
            val savedUri = container.bitmapLoader.saveCroppedCopy(sourceUri, normalizedCrop)
            if (savedUri != null) {
                repo.addMediaUris(albumId, listOf(savedUri))
                emitMsg(app.getString(R.string.crop_saved))
            } else {
                emitMsg(app.getString(R.string.crop_failed))
            }
        }
    }

    // --- Rules ---

    fun saveRule(rule: RuleEntity) {
        viewModelScope.launch {
            repo.upsertRule(rule)
            coordinator.checkIntervalAndRotateIfDue()
        }
    }

    fun setRuleEnabled(ruleId: Long, enabled: Boolean) {
        viewModelScope.launch {
            repo.setRuleEnabled(ruleId, enabled)
            coordinator.checkIntervalAndRotateIfDue()
        }
    }

    fun deleteRule(ruleId: Long) {
        viewModelScope.launch {
            repo.deleteRule(ruleId)
        }
    }

    fun getCurrentLocationPair(): Pair<Double, Double>? {
        val loc = coordinator.getBestLastKnownLocation() ?: return null
        return loc.latitude to loc.longitude
    }

    // --- Settings ---

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            repo.settings.update(transform)
            val updated = repo.settings.getSettings()
            container.rotationScheduler.syncSchedules(updated)
        }
    }

    // --- System Intents ---

    fun buildLiveWallpaperPickerIntent(): Intent {
        return Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
            putExtra(
                WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                ComponentName(app, PrismWallpaperService::class.java)
            )
        }
    }

    fun buildFallbackLiveWallpaperIntent(): Intent {
        return Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)
    }

    fun buildBatteryOptimizationIntent(): Intent {
        return Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${app.packageName}")
        }
    }

    private fun checkLiveWallpaperActive(): Boolean {
        return runCatching {
            val info = WallpaperManager.getInstance(app).wallpaperInfo
            info?.packageName == app.packageName &&
                info.serviceName == PrismWallpaperService::class.java.name
        }.getOrDefault(false)
    }

    private fun checkBatteryUnrestricted(): Boolean {
        val pm = app.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(app.packageName)
    }

    private fun emitMsg(msg: String) {
        _snackbarMessage.tryEmit(msg)
    }
}
