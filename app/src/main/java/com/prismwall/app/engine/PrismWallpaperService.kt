package com.prismwall.app.engine

import android.app.WallpaperColors
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.prismwall.app.PrismWallApplication
import com.prismwall.app.data.local.WallpaperItemEntity
import com.prismwall.app.domain.engine.ChangeReason
import com.prismwall.app.domain.model.AppSettings
import com.prismwall.app.domain.model.MediaType
import com.prismwall.app.domain.model.ScreenPosture
import com.prismwall.app.domain.model.VideoLoopMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicInteger

class PrismWallpaperService : WallpaperService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val engineIdSeq = AtomicInteger(0)
    private val activeEngines = CopyOnWriteArraySet<PrismEngine>()
    private var receiverRegistered = false

    private val systemEventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_USER_PRESENT -> {
                    val container = (application as PrismWallApplication).container
                    serviceScope.launch {
                        val settings = container.repository.settings.getSettings()
                        if (settings.changeOnUnlock && !settings.isPaused) {
                            container.rotationCoordinator.nextWallpaper(
                                reason = ChangeReason.UNLOCK,
                                debounceMs = 1500L
                            )
                        } else {
                            container.rotationCoordinator.checkIntervalAndRotateIfDue()
                        }
                    }
                }
                Intent.ACTION_SCREEN_OFF -> {
                    activeEngines.forEach { it.onScreenOff() }
                }
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                    activeEngines.forEach { it.onPowerSaveModeChanged() }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(systemEventReceiver, filter, RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(systemEventReceiver, filter)
        }
        receiverRegistered = true
        val container = (application as PrismWallApplication).container
        serviceScope.launch {
            container.rotationCoordinator.hydrateCurrentState()
        }
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE) {
            // Immediately release paused hardware video decoders on hidden engines under RAM pressure
            activeEngines.forEach { it.trimIdleResources() }
        }
    }

    override fun onDestroy() {
        if (receiverRegistered) {
            runCatching { unregisterReceiver(systemEventReceiver) }
            receiverRegistered = false
        }
        activeEngines.clear()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onCreateEngine(): Engine = PrismEngine(engineIdSeq.incrementAndGet())

    @OptIn(UnstableApi::class)
    inner class PrismEngine(private val engineId: Int) : Engine() {

        private val tag = "PrismEngine-$engineId"
        private val container by lazy { (application as PrismWallApplication).container }
        private val mainHandler = Handler(Looper.getMainLooper())
        private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        private var renderer: WallpaperGlRenderer? = null
        private var videoSurface: Surface? = null
        private var exoPlayer: ExoPlayer? = null
        private var trackSelector: DefaultTrackSelector? = null

        private var currentItem: WallpaperItemEntity? = null
        private var currentSettings: AppSettings = AppSettings()
        private var lastRenderedRevision: Long = -1L
        private var computedColors: WallpaperColors? = null

        private var consecutiveErrors = 0
        private var completedVideoLoops = 0
        private var isSurfaceReady = false
        private var isVisibleNow = false

        // Power-saving state: defer media decode while hidden & release idle hardware codec after 30s
        private var pendingBindOnVisible = false
        private var pendingBindAnimate = false
        private var videoDecoderReleasedWhileIdle = false
        private var lastVideoPositionMs = 0L

        // Active animated GIF/WebP state so it pauses cleanly with 0 CPU wakeups while hidden
        private var activeAnimatedDrawable: AnimatedImageDrawable? = null
        private var activeAnimatedBitmap: Bitmap? = null

        private var mediaLoadJob: Job? = null
        private var animatedJob: Job? = null
        private var timerWatchJob: Job? = null
        private var idleReleaseJob: Job? = null

        private var surfaceWidth = 1080
        private var surfaceHeight = 2340
        private val enginePostureFlow = MutableStateFlow(ScreenPosture.COMPACT_COVER)

        private val gestureDetector = GestureDetector(
            this@PrismWallpaperService,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDoubleTap(e: MotionEvent): Boolean {
                    if (!isPreview && currentSettings.changeOnDoubleTap) {
                        engineScope.launch {
                            container.rotationCoordinator.nextWallpaper(
                                reason = ChangeReason.DOUBLE_TAP,
                                posture = detectPosture(),
                                debounceMs = 600L
                            )
                        }
                        return true
                    }
                    return false
                }
            }
        )

        private val playerListener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    renderer?.onVideoSizeChanged(videoSize.width, videoSize.height)
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION && !isPreview) {
                    completedVideoLoops++
                    val s = currentSettings
                    if (s.videoLoopMode == VideoLoopMode.ADVANCE_AFTER_LOOPS &&
                        !s.isPaused &&
                        completedVideoLoops >= s.videoLoopCountBeforeAdvance
                    ) {
                        completedVideoLoops = 0
                        engineScope.launch {
                            container.rotationCoordinator.nextWallpaper(
                                reason = ChangeReason.VIDEO_LOOP_COMPLETE,
                                posture = detectPosture(),
                                debounceMs = 1000L
                            )
                        }
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    consecutiveErrors = 0
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.e(tag, "ExoPlayer error for ${currentItem?.displayName}: ${error.errorCodeName}", error)
                handleMediaFailure("Video playback error: ${error.errorCodeName}")
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            activeEngines.add(this)
            setTouchEventsEnabled(true)
            setOffsetNotificationsEnabled(true)

            renderer = WallpaperGlRenderer(
                engineTag = engineId.toString(),
                onVideoSurfaceReady = { surf ->
                    mainHandler.post {
                        videoSurface = surf
                        exoPlayer?.setVideoSurface(surf)
                    }
                },
                onVideoSurfaceReleased = {
                    mainHandler.post {
                        exoPlayer?.clearVideoSurface()
                        videoSurface = null
                    }
                }
            )

            observeState()
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            isSurfaceReady = true
            val frame = holder.surfaceFrame
            if (frame != null && frame.width() > 0 && frame.height() > 0) {
                surfaceWidth = frame.width()
                surfaceHeight = frame.height()
                val posture = detectPosture()
                enginePostureFlow.value = posture
                container.rotationCoordinator.onActivePostureChanged(posture)
            }
            renderer?.onSurfaceCreated(holder)
            currentItem?.let {
                renderer?.updateSettings(currentSettings, it.scaleModeOverride, it.cropFor(enginePostureFlow.value))
                if (isVisibleNow || isPreview) {
                    pendingBindOnVisible = false
                    bindItem(it, animate = false)
                } else {
                    pendingBindOnVisible = true
                    pendingBindAnimate = false
                }
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            val oldPosture = detectPosture()
            surfaceWidth = width.coerceAtLeast(1)
            surfaceHeight = height.coerceAtLeast(1)
            val newPosture = detectPosture()
            enginePostureFlow.value = newPosture
            container.rotationCoordinator.onActivePostureChanged(newPosture)

            // Instantly swap crop rect on fold/unfold without restarting video playback!
            renderer?.updateSettings(currentSettings, currentItem?.scaleModeOverride, currentItem?.cropFor(newPosture))
            renderer?.onSurfaceChanged(holder, surfaceWidth, surfaceHeight)

            if (!isPreview && isVisibleNow && oldPosture != newPosture) {
                engineScope.launch {
                    container.rotationCoordinator.checkIntervalAndRotateIfDue(newPosture)
                }
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            isSurfaceReady = false
            pausePlaybackAndScheduleIdleRelease(immediateRelease = true)
            renderer?.onSurfaceDestroyed()
            super.onSurfaceDestroyed(holder)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            isVisibleNow = visible
            renderer?.setVisible(visible)
            if (visible) {
                idleReleaseJob?.cancel()
                val posture = detectPosture()
                enginePostureFlow.value = posture
                container.rotationCoordinator.onActivePostureChanged(posture)
                renderer?.updateSettings(currentSettings, currentItem?.scaleModeOverride, currentItem?.cropFor(posture))

                if (pendingBindOnVisible && isSurfaceReady) {
                    pendingBindOnVisible = false
                    val item = currentItem
                    if (item != null) {
                        bindItem(item, animate = pendingBindAnimate)
                    } else {
                        stopActiveMedia()
                        renderer?.clearToFallback()
                    }
                } else {
                    resumePlaybackIfNeeded()
                }

                startVisibilityTimerWatch()
                if (!isPreview) {
                    engineScope.launch {
                        container.rotationCoordinator.checkIntervalAndRotateIfDue(posture)
                    }
                }
            } else {
                stopVisibilityTimerWatch()
                pausePlaybackAndScheduleIdleRelease(immediateRelease = false)
            }
        }

        override fun onOffsetsChanged(
            xOffset: Float,
            yOffset: Float,
            xOffsetStep: Float,
            yOffsetStep: Float,
            xPixelOffset: Int,
            yPixelOffset: Int
        ) {
            super.onOffsetsChanged(xOffset, yOffset, xOffsetStep, yOffsetStep, xPixelOffset, yPixelOffset)
            renderer?.setParallaxOffset(xOffset)
        }

        override fun onTouchEvent(event: MotionEvent) {
            gestureDetector.onTouchEvent(event)
            super.onTouchEvent(event)
        }

        override fun onComputeColors(): WallpaperColors? = computedColors

        fun onScreenOff() {
            mainHandler.post {
                stopVisibilityTimerWatch()
                pausePlaybackAndScheduleIdleRelease(immediateRelease = false)
            }
        }

        fun onPowerSaveModeChanged() {
            mainHandler.post {
                if (shouldFreezeMotion()) {
                    pauseAnimatedLoop()
                    exoPlayer?.pause()
                } else if (isVisibleNow) {
                    resumePlaybackIfNeeded()
                }
            }
        }

        fun trimIdleResources() {
            mainHandler.post {
                if (!isVisibleNow) {
                    releaseIdleVideoDecoder()
                }
            }
        }

        override fun onDestroy() {
            activeEngines.remove(this)
            stopVisibilityTimerWatch()
            idleReleaseJob?.cancel()
            mediaLoadJob?.cancel()
            clearAnimatedResources()
            releaseExoPlayer()
            renderer?.release()
            renderer = null
            engineScope.cancel()
            super.onDestroy()
        }

        @kotlin.OptIn(ExperimentalCoroutinesApi::class)
        private fun observeState() {
            engineScope.launch {
                container.repository.settingsFlow.collectLatest { settings ->
                    currentSettings = settings
                    renderer?.updateSettings(
                        settings,
                        currentItem?.scaleModeOverride,
                        currentItem?.cropFor(enginePostureFlow.value)
                    )
                    applyVideoSettingsToPlayer()
                    if (isVisibleNow) {
                        startVisibilityTimerWatch()
                    }
                }
            }

            engineScope.launch {
                enginePostureFlow
                    .flatMapLatest { posture -> container.rotationCoordinator.snapshotFlowFor(posture) }
                    .collectLatest { snap ->
                        val item = snap.item
                        val posture = enginePostureFlow.value
                        val sameItemJustRefreshed = item != null && item.id == currentItem?.id && snap.revision != lastRenderedRevision
                        val itemChanged = item?.id != currentItem?.id
                        val previousItem = currentItem
                        currentItem = item
                        renderer?.updateSettings(currentSettings, item?.scaleModeOverride, item?.cropFor(posture))

                        if (isSurfaceReady && (itemChanged || lastRenderedRevision < 0L)) {
                            val animate = lastRenderedRevision >= 0L && snap.reason != ChangeReason.INIT
                            lastRenderedRevision = snap.revision
                            lastVideoPositionMs = 0L
                            if (isVisibleNow || isPreview) {
                                pendingBindOnVisible = false
                                if (item != null) {
                                    bindItem(item, animate = animate)
                                } else {
                                    stopActiveMedia()
                                    renderer?.clearToFallback()
                                }
                            } else {
                                // Zero CPU/GPU/codec work while screen is off or in another app!
                                stopActiveMedia()
                                pendingBindOnVisible = true
                                pendingBindAnimate = false
                            }
                        } else if (isSurfaceReady && sameItemJustRefreshed) {
                            lastRenderedRevision = snap.revision
                            if (item.mediaType == MediaType.VIDEO &&
                                (item.trimStartMs != previousItem?.trimStartMs || item.trimEndMs != previousItem?.trimEndMs)
                            ) {
                                if (isVisibleNow || isPreview) {
                                    bindItem(item, animate = false)
                                } else {
                                    pendingBindOnVisible = true
                                    pendingBindAnimate = false
                                }
                            } else {
                                applyVideoSettingsToPlayer()
                            }
                        }
                    }
            }
        }

        private fun bindItem(item: WallpaperItemEntity, animate: Boolean) {
            idleReleaseJob?.cancel()
            mediaLoadJob?.cancel()
            clearAnimatedResources()
            completedVideoLoops = 0
            videoDecoderReleasedWhileIdle = false

            val uri = runCatching { Uri.parse(item.uri) }.getOrNull()
            if (uri == null) {
                handleMediaFailure("Invalid URI")
                return
            }

            when (item.mediaType) {
                MediaType.VIDEO -> bindVideo(item, uri, animate, seekPositionMs = 0L)
                MediaType.ANIMATED_IMAGE -> bindAnimatedImage(item, uri, animate)
                MediaType.IMAGE -> bindStaticImage(item, uri, animate)
            }
        }

        private fun bindStaticImage(item: WallpaperItemEntity, uri: Uri, animate: Boolean) {
            releaseExoPlayer()
            mediaLoadJob = engineScope.launch {
                val maxDim = maxOf(surfaceWidth, surfaceHeight).coerceIn(1080, 2560)
                val bitmap = container.bitmapLoader.loadSampledBitmap(uri, MediaType.IMAGE, maxDim)
                if (bitmap == null) {
                    handleMediaFailure("Could not decode image: ${item.displayName}")
                    return@launch
                }
                consecutiveErrors = 0
                updateMonetColorsFromBitmap(bitmap)
                renderer?.setImageBitmap(bitmap, animateTransition = animate, recycleAfterUpload = true)
            }
        }

        private fun bindAnimatedImage(item: WallpaperItemEntity, uri: Uri, animate: Boolean) {
            releaseExoPlayer()
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                bindStaticImage(item, uri, animate)
                return
            }
            mediaLoadJob = engineScope.launch {
                val drawable = withContext(Dispatchers.IO) {
                    runCatching {
                        val source = ImageDecoder.createSource(contentResolver, uri)
                        ImageDecoder.decodeDrawable(source) { decoder, info, _ ->
                            val maxDim = 1440
                            val longest = maxOf(info.size.width, info.size.height)
                            if (longest > maxDim) {
                                val ratio = maxDim.toFloat() / longest.toFloat()
                                decoder.setTargetSize(
                                    (info.size.width * ratio).toInt().coerceAtLeast(1),
                                    (info.size.height * ratio).toInt().coerceAtLeast(1)
                                )
                            }
                        }
                    }.getOrNull()
                }

                if (drawable is AnimatedImageDrawable) {
                    consecutiveErrors = 0
                    val w = drawable.intrinsicWidth.coerceIn(1, 1440)
                    val h = drawable.intrinsicHeight.coerceIn(1, 1440)
                    drawable.setBounds(0, 0, w, h)
                    drawable.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE

                    val frameBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(frameBmp)
                    drawable.draw(canvas)
                    updateMonetColorsFromBitmap(frameBmp)
                    renderer?.setImageBitmap(
                        frameBmp.copy(Bitmap.Config.ARGB_8888, false),
                        animateTransition = animate,
                        recycleAfterUpload = true
                    )

                    activeAnimatedDrawable = drawable
                    activeAnimatedBitmap = frameBmp
                    if (isVisibleNow && !shouldFreezeMotion()) {
                        startAnimatedLoop()
                    }
                } else {
                    bindStaticImage(item, uri, animate)
                }
            }
        }

        private fun startAnimatedLoop() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
            val drawable = activeAnimatedDrawable ?: return
            val bmp = activeAnimatedBitmap ?: return
            if (bmp.isRecycled || animatedJob?.isActive == true) return
            drawable.start()
            val canvas = Canvas(bmp)
            animatedJob = engineScope.launch {
                while (isActive && isVisibleNow && !shouldFreezeMotion()) {
                    delay(40L) // ~25 fps while visible; completely stopped (0 Hz) when hidden
                    if (!bmp.isRecycled) {
                        bmp.eraseColor(0)
                        drawable.draw(canvas)
                        renderer?.updateAnimatedFrame(bmp)
                    }
                }
            }
        }

        private fun pauseAnimatedLoop() {
            animatedJob?.cancel()
            animatedJob = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching { activeAnimatedDrawable?.stop() }
            }
        }

        private fun clearAnimatedResources() {
            pauseAnimatedLoop()
            activeAnimatedDrawable = null
            activeAnimatedBitmap?.let { if (!it.isRecycled) it.recycle() }
            activeAnimatedBitmap = null
        }

        private fun bindVideo(item: WallpaperItemEntity, uri: Uri, animate: Boolean, seekPositionMs: Long) {
            renderer?.prepareVideoMode(item.width, item.height, animateTransition = animate)

            // Extract lightweight thumbnail asynchronously for Material You Monet colors
            if (currentSettings.computeDynamicColorsForVideo && seekPositionMs == 0L) {
                mediaLoadJob = engineScope.launch {
                    val thumb = withContext(Dispatchers.IO) {
                        container.bitmapLoader.extractVideoFrame(uri, maxDim = 256)
                    }
                    if (thumb != null) {
                        updateMonetColorsFromBitmap(thumb)
                        if (!thumb.isRecycled) thumb.recycle()
                    }
                }
            }

            val player = ensureExoPlayer()
            val mediaItemBuilder = MediaItem.Builder().setUri(uri)
            if (item.trimStartMs > 0L || (item.trimEndMs > 0L && item.trimEndMs > item.trimStartMs)) {
                val clipBuilder = MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(item.trimStartMs.coerceAtLeast(0L))
                if (item.trimEndMs > item.trimStartMs) {
                    clipBuilder.setEndPositionMs(item.trimEndMs)
                }
                mediaItemBuilder.setClippingConfiguration(clipBuilder.build())
            }

            videoSurface?.let { player.setVideoSurface(it) }
            player.repeatMode = Player.REPEAT_MODE_ONE
            applyVideoSettingsToPlayer(player, item)
            player.setMediaItem(mediaItemBuilder.build(), seekPositionMs.coerceAtLeast(0L))
            player.prepare()
            player.playWhenReady = (isVisibleNow || isPreview) && !shouldFreezeMotion()
        }

        private fun ensureExoPlayer(): ExoPlayer {
            exoPlayer?.let { return it }
            // Compact buffer load control tailored for local video wallpaper playback
            val loadControl = DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    /* minBufferMs = */ 1500,
                    /* maxBufferMs = */ 4000,
                    /* bufferForPlaybackMs = */ 250,
                    /* bufferForPlaybackAfterRebufferMs = */ 500
                )
                .build()

            val selector = DefaultTrackSelector(this@PrismWallpaperService).apply {
                parameters = buildUponParameters()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, currentSettings.videoMuted)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
            }
            trackSelector = selector

            val audioAttrs = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build()

            return ExoPlayer.Builder(this@PrismWallpaperService)
                .setTrackSelector(selector)
                .setLoadControl(loadControl)
                .build()
                .apply {
                    // Never steal audio focus from music/podcasts/calls, never hold wake locks!
                    setAudioAttributes(audioAttrs, /* handleAudioFocus = */ false)
                    setHandleAudioBecomingNoisy(false)
                    setWakeMode(C.WAKE_MODE_NONE)
                    repeatMode = Player.REPEAT_MODE_ONE
                    addListener(playerListener)
                    videoSurface?.let { setVideoSurface(it) }
                    exoPlayer = this
                }
        }

        private fun applyVideoSettingsToPlayer(
            player: ExoPlayer? = exoPlayer,
            item: WallpaperItemEntity? = currentItem
        ) {
            val p = player ?: return
            val s = currentSettings
            // Disable audio track decoding completely when muted so audio DSP sleeps!
            trackSelector?.let { ts ->
                val audioCurrentlyDisabled = ts.parameters.disabledTrackTypes.contains(C.TRACK_TYPE_AUDIO)
                if (audioCurrentlyDisabled != s.videoMuted) {
                    ts.parameters = ts.buildUponParameters()
                        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, s.videoMuted)
                        .build()
                }
            }
            p.volume = if (s.videoMuted) 0f else s.videoVolume.coerceIn(0f, 1f)
            val speed = (item?.playbackSpeedOverride ?: s.videoSpeed).coerceIn(0.25f, 2.0f)
            p.playbackParameters = PlaybackParameters(speed)
            if (isVisibleNow && item?.mediaType == MediaType.VIDEO) {
                p.playWhenReady = !shouldFreezeMotion()
            }
        }

        private fun pausePlaybackAndScheduleIdleRelease(immediateRelease: Boolean) {
            pauseAnimatedLoop()
            exoPlayer?.let { p ->
                runCatching { lastVideoPositionMs = p.currentPosition.coerceAtLeast(0L) }
                p.pause()
            }
            idleReleaseJob?.cancel()
            if (immediateRelease) {
                releaseIdleVideoDecoder()
            } else if (currentItem?.mediaType == MediaType.VIDEO && exoPlayer != null) {
                // Free hardware MediaCodec & codec buffers after 30s invisible (keeps app switches instant
                // while eliminating background RAM footprint during gaming/sleep).
                idleReleaseJob = engineScope.launch {
                    delay(IDLE_DECODER_RELEASE_MS)
                    if (!isVisibleNow) {
                        releaseIdleVideoDecoder()
                    }
                }
            }
        }

        private fun releaseIdleVideoDecoder() {
            exoPlayer?.let { p ->
                runCatching {
                    lastVideoPositionMs = p.currentPosition.coerceAtLeast(0L)
                }
                releaseExoPlayer()
                videoDecoderReleasedWhileIdle = true
            }
        }

        private fun resumePlaybackIfNeeded() {
            val item = currentItem ?: return
            when (item.mediaType) {
                MediaType.ANIMATED_IMAGE -> {
                    if (!shouldFreezeMotion()) startAnimatedLoop()
                }
                MediaType.VIDEO -> {
                    val player = exoPlayer
                    if (player != null && !videoDecoderReleasedWhileIdle) {
                        applyVideoSettingsToPlayer(player, item)
                        if (!shouldFreezeMotion()) {
                            player.play()
                        }
                    } else if (isSurfaceReady) {
                        val uri = runCatching { Uri.parse(item.uri) }.getOrNull() ?: return
                        videoDecoderReleasedWhileIdle = false
                        bindVideo(item, uri, animate = false, seekPositionMs = lastVideoPositionMs)
                    }
                }
                MediaType.IMAGE -> Unit
            }
        }

        private fun stopActiveMedia() {
            idleReleaseJob?.cancel()
            mediaLoadJob?.cancel()
            clearAnimatedResources()
            releaseExoPlayer()
        }

        private fun releaseExoPlayer() {
            exoPlayer?.let { p ->
                runCatching {
                    p.removeListener(playerListener)
                    p.clearVideoSurface()
                    p.release()
                }
            }
            exoPlayer = null
            trackSelector = null
            videoDecoderReleasedWhileIdle = false
        }

        private fun shouldFreezeMotion(): Boolean {
            if (!currentSettings.pauseVideoOnPowerSaver) return false
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
            return pm.isPowerSaveMode
        }

        private fun detectPosture(): ScreenPosture {
            val metrics = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                displayContext?.resources?.displayMetrics
            } else {
                null
            }
            val w = metrics?.widthPixels?.takeIf { it > 0 } ?: surfaceWidth
            val h = metrics?.heightPixels?.takeIf { it > 0 } ?: surfaceHeight
            val aspect = minOf(w, h).toFloat() / maxOf(w, h).toFloat().coerceAtLeast(1f)
            return if (aspect >= 0.72f) {
                ScreenPosture.EXPANDED_MAIN
            } else {
                ScreenPosture.COMPACT_COVER
            }
        }

        /**
         * Sleeps cleanly until the exact remaining rotation interval rather than polling every 15s.
         */
        private fun startVisibilityTimerWatch() {
            timerWatchJob?.cancel()
            if (isPreview) return
            timerWatchJob = engineScope.launch {
                while (isActive && isVisibleNow) {
                    val s = currentSettings
                    if (!s.rotationEnabled || s.isPaused) break
                    val posture = detectPosture()
                    val last = s.lastChangeFor(posture)
                    val interval = s.intervalMillis.coerceAtLeast(60_000L)
                    val now = System.currentTimeMillis()
                    val remaining = if (last <= 0L) interval else (last + interval - now)
                    if (remaining > 1_000L) {
                        delay(remaining.coerceAtMost(3_600_000L))
                    } else {
                        container.rotationCoordinator.checkIntervalAndRotateIfDue(posture)
                        delay(5_000L)
                    }
                }
            }
        }

        private fun stopVisibilityTimerWatch() {
            timerWatchJob?.cancel()
            timerWatchJob = null
        }

        private fun updateMonetColorsFromBitmap(bitmap: Bitmap) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && !bitmap.isRecycled) {
                runCatching {
                    computedColors = WallpaperColors.fromBitmap(bitmap)
                    notifyColorsChanged()
                }
            }
        }

        private fun handleMediaFailure(errorMessage: String) {
            val failedItem = currentItem ?: return
            consecutiveErrors++
            engineScope.launch {
                container.rotationCoordinator.reportUnplayableItem(failedItem.id, errorMessage)
                if (consecutiveErrors <= 5 && !isPreview) {
                    container.rotationCoordinator.nextWallpaper(
                        reason = ChangeReason.ERROR_FALLBACK,
                        posture = detectPosture()
                    )
                } else {
                    stopActiveMedia()
                    renderer?.clearToFallback()
                }
            }
        }
    }

    companion object {
        private const val IDLE_DECODER_RELEASE_MS = 30_000L
    }
}
