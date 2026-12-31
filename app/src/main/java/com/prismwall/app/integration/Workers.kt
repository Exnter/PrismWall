package com.prismwall.app.integration

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.prismwall.app.PrismWallApplication

class RotationCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? PrismWallApplication ?: return Result.success()
        runCatching {
            app.container.rotationCoordinator.checkIntervalAndRotateIfDue()
            val settings = app.container.repository.settings.getSettings()
            app.container.rotationScheduler.syncRotationSchedule(settings)
            PrismWallWidgetProvider.refreshAllWidgets(applicationContext)
        }
        return Result.success()
    }
}

class FolderRescanWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? PrismWallApplication ?: return Result.success()
        runCatching {
            app.container.repository.scanAllFolders()
        }
        return Result.success()
    }
}
