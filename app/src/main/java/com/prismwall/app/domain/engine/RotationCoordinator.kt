package com.prismwall.app.domain.engine

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.SystemClock
import android.view.Display
import androidx.core.content.ContextCompat
import com.prismwall.app.data.local.PlaybackHistoryEntity
import com.prismwall.app.data.local.WallpaperItemEntity
import com.prismwall.app.data.repository.WallpaperRepository
import com.prismwall.app.domain.model.EvaluationContext
import com.prismwall.app.domain.model.RuleType
import com.prismwall.app.domain.model.ScreenPosture
import com.prismwall.app.domain.model.ScreenTarget
import com.prismwall.app.domain.model.allows
import com.prismwall.app.engine.StaticTarget
import com.prismwall.app.engine.StaticWallpaperApplier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Calendar

enum class ChangeReason {
    MANUAL,
    TIMER,
    UNLOCK,
    DOUBLE_TAP,
    VIDEO_LOOP_COMPLETE,
    RULE_SWITCH,
    WIDGET,
    QS_TILE,
    EXTERNAL_INTENT,
    ERROR_FALLBACK,
    INIT
}

data class ActiveWallpaperSnapshot(
    val item: WallpaperItemEntity?,
    val albumName: String?,
    val activeRuleId: Long,
    val activeRuleName: String?,
    val reason: ChangeReason,
    val revision: Long
) {
    companion object {
        val EMPTY = ActiveWallpaperSnapshot(
            item = null,
            albumName = null,
            activeRuleId = -1L,
            activeRuleName = null,
            reason = ChangeReason.INIT,
            revision = 0L
        )
    }
}

