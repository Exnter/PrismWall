package com.prismwall.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.prismwall.app.domain.model.AppSettings
import com.prismwall.app.domain.model.IntervalUnit
import com.prismwall.app.domain.model.ScaleMode
import com.prismwall.app.domain.model.VideoLoopMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.prismWallDataStore: DataStore<Preferences> by preferencesDataStore(name = "prismwall_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val ROTATION_ENABLED = booleanPreferencesKey("rotation_enabled")
        val IS_PAUSED = booleanPreferencesKey("is_paused")
        val INTERVAL_VALUE = intPreferencesKey("interval_value")
        val INTERVAL_UNIT = stringPreferencesKey("interval_unit")
        val CHANGE_ON_UNLOCK = booleanPreferencesKey("change_on_unlock")
        val CHANGE_ON_DOUBLE_TAP = booleanPreferencesKey("change_on_double_tap")
        val RANDOM_ORDER = booleanPreferencesKey("random_order")
        val SYNC_LOCKSCREEN_STATIC = booleanPreferencesKey("sync_lockscreen_static")

        val SCALE_MODE = stringPreferencesKey("scale_mode")
        val PARALLAX_ENABLED = booleanPreferencesKey("parallax_enabled")
        val FORCE_PORTRAIT = booleanPreferencesKey("force_portrait")
        val TRANSITION_DURATION_MS = intPreferencesKey("transition_duration_ms")
        val DARKEN_AMOUNT = floatPreferencesKey("darken_amount")
        val BRIGHTNESS = floatPreferencesKey("brightness")
        val SATURATION = floatPreferencesKey("saturation")
        val HUE_DEGREES = floatPreferencesKey("hue_degrees")
        val BLUR_AMOUNT = floatPreferencesKey("blur_amount")

        val VIDEO_MUTED = booleanPreferencesKey("video_muted")
        val VIDEO_VOLUME = floatPreferencesKey("video_volume")
        val VIDEO_SPEED = floatPreferencesKey("video_speed")
        val VIDEO_LOOP_MODE = stringPreferencesKey("video_loop_mode")
        val VIDEO_LOOP_COUNT = intPreferencesKey("video_loop_count")
        val PAUSE_VIDEO_POWER_SAVER = booleanPreferencesKey("pause_video_power_saver")
        val COMPUTE_VIDEO_MONET = booleanPreferencesKey("compute_video_monet")

        val AUTO_RESCAN_ENABLED = booleanPreferencesKey("auto_rescan_enabled")
        val AUTO_RESCAN_HOURS = intPreferencesKey("auto_rescan_hours")

        val CURRENT_ITEM_ID = longPreferencesKey("current_item_id")
        val CURRENT_ALBUM_ID = longPreferencesKey("current_album_id")
        val LAST_CHANGE_TS = longPreferencesKey("last_change_ts")
        val ACTIVE_RULE_ID = longPreferencesKey("active_rule_id")
        val COVER_CURRENT_ITEM_ID = longPreferencesKey("cover_current_item_id")
        val COVER_LAST_CHANGE_TS = longPreferencesKey("cover_last_change_ts")
        val MAIN_CURRENT_ITEM_ID = longPreferencesKey("main_current_item_id")
        val MAIN_LAST_CHANGE_TS = longPreferencesKey("main_last_change_ts")
        val LAST_ERROR = stringPreferencesKey("last_error")
    }

    val settingsFlow: Flow<AppSettings> = context.prismWallDataStore.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { prefs -> prefs.toAppSettings() }

    suspend fun getSettings(): AppSettings = settingsFlow.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.prismWallDataStore.edit { prefs ->
            val updated = transform(prefs.toAppSettings())
            prefs.applyAppSettings(updated)
        }
    }

    private fun Preferences.toAppSettings(): AppSettings = AppSettings(
        rotationEnabled = this[Keys.ROTATION_ENABLED] ?: true,
        isPaused = this[Keys.IS_PAUSED] ?: false,
        intervalValue = (this[Keys.INTERVAL_VALUE] ?: 30).coerceAtLeast(1),
        intervalUnit = this[Keys.INTERVAL_UNIT]?.let { runCatching { IntervalUnit.valueOf(it) }.getOrNull() }
            ?: IntervalUnit.MINUTES,
        changeOnUnlock = this[Keys.CHANGE_ON_UNLOCK] ?: false,
        changeOnDoubleTap = this[Keys.CHANGE_ON_DOUBLE_TAP] ?: true,
        randomOrder = this[Keys.RANDOM_ORDER] ?: true,
        syncLockscreenStatic = this[Keys.SYNC_LOCKSCREEN_STATIC] ?: false,
        scaleMode = this[Keys.SCALE_MODE]?.let { runCatching { ScaleMode.valueOf(it) }.getOrNull() }
            ?: ScaleMode.FILL,
        parallaxEnabled = this[Keys.PARALLAX_ENABLED] ?: true,
        forcePortrait = this[Keys.FORCE_PORTRAIT] ?: false,
        transitionDurationMs = (this[Keys.TRANSITION_DURATION_MS] ?: 450).coerceIn(0, 2000),
        darkenAmount = (this[Keys.DARKEN_AMOUNT] ?: 0.0f).coerceIn(0f, 0.85f),
        brightness = (this[Keys.BRIGHTNESS] ?: 0.0f).coerceIn(-0.5f, 0.5f),
        saturation = (this[Keys.SATURATION] ?: 1.0f).coerceIn(0f, 2f),
        hueDegrees = (this[Keys.HUE_DEGREES] ?: 0.0f).coerceIn(-180f, 180f),
        blurAmount = (this[Keys.BLUR_AMOUNT] ?: 0.0f).coerceIn(0f, 1f),
        videoMuted = this[Keys.VIDEO_MUTED] ?: true,
        videoVolume = (this[Keys.VIDEO_VOLUME] ?: 0.0f).coerceIn(0f, 1f),
        videoSpeed = (this[Keys.VIDEO_SPEED] ?: 1.0f).coerceIn(0.25f, 2.0f),
        videoLoopMode = this[Keys.VIDEO_LOOP_MODE]?.let { runCatching { VideoLoopMode.valueOf(it) }.getOrNull() }
            ?: VideoLoopMode.INFINITE,
        videoLoopCountBeforeAdvance = (this[Keys.VIDEO_LOOP_COUNT] ?: 2).coerceIn(1, 20),
        pauseVideoOnPowerSaver = this[Keys.PAUSE_VIDEO_POWER_SAVER] ?: true,
        computeDynamicColorsForVideo = this[Keys.COMPUTE_VIDEO_MONET] ?: true,
        autoRescanEnabled = this[Keys.AUTO_RESCAN_ENABLED] ?: true,
        autoRescanIntervalHours = (this[Keys.AUTO_RESCAN_HOURS] ?: 6).coerceIn(1, 168),
        currentItemId = this[Keys.CURRENT_ITEM_ID] ?: -1L,
        currentAlbumId = this[Keys.CURRENT_ALBUM_ID] ?: -1L,
        lastChangeTimestamp = this[Keys.LAST_CHANGE_TS] ?: 0L,
        activeRuleId = this[Keys.ACTIVE_RULE_ID] ?: -1L,
        coverCurrentItemId = this[Keys.COVER_CURRENT_ITEM_ID] ?: -1L,
        coverLastChangeTimestamp = this[Keys.COVER_LAST_CHANGE_TS] ?: 0L,
        mainCurrentItemId = this[Keys.MAIN_CURRENT_ITEM_ID] ?: -1L,
        mainLastChangeTimestamp = this[Keys.MAIN_LAST_CHANGE_TS] ?: 0L,
        lastError = this[Keys.LAST_ERROR]
    )

    private fun MutablePreferences.applyAppSettings(s: AppSettings) {
        this[Keys.ROTATION_ENABLED] = s.rotationEnabled
        this[Keys.IS_PAUSED] = s.isPaused
        this[Keys.INTERVAL_VALUE] = s.intervalValue.coerceAtLeast(1)
        this[Keys.INTERVAL_UNIT] = s.intervalUnit.name
        this[Keys.CHANGE_ON_UNLOCK] = s.changeOnUnlock
        this[Keys.CHANGE_ON_DOUBLE_TAP] = s.changeOnDoubleTap
        this[Keys.RANDOM_ORDER] = s.randomOrder
        this[Keys.SYNC_LOCKSCREEN_STATIC] = s.syncLockscreenStatic
        this[Keys.SCALE_MODE] = s.scaleMode.name
        this[Keys.PARALLAX_ENABLED] = s.parallaxEnabled
        this[Keys.FORCE_PORTRAIT] = s.forcePortrait
        this[Keys.TRANSITION_DURATION_MS] = s.transitionDurationMs.coerceIn(0, 2000)
        this[Keys.DARKEN_AMOUNT] = s.darkenAmount.coerceIn(0f, 0.85f)
        this[Keys.BRIGHTNESS] = s.brightness.coerceIn(-0.5f, 0.5f)
        this[Keys.SATURATION] = s.saturation.coerceIn(0f, 2f)
        this[Keys.HUE_DEGREES] = s.hueDegrees.coerceIn(-180f, 180f)
        this[Keys.BLUR_AMOUNT] = s.blurAmount.coerceIn(0f, 1f)
        this[Keys.VIDEO_MUTED] = s.videoMuted
        this[Keys.VIDEO_VOLUME] = s.videoVolume.coerceIn(0f, 1f)
        this[Keys.VIDEO_SPEED] = s.videoSpeed.coerceIn(0.25f, 2.0f)
        this[Keys.VIDEO_LOOP_MODE] = s.videoLoopMode.name
        this[Keys.VIDEO_LOOP_COUNT] = s.videoLoopCountBeforeAdvance.coerceIn(1, 20)
        this[Keys.PAUSE_VIDEO_POWER_SAVER] = s.pauseVideoOnPowerSaver
        this[Keys.COMPUTE_VIDEO_MONET] = s.computeDynamicColorsForVideo
        this[Keys.AUTO_RESCAN_ENABLED] = s.autoRescanEnabled
        this[Keys.AUTO_RESCAN_HOURS] = s.autoRescanIntervalHours.coerceIn(1, 168)
        this[Keys.CURRENT_ITEM_ID] = s.currentItemId
        this[Keys.CURRENT_ALBUM_ID] = s.currentAlbumId
        this[Keys.LAST_CHANGE_TS] = s.lastChangeTimestamp
        this[Keys.ACTIVE_RULE_ID] = s.activeRuleId
        this[Keys.COVER_CURRENT_ITEM_ID] = s.coverCurrentItemId
        this[Keys.COVER_LAST_CHANGE_TS] = s.coverLastChangeTimestamp
        this[Keys.MAIN_CURRENT_ITEM_ID] = s.mainCurrentItemId
        this[Keys.MAIN_LAST_CHANGE_TS] = s.mainLastChangeTimestamp
        if (s.lastError != null) {
            this[Keys.LAST_ERROR] = s.lastError
        } else {
            this.remove(Keys.LAST_ERROR)
        }
    }
}
