package com.prismwall.app.domain.engine

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.prismwall.app.domain.model.AppSettings
import com.prismwall.app.integration.FolderRescanWorker
import com.prismwall.app.integration.RotationCheckWorker
import com.prismwall.app.integration.WallpaperActionReceiver
import java.util.concurrent.TimeUnit

/**
 * Battery-friendly scheduler using Doze-respecting WorkManager jobs paired with
 * on-visibility / unlock catch-up inside [com.prismwall.app.engine.PrismWallpaperService].
 * Deliberately avoids AlarmManager wakeups during Doze so idle battery drain stays near zero.
 */
class RotationScheduler(private val context: Context) {

    fun syncSchedules(settings: AppSettings) {
        syncRotationSchedule(settings)
        syncFolderRescanSchedule(settings)
    }

    fun syncRotationSchedule(settings: AppSettings) {
        cancelLegacyAlarm()
        val workManager = WorkManager.getInstance(context)

        if (!settings.rotationEnabled || settings.isPaused) {
            workManager.cancelUniqueWork(WORK_ROTATION_NEXT)
            return
        }

        val intervalMs = settings.intervalMillis.coerceAtLeast(60_000L)
        val now = System.currentTimeMillis()
        val last = settings.lastChangeTimestamp
        val nextTriggerAt = if (last > 0L) {
            (last + intervalMs).coerceAtLeast(now + 60_000L)
        } else {
            now + intervalMs
        }
        val delayMs = (nextTriggerAt - now).coerceAtLeast(60_000L)

        // Doze-friendly WorkManager backup (survives reboot & process death without waking idle CPU)
        val request = OneTimeWorkRequestBuilder<RotationCheckWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .build()
        workManager.enqueueUniqueWork(
            WORK_ROTATION_NEXT,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun syncFolderRescanSchedule(settings: AppSettings) {
        val workManager = WorkManager.getInstance(context)
        if (!settings.autoRescanEnabled) {
            workManager.cancelUniqueWork(WORK_FOLDER_RESCAN)
            return
        }
        val hours = settings.autoRescanIntervalHours.coerceIn(1, 168).toLong()
        val request = PeriodicWorkRequestBuilder<FolderRescanWorker>(hours, TimeUnit.HOURS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiresBatteryNotLow(true)
                    .build()
            )
            .build()
        workManager.enqueueUniquePeriodicWork(
            WORK_FOLDER_RESCAN,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    private fun cancelLegacyAlarm() {
        runCatching {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, WallpaperActionReceiver::class.java).apply {
                action = WallpaperActionReceiver.ACTION_TIMER_TICK
            }
            val pi = PendingIntent.getBroadcast(
                context,
                4101,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) {
                am.cancel(pi)
                pi.cancel()
            }
        }
    }

    companion object {
        const val WORK_ROTATION_NEXT = "prismwall_rotation_next"
        const val WORK_FOLDER_RESCAN = "prismwall_folder_rescan"
    }
}
