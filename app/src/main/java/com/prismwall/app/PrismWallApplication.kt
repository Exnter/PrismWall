package com.prismwall.app

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import com.prismwall.app.ui.components.PrismImageLoader
import com.prismwall.app.data.local.PrismWallDatabase
import com.prismwall.app.data.media.FolderScanner
import com.prismwall.app.data.media.MediaBitmapLoader
import com.prismwall.app.data.media.MediaInspector
import com.prismwall.app.data.prefs.SettingsRepository
import com.prismwall.app.data.repository.WallpaperRepository
import com.prismwall.app.domain.engine.RotationCoordinator
import com.prismwall.app.domain.engine.RotationScheduler
import com.prismwall.app.engine.StaticWallpaperApplier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: PrismWallDatabase = PrismWallDatabase.getInstance(appContext)
    val settingsRepository: SettingsRepository = SettingsRepository(appContext)
    val mediaInspector: MediaInspector = MediaInspector(appContext)
    val bitmapLoader: MediaBitmapLoader = MediaBitmapLoader(appContext)
    val folderScanner: FolderScanner = FolderScanner(
        context = appContext,
        inspector = mediaInspector,
        itemDao = database.wallpaperItemDao(),
        folderDao = database.watchedFolderDao()
    )
    val repository: WallpaperRepository = WallpaperRepository(
        context = appContext,
        database = database,
        settings = settingsRepository,
        inspector = mediaInspector,
        folderScanner = folderScanner
    )
    val rotationScheduler: RotationScheduler = RotationScheduler(appContext)
    val staticApplier: StaticWallpaperApplier = StaticWallpaperApplier(appContext, bitmapLoader)
    val rotationCoordinator: RotationCoordinator = RotationCoordinator(
        context = appContext,
        repository = repository,
        scheduler = rotationScheduler,
        staticApplier = staticApplier
    )
}

class PrismWallApplication : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        appScope.launch {
            container.repository.ensureDefaultAlbum(getString(R.string.default_album_name))
            container.rotationCoordinator.hydrateCurrentState()
        }
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            // Release UI thumbnail cache as soon as MainActivity is backgrounded so the
            // live WallpaperService keeps a minimal RAM footprint and avoids LMKD kills.
            PrismImageLoader.clearMemoryCache()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        PrismImageLoader.clearMemoryCache()
    }
}