class RotationCoordinator(
    private val context: Context,
    private val repository: WallpaperRepository,
    private val scheduler: RotationScheduler,
    private val staticApplier: StaticWallpaperApplier
) {
    private val mutex = Mutex()
    private var revisionCounter = 0L
    private var lastTriggerUptimeMs = 0L

    @Volatile
    var currentPosture: ScreenPosture = ScreenPosture.COMPACT_COVER

    private val _coverWallpaper = MutableStateFlow(ActiveWallpaperSnapshot.EMPTY)
    val coverWallpaper: StateFlow<ActiveWallpaperSnapshot> = _coverWallpaper.asStateFlow()

    private val _mainWallpaper = MutableStateFlow(ActiveWallpaperSnapshot.EMPTY)
    val mainWallpaper: StateFlow<ActiveWallpaperSnapshot> = _mainWallpaper.asStateFlow()

    private val _activeWallpaper = MutableStateFlow(ActiveWallpaperSnapshot.EMPTY)
    val activeWallpaper: StateFlow<ActiveWallpaperSnapshot> = _activeWallpaper.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    fun snapshotFlowFor(posture: ScreenPosture): StateFlow<ActiveWallpaperSnapshot> = when (posture) {
        ScreenPosture.COMPACT_COVER -> coverWallpaper
        ScreenPosture.EXPANDED_MAIN -> mainWallpaper
    }

    fun onActivePostureChanged(posture: ScreenPosture) {
        currentPosture = posture
        val snap = snapshotFlowFor(posture).value
        if (snap.item != null) {
            _activeWallpaper.value = snap
        }
    }

    fun detectCurrentDisplayPosture(): ScreenPosture {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
        val mode = display?.mode
        val w: Int
        val h: Int
        if (mode != null && mode.physicalWidth > 0 && mode.physicalHeight > 0) {
            w = mode.physicalWidth
            h = mode.physicalHeight
        } else {
            val metrics = context.resources.displayMetrics
            w = metrics.widthPixels.coerceAtLeast(1)
            h = metrics.heightPixels.coerceAtLeast(1)
        }
        val aspect = minOf(w, h).toFloat() / maxOf(w, h).toFloat().coerceAtLeast(1f)
        return if (aspect >= 0.72f) {
            ScreenPosture.EXPANDED_MAIN
        } else {
            ScreenPosture.COMPACT_COVER
        }
    }

    suspend fun hydrateCurrentState(): ActiveWallpaperSnapshot = mutex.withLock {
        val settings = repository.settings.getSettings()
        val coverSnap = hydratePostureLocked(ScreenPosture.COMPACT_COVER)
        val mainSnap = hydratePostureLocked(ScreenPosture.EXPANDED_MAIN)
        val active = if (currentPosture == ScreenPosture.EXPANDED_MAIN) mainSnap else coverSnap
        _activeWallpaper.value = active
        scheduler.syncSchedules(settings)
        active
    }

    private suspend fun hydratePostureLocked(posture: ScreenPosture): ActiveWallpaperSnapshot {
        val settings = repository.settings.getSettings()
        val savedId = settings.itemIdFor(posture)
        val item = if (savedId > 0L) repository.itemDao.getById(savedId) else null
        if (item != null && !item.isMissing && item.screenTarget.allows(posture)) {
            val albumName = repository.albumDao.getById(item.albumId)?.name
            val activeRule = if (settings.activeRuleId > 0L) {
                repository.ruleDao.getEnabled().firstOrNull { it.id == settings.activeRuleId }
            } else null
            val snap = ActiveWallpaperSnapshot(
                item = item,
                albumName = albumName,
                activeRuleId = activeRule?.id ?: -1L,
                activeRuleName = activeRule?.name,
                reason = ChangeReason.INIT,
                revision = ++revisionCounter
            )
            publishPostureLocked(posture, snap)
            return snap
        }
        return selectAndCommitLocked(
            reason = ChangeReason.INIT,
            posture = posture,
            forceAlbumId = null,
            ignorePause = true,
            syncBothIfUniform = false
        )
    }

    suspend fun nextWallpaper(
        reason: ChangeReason,
        posture: ScreenPosture = detectCurrentDisplayPosture(),
        debounceMs: Long = 0L
    ): ActiveWallpaperSnapshot = mutex.withLock {
        currentPosture = posture
        if (debounceMs > 0L) {
            val now = SystemClock.uptimeMillis()
            if (now - lastTriggerUptimeMs < debounceMs) {
                return@withLock snapshotFlowFor(posture).value
            }
            lastTriggerUptimeMs = now
        }
        val settings = repository.settings.getSettings()
        val ignorePause = reason in setOf(
            ChangeReason.MANUAL,
            ChangeReason.WIDGET,
            ChangeReason.QS_TILE,
            ChangeReason.EXTERNAL_INTENT,
            ChangeReason.DOUBLE_TAP,
            ChangeReason.ERROR_FALLBACK
        )
        if (settings.isPaused && !ignorePause) {
            return@withLock snapshotFlowFor(posture).value
        }
        val syncBoth = !hasSplitScreenCustomizationLocked()
        selectAndCommitLocked(
            reason = reason,
            posture = posture,
            forceAlbumId = null,
            ignorePause = ignorePause,
            syncBothIfUniform = syncBoth
        )
    }

    suspend fun previousWallpaper(posture: ScreenPosture = detectCurrentDisplayPosture()): ActiveWallpaperSnapshot = mutex.withLock {
        val settings = repository.settings.getSettings()
        val currentId = settings.itemIdFor(posture)
        val history = repository.historyDao.getRecent(30)
        for (entry in history) {
            if (entry.itemId == currentId) continue
            val candidate = repository.itemDao.getById(entry.itemId) ?: continue
            if (!candidate.isMissing && candidate.screenTarget.allows(posture)) {
                val syncBoth = candidate.screenTarget == ScreenTarget.ALL && !hasSplitScreenCustomizationLocked()
                return@withLock commitSpecificItemLocked(
                    item = candidate,
                    reason = ChangeReason.MANUAL,
                    posture = posture,
                    activeRuleId = -1L,
                    activeRuleName = null,
                    applyToBothScreens = syncBoth
                )
            }
        }
        return@withLock snapshotFlowFor(posture).value
    }

    suspend fun setSpecificItem(
        itemId: Long,
        reason: ChangeReason = ChangeReason.MANUAL
    ): ActiveWallpaperSnapshot = mutex.withLock {
        val item = repository.itemDao.getById(itemId) ?: return@withLock _activeWallpaper.value
        val targetPosture = when (item.screenTarget) {
            ScreenTarget.COMPACT_COVER -> ScreenPosture.COMPACT_COVER
            ScreenTarget.EXPANDED_MAIN -> ScreenPosture.EXPANDED_MAIN
            ScreenTarget.ALL -> currentPosture
        }
        val applyBoth = item.screenTarget == ScreenTarget.ALL
        commitSpecificItemLocked(
            item = item,
            reason = reason,
            posture = targetPosture,
            activeRuleId = -1L,
            activeRuleName = null,
            applyToBothScreens = applyBoth
        )
    }

    /**
     * Refreshes an already-displayed item in place after editing its crop, trim, speed, or screenTarget.
     * If screenTarget was restricted away from one of the screens, automatically picks a valid
     * replacement for that screen so it never shows an excluded wallpaper.
     */
    suspend fun refreshItemInPlace(itemId: Long) = mutex.withLock {
        val updated = repository.itemDao.getById(itemId) ?: return@withLock
        val albumName = repository.albumDao.getById(updated.albumId)?.name

        for (posture in ScreenPosture.entries) {
            val flow = snapshotFlowFor(posture)
            val snap = flow.value
            if (snap.item?.id == itemId) {
                if (updated.screenTarget.allows(posture)) {
                    val refreshed = snap.copy(
                        item = updated,
                        albumName = albumName,
                        revision = ++revisionCounter
                    )
                    publishPostureLocked(posture, refreshed)
                    if (posture == currentPosture) {
                        _activeWallpaper.value = refreshed
                    }
                } else {
                    selectAndCommitLocked(
                        reason = ChangeReason.MANUAL,
                        posture = posture,
                        forceAlbumId = null,
                        ignorePause = true,
                        syncBothIfUniform = false
                    )
                }
            }
        }
    }

    suspend fun switchToAlbum(albumId: Long, reason: ChangeReason = ChangeReason.MANUAL): ActiveWallpaperSnapshot = mutex.withLock {
        val album = repository.albumDao.getById(albumId)
        repository.albumDao.setEnabled(albumId, true)
        val targetPosture = when (album?.screenTarget) {
            ScreenTarget.COMPACT_COVER -> ScreenPosture.COMPACT_COVER
            ScreenTarget.EXPANDED_MAIN -> ScreenPosture.EXPANDED_MAIN
            else -> currentPosture
        }
        val syncBoth = album?.screenTarget == ScreenTarget.ALL && !hasSplitScreenCustomizationLocked()
        selectAndCommitLocked(
            reason = reason,
            posture = targetPosture,
            forceAlbumId = albumId,
            ignorePause = true,
            syncBothIfUniform = syncBoth
        )
    }

    suspend fun switchToAlbumByName(name: String, reason: ChangeReason = ChangeReason.EXTERNAL_INTENT): ActiveWallpaperSnapshot? {
        val album = repository.albumDao.findByName(name.trim()) ?: return null
        return switchToAlbum(album.id, reason)
    }

    suspend fun switchToNextAlbum(reason: ChangeReason = ChangeReason.WIDGET): ActiveWallpaperSnapshot = mutex.withLock {
        val albums = repository.albumDao.getAll()
        if (albums.isEmpty()) return@withLock _activeWallpaper.value
        val settings = repository.settings.getSettings()
        val currentIdx = albums.indexOfFirst { it.id == settings.currentAlbumId }
        val nextAlbum = albums[(currentIdx + 1) % albums.size]
        selectAndCommitLocked(
            reason = reason,
            posture = currentPosture,
            forceAlbumId = nextAlbum.id,
            ignorePause = true,
            syncBothIfUniform = !hasSplitScreenCustomizationLocked()
        )
    }

    suspend fun togglePause(): Boolean = mutex.withLock {
        val current = repository.settings.getSettings()
        val newPaused = !current.isPaused
        repository.settings.update { it.copy(isPaused = newPaused) }
        scheduler.syncRotationSchedule(current.copy(isPaused = newPaused))
        newPaused
    }

    suspend fun checkIntervalAndRotateIfDue(
        posture: ScreenPosture = detectCurrentDisplayPosture()
    ): Boolean = mutex.withLock {
        currentPosture = posture
        val settings = repository.settings.getSettings()
        if (settings.isPaused) return@withLock false

        // 1. Check if a high-priority rule just became active for a different album
        val evalCtx = buildEvaluationContext(posture)
        val matchedRule = RuleEvaluator.findMatchingRule(repository.ruleDao.getEnabled(), evalCtx)
        val currentSnap = snapshotFlowFor(posture).value
        if (matchedRule != null && matchedRule.id != currentSnap.activeRuleId) {
            val targetItems = WallpaperSelector.filterForPosture(
                repository.itemDao.getAvailableByAlbum(matchedRule.targetAlbumId),
                posture
            )
            if (targetItems.isNotEmpty() && matchedRule.targetAlbumId != currentSnap.item?.albumId) {
                selectAndCommitLocked(
                    reason = ChangeReason.RULE_SWITCH,
                    posture = posture,
                    forceAlbumId = matchedRule.targetAlbumId,
                    ignorePause = false,
                    syncBothIfUniform = false,
                    matchedRuleId = matchedRule.id,
                    matchedRuleName = matchedRule.name
                )
                return@withLock true
            }
        }

        // 2. Check scheduled interval for this posture
        if (!settings.rotationEnabled) return@withLock false
        val lastChange = settings.lastChangeFor(posture)
        val elapsed = System.currentTimeMillis() - lastChange
        if (lastChange == 0L || elapsed >= settings.intervalMillis) {
            val syncBoth = !hasSplitScreenCustomizationLocked()
            selectAndCommitLocked(
                reason = ChangeReason.TIMER,
                posture = posture,
                forceAlbumId = null,
                ignorePause = false,
                syncBothIfUniform = syncBoth
            )
            return@withLock true
        }
        false
    }

    suspend fun reportUnplayableItem(itemId: Long, errorMessage: String) {
        repository.itemDao.markMissing(itemId, true)
        repository.settings.update { it.copy(lastError = errorMessage) }
    }

    private suspend fun hasSplitScreenCustomizationLocked(): Boolean {
        val albums = repository.albumDao.getEnabled()
        if (albums.any { it.screenTarget != ScreenTarget.ALL }) return true
        if (repository.ruleDao.getEnabled().any { it.type == RuleType.SCREEN_POSTURE }) return true
        if (albums.isNotEmpty()) {
            val items = repository.itemDao.getAvailableByAlbums(albums.map { it.id })
            if (items.any { it.screenTarget != ScreenTarget.ALL }) return true
        }
        return false
    }

    private suspend fun selectAndCommitLocked(
        reason: ChangeReason,
        posture: ScreenPosture,
        forceAlbumId: Long?,
        ignorePause: Boolean,
        syncBothIfUniform: Boolean,
        matchedRuleId: Long? = null,
        matchedRuleName: String? = null
    ): ActiveWallpaperSnapshot {
        val settings = repository.settings.getSettings()
        if (settings.isPaused && !ignorePause) {
            return snapshotFlowFor(posture).value
        }

        var ruleId = matchedRuleId ?: -1L
        var ruleName = matchedRuleName

        val candidates: List<WallpaperItemEntity> = when {
            forceAlbumId != null -> {
                val allInAlbum = repository.itemDao.getAvailableByAlbum(forceAlbumId)
                val filtered = WallpaperSelector.filterForPosture(allInAlbum, posture)
                if (filtered.isNotEmpty()) filtered else allInAlbum
            }
            else -> {
                val evalCtx = buildEvaluationContext(posture)
                val rule = RuleEvaluator.findMatchingRule(repository.ruleDao.getEnabled(), evalCtx)
                val ruleItems = if (rule != null) {
                    val raw = repository.itemDao.getAvailableByAlbum(rule.targetAlbumId)
                    val filtered = WallpaperSelector.filterForPosture(raw, posture)
                    if (filtered.isNotEmpty()) filtered else raw
                } else emptyList()

                if (rule != null && ruleItems.isNotEmpty()) {
                    ruleId = rule.id
                    ruleName = rule.name
                    ruleItems
                } else {
                    val enabledAlbums = repository.albumDao.getEnabled()
                    val matchingPostureAlbums = enabledAlbums.filter { it.screenTarget.allows(posture) }
                    val chosenAlbums = if (matchingPostureAlbums.isNotEmpty()) matchingPostureAlbums else enabledAlbums
                    if (chosenAlbums.isEmpty()) {
                        emptyList()
                    } else {
                        val rawItems = repository.itemDao.getAvailableByAlbums(chosenAlbums.map { it.id })
                        val postureItems = WallpaperSelector.filterForPosture(rawItems, posture)
                        if (postureItems.isNotEmpty()) postureItems else rawItems
                    }
                }
            }
        }

        val recentIds = repository.historyDao.getRecent(4).map { it.itemId }
        val selected = WallpaperSelector.selectNext(
            candidates = candidates,
            currentItemId = settings.itemIdFor(posture),
            randomOrder = settings.randomOrder,
            recentItemIds = recentIds
        )

        if (selected == null) {
            val emptySnap = ActiveWallpaperSnapshot(
                item = null,
                albumName = null,
                activeRuleId = ruleId,
                activeRuleName = ruleName,
                reason = reason,
                revision = ++revisionCounter
            )
            publishPostureLocked(posture, emptySnap)
            if (posture == currentPosture) _activeWallpaper.value = emptySnap
            return emptySnap
        }

        val applyBoth = syncBothIfUniform && selected.screenTarget == ScreenTarget.ALL
        return commitSpecificItemLocked(selected, reason, posture, ruleId, ruleName, applyBoth)
    }

    private suspend fun commitSpecificItemLocked(
        item: WallpaperItemEntity,
        reason: ChangeReason,
        posture: ScreenPosture,
        activeRuleId: Long,
        activeRuleName: String?,
        applyToBothScreens: Boolean
    ): ActiveWallpaperSnapshot {
        val now = System.currentTimeMillis()
        repository.itemDao.markShown(item.id, now)
        repository.historyDao.insert(
            PlaybackHistoryEntity(itemId = item.id, albumId = item.albumId, shownAt = now)
        )
        repository.historyDao.trimHistory()

        repository.settings.update { s ->
            s.copy(
                currentItemId = item.id,
                currentAlbumId = item.albumId,
                lastChangeTimestamp = now,
                activeRuleId = activeRuleId,
                coverCurrentItemId = if (applyToBothScreens || posture == ScreenPosture.COMPACT_COVER) item.id else s.coverCurrentItemId,
                coverLastChangeTimestamp = if (applyToBothScreens || posture == ScreenPosture.COMPACT_COVER) now else s.coverLastChangeTimestamp,
                mainCurrentItemId = if (applyToBothScreens || posture == ScreenPosture.EXPANDED_MAIN) item.id else s.mainCurrentItemId,
                mainLastChangeTimestamp = if (applyToBothScreens || posture == ScreenPosture.EXPANDED_MAIN) now else s.mainLastChangeTimestamp,
                lastError = null
            )
        }

        val updatedSettings = repository.settings.getSettings()
        scheduler.syncRotationSchedule(updatedSettings)

        val albumName = repository.albumDao.getById(item.albumId)?.name
        val snapshot = ActiveWallpaperSnapshot(
            item = item.copy(lastShownAt = now, playCount = item.playCount + 1),
            albumName = albumName,
            activeRuleId = activeRuleId,
            activeRuleName = activeRuleName,
            reason = reason,
            revision = ++revisionCounter
        )

        if (applyToBothScreens) {
            _coverWallpaper.value = snapshot
            _mainWallpaper.value = snapshot
            _activeWallpaper.value = snapshot
        } else {
            publishPostureLocked(posture, snapshot)
            if (posture == currentPosture || _activeWallpaper.value.item == null) {
                _activeWallpaper.value = snapshot
            }
        }

        if (updatedSettings.syncLockscreenStatic && reason != ChangeReason.INIT) {
            runCatching {
                staticApplier.applyStatic(Uri.parse(item.uri), item.mediaType, StaticTarget.LOCK)
            }
        }

        return snapshot
    }

    private fun publishPostureLocked(posture: ScreenPosture, snapshot: ActiveWallpaperSnapshot) {
        when (posture) {
            ScreenPosture.COMPACT_COVER -> _coverWallpaper.value = snapshot
            ScreenPosture.EXPANDED_MAIN -> _mainWallpaper.value = snapshot
        }
    }

    private suspend fun buildEvaluationContext(posture: ScreenPosture): EvaluationContext = withContext(Dispatchers.IO) {
        val cal = Calendar.getInstance()
        val dayBit = RuleEvaluator.calendarDayToBit(cal.get(Calendar.DAY_OF_WEEK))
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val uiNightMode = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val location = getBestLastKnownLocation()
        EvaluationContext(
            nowMillis = cal.timeInMillis,
            dayOfWeekBit = dayBit,
            minuteOfDay = minuteOfDay,
            latitude = location?.latitude,
            longitude = location?.longitude,
            posture = posture,
            isDarkMode = uiNightMode
        )
    }

    @Suppress("MissingPermission")
    fun getBestLastKnownLocation(): Location? {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = runCatching { lm.getProviders(true) }.getOrNull().orEmpty()
        var best: Location? = null
        for (p in providers) {
            val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
            if (best == null || loc.time > best.time) {
                best = loc
            }
        }
        return best
    }
}
