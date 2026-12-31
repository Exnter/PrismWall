package com.prismwall.app.engine

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import com.prismwall.app.domain.model.AppSettings
import com.prismwall.app.domain.model.NormalizedCropRect
import com.prismwall.app.domain.model.ScaleMode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max

/**
 * Hardware-accelerated OpenGL ES 2.0 renderer running on its own dedicated HandlerThread.
 * Renders BOTH static/animated images (GL_TEXTURE_2D) AND zero-copy hardware video frames
 * from Media3 ExoPlayer (GL_TEXTURE_EXTERNAL_OES via SurfaceTexture) through a unified visual
 * pipeline supporting:
 * - Scale modes: FILL, FIT, FIT_BLUR (live ambient blurred backdrop), STRETCH, ORIGINAL
 * - Home screen parallax scrolling
 * - Real-time GPU color grading: Darken, Brightness, Saturation, Hue rotation, Blur
 * - Smooth crossfade transitions on wallpaper change
 */
class WallpaperGlRenderer(
    engineTag: String,
    private val onVideoSurfaceReady: (Surface) -> Unit,
    private val onVideoSurfaceReleased: () -> Unit
) {
    private val tag = "PrismGL-$engineTag"
    private val glThread = HandlerThread("PrismWallGL-$engineTag").apply { start() }
    private val glHandler = Handler(glThread.looper)

    @Volatile private var released = false
    @Volatile private var visible = false

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var eglConfig: EGLConfig? = null
    private var lastSurfaceHolder: SurfaceHolder? = null

    private var imageProgram = 0
    private var videoProgram = 0

    private var currentImageTex = 0
    private var prevImageTex = 0
    private var videoOesTex = 0

    private var videoSurfaceTexture: SurfaceTexture? = null
    private var videoSurface: Surface? = null
    private val stMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val identityMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }

    private var viewportWidth = 1080
    private var viewportHeight = 2340

    private var isVideoActive = false
    private var mediaWidth = 1080
    private var mediaHeight = 1920
    private var hasImageLoaded = false
    private var hasPrevImage = false
    private var hasVideoFrame = false

    private var parallaxOffset = 0.5f // 0..1
    private var settings = AppSettings()
    private var scaleModeOverride: ScaleMode? = null
    private var cropRect: NormalizedCropRect? = null

    // Smooth crossfade transition state
    private var transitionStartMs = 0L
    private var transitionDurationMs = 450L
    private var isTransitioning = false

    private val quadBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(QUAD_VERTICES.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(QUAD_VERTICES)
            position(0)
        }

    private val transitionFrameRunnable = Runnable {
        if (!released && visible && isTransitioning) {
            drawFrameInternal()
        }
    }

    fun onSurfaceCreated(holder: SurfaceHolder) {
        postGl {
            lastSurfaceHolder = holder
            initEglDisplayAndContext()
            createWindowSurface(holder)
            initGlResources()
            drawFrameInternal()
        }
    }

    fun onSurfaceChanged(holder: SurfaceHolder, width: Int, height: Int) {
        postGl {
            lastSurfaceHolder = holder
            viewportWidth = width.coerceAtLeast(1)
            viewportHeight = height.coerceAtLeast(1)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
                initEglDisplayAndContext()
            }
            if (eglSurface == EGL14.EGL_NO_SURFACE) {
                createWindowSurface(holder)
                if (imageProgram == 0) initGlResources()
            }
            makeCurrent()
            GLES20.glViewport(0, 0, viewportWidth, viewportHeight)
            drawFrameInternal()
        }
    }

    fun onSurfaceDestroyed() {
        val latch = CountDownLatch(1)
        postGl {
            lastSurfaceHolder = null
            destroyWindowSurface()
            latch.countDown()
        }
        runCatching { latch.await(800, TimeUnit.MILLISECONDS) }
    }

    fun setVisible(isVisible: Boolean) {
        visible = isVisible
        postGl {
            if (isVisible) {
                drawFrameInternal()
            }
        }
    }

    fun updateSettings(
        newSettings: AppSettings,
        itemScaleOverride: ScaleMode?,
        itemCropRect: NormalizedCropRect? = null
    ) {
        postGl {
            settings = newSettings
            scaleModeOverride = itemScaleOverride
            cropRect = itemCropRect
            if (visible) drawFrameInternal()
        }
    }

    fun setParallaxOffset(xOffset: Float) {
        val clamped = xOffset.coerceIn(0f, 1f)
        if (abs(clamped - parallaxOffset) < 0.001f) return
        parallaxOffset = clamped
        if (visible && settings.parallaxEnabled && cropRect == null) {
            postGl { drawFrameInternal() }
        }
    }

    fun setImageBitmap(bitmap: Bitmap, animateTransition: Boolean, recycleAfterUpload: Boolean = true) {
        postGl {
            try {
                if (eglContext == EGL14.EGL_NO_CONTEXT || currentImageTex == 0) return@postGl
                makeCurrent()

                // Swap previous texture so we can crossfade smoothly
                if (animateTransition && !isVideoActive && hasImageLoaded && settings.transitionDurationMs > 0) {
                    val tmp = prevImageTex
                    prevImageTex = currentImageTex
                    currentImageTex = tmp
                    hasPrevImage = true
                    startTransition(settings.transitionDurationMs.toLong())
                } else if (animateTransition && settings.transitionDurationMs > 0) {
                    hasPrevImage = false
                    startTransition(settings.transitionDurationMs.toLong())
                } else {
                    isTransitioning = false
                }

                isVideoActive = false
                mediaWidth = bitmap.width.coerceAtLeast(1)
                mediaHeight = bitmap.height.coerceAtLeast(1)

                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, currentImageTex)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
                hasImageLoaded = true

                drawFrameInternal()
            } catch (t: Throwable) {
                Log.e(tag, "Failed uploading bitmap texture", t)
            } finally {
                if (recycleAfterUpload && !bitmap.isRecycled) {
                    bitmap.recycle()
                }
            }
        }
    }

    /**
     * Uploads an animation frame (GIF/WebP) without triggering crossfade transitions.
     */
    fun updateAnimatedFrame(bitmap: Bitmap) {
        postGl {
            if (eglContext == EGL14.EGL_NO_CONTEXT || currentImageTex == 0 || bitmap.isRecycled) return@postGl
            makeCurrent()
            isVideoActive = false
            mediaWidth = bitmap.width.coerceAtLeast(1)
            mediaHeight = bitmap.height.coerceAtLeast(1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, currentImageTex)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            hasImageLoaded = true
            if (visible) drawFrameInternal()
        }
    }

    fun prepareVideoMode(width: Int, height: Int, animateTransition: Boolean) {
        postGl {
            if (animateTransition && settings.transitionDurationMs > 0) {
                startTransition(settings.transitionDurationMs.toLong())
            } else {
                isTransitioning = false
            }
            isVideoActive = true
            hasVideoFrame = false
            if (width > 0 && height > 0) {
                mediaWidth = width
                mediaHeight = height
                runCatching { videoSurfaceTexture?.setDefaultBufferSize(width, height) }
            }
            // Keep previous image visible during fade until first video frame lands
            if (visible) drawFrameInternal()
        }
    }

    fun onVideoSizeChanged(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        postGl {
            mediaWidth = width
            mediaHeight = height
            runCatching { videoSurfaceTexture?.setDefaultBufferSize(width, height) }
            if (visible) drawFrameInternal()
        }
    }

    fun clearToFallback() {
        postGl {
            isVideoActive = false
            hasImageLoaded = false
            hasPrevImage = false
            isTransitioning = false
            drawFrameInternal()
        }
    }

    fun release() {
        if (released) return
        released = true
        val latch = CountDownLatch(1)
        glHandler.removeCallbacksAndMessages(null)
        glHandler.post {
            try {
                destroyGlResources()
                destroyWindowSurface()
                destroyEglContext()
            } finally {
                latch.countDown()
            }
        }
        runCatching { latch.await(1500, TimeUnit.MILLISECONDS) }
        glThread.quitSafely()
    }

    private fun startTransition(durationMs: Long) {
        transitionDurationMs = durationMs.coerceIn(50L, 2000L)
        transitionStartMs = SystemClock.uptimeMillis()
        isTransitioning = true
    }

    private fun postGl(action: () -> Unit) {
        if (!released) {
            glHandler.post {
                try {
                    action()
                } catch (t: Throwable) {
                    Log.e(tag, "Recovered GL thread error", t)
                }
            }
        }
    }

    private fun initEglDisplayAndContext() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY && eglContext != EGL14.EGL_NO_CONTEXT) return

        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        EGL14.eglInitialize(eglDisplay, version, 0, version, 1)

        val configAttribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        EGL14.eglChooseConfig(eglDisplay, configAttribs, 0, configs, 0, 1, numConfigs, 0)
        eglConfig = configs[0]
        if (eglConfig == null) {
            Log.e(tag, "No matching EGLConfig found")
            return
        }

        val ctxAttribs = intArrayOf(
            EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
            EGL14.EGL_NONE
        )
        eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
    }

    private fun createWindowSurface(holder: SurfaceHolder) {
        destroyWindowSurface()
        val surface = holder.surface
        if (surface == null || !surface.isValid || eglConfig == null) return
        val surfAttribs = intArrayOf(EGL14.EGL_NONE)
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, surface, surfAttribs, 0)
        makeCurrent()
        val frame = holder.surfaceFrame
        if (frame != null && frame.width() > 0 && frame.height() > 0) {
            viewportWidth = frame.width()
            viewportHeight = frame.height()
        }
        GLES20.glViewport(0, 0, viewportWidth, viewportHeight)
    }

    private fun makeCurrent(): Boolean {
        if (eglDisplay == EGL14.EGL_NO_DISPLAY || eglSurface == EGL14.EGL_NO_SURFACE || eglContext == EGL14.EGL_NO_CONTEXT) {
            return false
        }
        return EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
    }

    private fun initGlResources() {
        if (!makeCurrent()) return

        imageProgram = createProgram(VERTEX_SHADER, FRAGMENT_SHADER_2D)
        videoProgram = createProgram(VERTEX_SHADER, FRAGMENT_SHADER_OES)

        val texIds = IntArray(3)
        GLES20.glGenTextures(3, texIds, 0)
        currentImageTex = texIds[0]
        prevImageTex = texIds[1]
        videoOesTex = texIds[2]

        for (id in intArrayOf(currentImageTex, prevImageTex)) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)

        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoOesTex)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)

        val st = SurfaceTexture(videoOesTex)
        st.setOnFrameAvailableListener({
            postGl {
                hasVideoFrame = true
                if (visible && isVideoActive) {
                    drawFrameInternal()
                }
            }
        }, glHandler)
        videoSurfaceTexture = st
        val surf = Surface(st)
        videoSurface = surf
        onVideoSurfaceReady(surf)
    }

    private fun drawFrameInternal() {
        if (released || !makeCurrent()) return

        GLES20.glViewport(0, 0, viewportWidth, viewportHeight)
        GLES20.glClearColor(0.06f, 0.08f, 0.11f, 1.0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        // Update SurfaceTexture frame if video active
        if (isVideoActive && hasVideoFrame) {
            runCatching {
                videoSurfaceTexture?.updateTexImage()
                videoSurfaceTexture?.getTransformMatrix(stMatrix)
            }
        }

        // Compute transition alpha
        val alpha = if (isTransitioning) {
            val elapsed = (SystemClock.uptimeMillis() - transitionStartMs).coerceAtLeast(0L)
            val raw = (elapsed.toFloat() / transitionDurationMs.toFloat()).coerceIn(0f, 1f)
            // Smooth cubic ease-out
            val eased = 1f - (1f - raw) * (1f - raw) * (1f - raw)
            if (raw >= 1f) {
                isTransitioning = false
                if (hasPrevImage) {
                    hasPrevImage = false
                    shrinkPrevImageTexture()
                }
            }
            eased
        } else {
            1f
        }

        val effectiveScale = if (cropRect != null) ScaleMode.FILL else (scaleModeOverride ?: settings.scaleMode)

        val canDrawVideo = isVideoActive && hasVideoFrame && videoProgram != 0
        val canDrawImage = !isVideoActive && hasImageLoaded && imageProgram != 0

        if (canDrawVideo) {
            renderMediaPass(
                useVideoOes = true,
                scaleMode = effectiveScale,
                transitionAlpha = alpha
            )
        } else if (canDrawImage) {
            renderMediaPass(
                useVideoOes = false,
                scaleMode = effectiveScale,
                transitionAlpha = alpha
            )
        } else if (hasImageLoaded && imageProgram != 0) {
            // While incoming video is buffering first frame, keep previous image smoothly rendered
            renderMediaPass(
                useVideoOes = false,
                scaleMode = effectiveScale,
                transitionAlpha = 1f
            )
        }

        if (!EGL14.eglSwapBuffers(eglDisplay, eglSurface)) {
            val err = EGL14.eglGetError()
            if (err == EGL14.EGL_BAD_SURFACE || err == EGL14.EGL_BAD_NATIVE_WINDOW) {
                Log.w(tag, "EGL swap recovered surface error: 0x${err.toString(16)}")
                lastSurfaceHolder?.let { createWindowSurface(it) }
            }
        }

        if (isTransitioning && visible) {
            glHandler.removeCallbacks(transitionFrameRunnable)
            glHandler.postDelayed(transitionFrameRunnable, 16L)
        }
    }

    private fun renderMediaPass(
        useVideoOes: Boolean,
        scaleMode: ScaleMode,
        transitionAlpha: Float
    ) {
        val program = if (useVideoOes) videoProgram else imageProgram
        GLES20.glUseProgram(program)

        if (scaleMode == ScaleMode.FIT_BLUR) {
            // Pass 1: Blurred ambient fill background
            val bgScale = computeQuadScale(ScaleMode.FILL)
            drawQuad(
                program = program,
                useVideoOes = useVideoOes,
                scaleX = bgScale.first,
                scaleY = bgScale.second,
                offsetX = 0f,
                blur = max(0.85f, settings.blurAmount),
                darken = (settings.darkenAmount + 0.30f).coerceAtMost(0.92f),
                transitionAlpha = transitionAlpha
            )
            // Pass 2: Crisp fitted foreground on top
            val fgScale = computeQuadScale(ScaleMode.FIT)
            drawQuad(
                program = program,
                useVideoOes = useVideoOes,
                scaleX = fgScale.first,
                scaleY = fgScale.second,
                offsetX = 0f,
                blur = settings.blurAmount,
                darken = settings.darkenAmount,
                transitionAlpha = transitionAlpha
            )
        } else {
            val (sx, sy) = computeQuadScale(scaleMode)
            val parallaxShift = computeParallaxShift(scaleMode, sx)
            drawQuad(
                program = program,
                useVideoOes = useVideoOes,
                scaleX = sx,
                scaleY = sy,
                offsetX = parallaxShift,
                blur = settings.blurAmount,
                darken = settings.darkenAmount,
                transitionAlpha = transitionAlpha
            )
        }
    }

    private fun computeQuadScale(scaleMode: ScaleMode): Pair<Float, Float> {
        val viewAspect = viewportWidth.toFloat() / viewportHeight.toFloat().coerceAtLeast(1f)
        val activeCrop = cropRect
        val effMediaW = mediaWidth.toFloat() * (activeCrop?.width ?: 1f)
        val effMediaH = mediaHeight.toFloat() * (activeCrop?.height ?: 1f)
        val mediaAspect = effMediaW / effMediaH.coerceAtLeast(1f)

        return when (scaleMode) {
            ScaleMode.STRETCH -> 1f to 1f
            ScaleMode.ORIGINAL -> {
                val sx = effMediaW / viewportWidth.toFloat()
                val sy = effMediaH / viewportHeight.toFloat()
                sx to sy
            }
            ScaleMode.FIT, ScaleMode.FIT_BLUR -> {
                if (mediaAspect > viewAspect) {
                    1f to (viewAspect / mediaAspect)
                } else {
                    (mediaAspect / viewAspect) to 1f
                }
            }
            ScaleMode.FILL -> {
                var sx: Float
                var sy: Float
                if (mediaAspect > viewAspect) {
                    sx = mediaAspect / viewAspect
                    sy = 1f
                } else {
                    sx = 1f
                    sy = viewAspect / mediaAspect
                }
                // Give a subtle horizontal overscan when parallax is enabled (skip overscan when user defined an exact crop)
                if (settings.parallaxEnabled && activeCrop == null && sx < 1.12f) {
                    val boost = 1.12f / sx
                    sx *= boost
                    sy *= boost
                }
                sx to sy
            }
        }
    }

    private fun computeParallaxShift(scaleMode: ScaleMode, scaleX: Float): Float {
        if (!settings.parallaxEnabled || cropRect != null || scaleMode != ScaleMode.FILL || scaleX <= 1.01f) {
            return 0f
        }
        val maxShift = (scaleX - 1f).coerceAtMost(0.45f)
        // parallaxOffset: 0 (leftmost page) -> +maxShift, 1 (rightmost page) -> -maxShift
        return (0.5f - parallaxOffset) * 2f * maxShift
    }

    private fun drawQuad(
        program: Int,
        useVideoOes: Boolean,
        scaleX: Float,
        scaleY: Float,
        offsetX: Float,
        blur: Float,
        darken: Float,
        transitionAlpha: Float
    ) {
        val posLoc = GLES20.glGetAttribLocation(program, "aPosition")
        val texLoc = GLES20.glGetAttribLocation(program, "aTexCoord")

        quadBuffer.position(0)
        GLES20.glEnableVertexAttribArray(posLoc)
        GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 16, quadBuffer)

        quadBuffer.position(2)
        GLES20.glEnableVertexAttribArray(texLoc)
        GLES20.glVertexAttribPointer(texLoc, 2, GLES20.GL_FLOAT, false, 16, quadBuffer)

        val crop = cropRect ?: NormalizedCropRect.FULL
        GLES20.glUniform4f(
            GLES20.glGetUniformLocation(program, "uCropRect"),
            crop.left,
            crop.top,
            crop.right,
            crop.bottom
        )
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "uQuadScale"), scaleX, scaleY)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "uQuadOffset"), offsetX, 0f)
        GLES20.glUniformMatrix4fv(
            GLES20.glGetUniformLocation(program, "uTexMatrix"),
            1,
            false,
            if (useVideoOes) stMatrix else identityMatrix,
            0
        )

        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uDarken"), darken)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uBrightness"), settings.brightness)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uSaturation"), settings.saturation)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uHueRadians"), Math.toRadians(settings.hueDegrees.toDouble()).toFloat())
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uBlur"), blur)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uTransitionAlpha"), transitionAlpha)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uHasPrev"), if (!useVideoOes && hasPrevImage) 1f else 0f)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        if (useVideoOes) {
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoOesTex)
        } else {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, currentImageTex)
        }
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uTexture"), 0)

        if (!useVideoOes) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, prevImageTex)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uPrevTexture"), 1)
        }

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glDisableVertexAttribArray(posLoc)
        GLES20.glDisableVertexAttribArray(texLoc)
    }

    private fun shrinkPrevImageTexture() {
        if (prevImageTex == 0 || eglContext == EGL14.EGL_NO_CONTEXT) return
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, prevImageTex)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D,
            0,
            GLES20.GL_RGBA,
            1,
            1,
            0,
            GLES20.GL_RGBA,
            GLES20.GL_UNSIGNED_BYTE,
            null
        )
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    private fun destroyGlResources() {
        onVideoSurfaceReleased()
        runCatching { videoSurface?.release() }
        videoSurface = null
        runCatching { videoSurfaceTexture?.release() }
        videoSurfaceTexture = null

        if (eglContext != EGL14.EGL_NO_CONTEXT && makeCurrent()) {
            val textures = intArrayOf(currentImageTex, prevImageTex, videoOesTex)
            GLES20.glDeleteTextures(3, textures, 0)
            if (imageProgram != 0) GLES20.glDeleteProgram(imageProgram)
            if (videoProgram != 0) GLES20.glDeleteProgram(videoProgram)
        }
        currentImageTex = 0
        prevImageTex = 0
        videoOesTex = 0
        imageProgram = 0
        videoProgram = 0
    }

    private fun destroyWindowSurface() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY && eglSurface != EGL14.EGL_NO_SURFACE) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(eglDisplay, eglSurface)
            eglSurface = EGL14.EGL_NO_SURFACE
        }
    }

    private fun destroyEglContext() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(eglDisplay, eglContext)
                eglContext = EGL14.EGL_NO_CONTEXT
            }
            EGL14.eglTerminate(eglDisplay)
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }
    }

    private fun createProgram(vertexSrc: String, fragmentSrc: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)
        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val err = GLES20.glGetProgramInfoLog(program)
            Log.e(tag, "Program link failed: $err")
        }
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        return program
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val err = GLES20.glGetShaderInfoLog(shader)
            Log.e(tag, "Shader compile failed: $err")
        }
        return shader
    }

    companion object {
        // Interleaved: X, Y, U, V (Note: Android Bitmap top-left = V=0, GL bottom-left = Y=-1 -> flip V for 2D)
        private val QUAD_VERTICES = floatArrayOf(
            -1f, -1f, 0f, 1f,
             1f, -1f, 1f, 1f,
            -1f,  1f, 0f, 0f,
             1f,  1f, 1f, 0f
        )

        private const val VERTEX_SHADER = """
            attribute vec2 aPosition;
            attribute vec2 aTexCoord;
            uniform vec2 uQuadScale;
            uniform vec2 uQuadOffset;
            uniform vec4 uCropRect;
            uniform mat4 uTexMatrix;
            varying vec2 vTexCoord;
            varying vec2 vRawUv;
            void main() {
                vec2 pos = aPosition * uQuadScale + uQuadOffset;
                gl_Position = vec4(pos, 0.0, 1.0);
                vec2 croppedUv = vec2(
                    mix(uCropRect.x, uCropRect.z, aTexCoord.x),
                    mix(uCropRect.y, uCropRect.w, aTexCoord.y)
                );
                vRawUv = croppedUv;
                // SurfaceTexture transform matrix expects GL bottom-left UV (1.0 - y)
                vec4 stUv = uTexMatrix * vec4(croppedUv.x, 1.0 - croppedUv.y, 0.0, 1.0);
                vTexCoord = stUv.xy;
            }
        """

        private const val COLOR_GRADING_GLSL = """
            vec3 applyColorGrading(vec3 color, float brightness, float saturation, float hueRad, float darken) {
                // Brightness
                color += vec3(brightness);
                // Saturation
                float luma = dot(color, vec3(0.2126, 0.7152, 0.0722));
                color = mix(vec3(luma), color, saturation);
                // Hue rotation via Rodrigues formula around (1,1,1)/sqrt(3)
                if (abs(hueRad) > 0.001) {
                    vec3 k = vec3(0.57735, 0.57735, 0.57735);
                    float cosA = cos(hueRad);
                    float sinA = sin(hueRad);
                    color = color * cosA + cross(k, color) * sinA + k * dot(k, color) * (1.0 - cosA);
                }
                // Darken scrim
                color *= (1.0 - darken);
                return clamp(color, 0.0, 1.0);
            }
        """

        private const val FRAGMENT_SHADER_2D = """
            precision mediump float;
            uniform sampler2D uTexture;
            uniform sampler2D uPrevTexture;
            uniform float uDarken;
            uniform float uBrightness;
            uniform float uSaturation;
            uniform float uHueRadians;
            uniform float uBlur;
            uniform float uTransitionAlpha;
            uniform float uHasPrev;
            varying vec2 vRawUv;
            $COLOR_GRADING_GLSL
            vec3 sampleBlurred(sampler2D tex, vec2 uv, float blurAmt) {
                if (blurAmt <= 0.01) return texture2D(tex, uv).rgb;
                float r = blurAmt * 0.018;
                vec3 sum = texture2D(tex, uv).rgb * 0.24;
                sum += texture2D(tex, clamp(uv + vec2( r,  0.0), 0.0, 1.0)).rgb * 0.11;
                sum += texture2D(tex, clamp(uv + vec2(-r,  0.0), 0.0, 1.0)).rgb * 0.11;
                sum += texture2D(tex, clamp(uv + vec2(0.0,  r), 0.0, 1.0)).rgb * 0.11;
                sum += texture2D(tex, clamp(uv + vec2(0.0, -r), 0.0, 1.0)).rgb * 0.11;
                sum += texture2D(tex, clamp(uv + vec2( r,  r) * 0.75, 0.0, 1.0)).rgb * 0.08;
                sum += texture2D(tex, clamp(uv + vec2(-r,  r) * 0.75, 0.0, 1.0)).rgb * 0.08;
                sum += texture2D(tex, clamp(uv + vec2( r, -r) * 0.75, 0.0, 1.0)).rgb * 0.08;
                sum += texture2D(tex, clamp(uv + vec2(-r, -r) * 0.75, 0.0, 1.0)).rgb * 0.08;
                return sum;
            }
            void main() {
                vec3 cur = sampleBlurred(uTexture, vRawUv, uBlur);
                vec3 col;
                if (uHasPrev > 0.5 && uTransitionAlpha < 0.999) {
                    vec3 prev = sampleBlurred(uPrevTexture, vRawUv, uBlur);
                    col = mix(prev, cur, uTransitionAlpha);
                } else {
                    col = cur * uTransitionAlpha;
                }
                col = applyColorGrading(col, uBrightness, uSaturation, uHueRadians, uDarken);
                gl_FragColor = vec4(col, 1.0);
            }
        """

        private const val FRAGMENT_SHADER_OES = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES uTexture;
            uniform float uDarken;
            uniform float uBrightness;
            uniform float uSaturation;
            uniform float uHueRadians;
            uniform float uBlur;
            uniform float uTransitionAlpha;
            uniform float uHasPrev;
            varying vec2 vTexCoord;
            $COLOR_GRADING_GLSL
            vec3 sampleOesBlurred(vec2 uv, float blurAmt) {
                if (blurAmt <= 0.01) return texture2D(uTexture, uv).rgb;
                float r = blurAmt * 0.018;
                vec3 sum = texture2D(uTexture, uv).rgb * 0.24;
                sum += texture2D(uTexture, clamp(uv + vec2( r,  0.0), 0.0, 1.0)).rgb * 0.11;
                sum += texture2D(uTexture, clamp(uv + vec2(-r,  0.0), 0.0, 1.0)).rgb * 0.11;
                sum += texture2D(uTexture, clamp(uv + vec2(0.0,  r), 0.0, 1.0)).rgb * 0.11;
                sum += texture2D(uTexture, clamp(uv + vec2(0.0, -r), 0.0, 1.0)).rgb * 0.11;
                sum += texture2D(uTexture, clamp(uv + vec2( r,  r) * 0.75, 0.0, 1.0)).rgb * 0.08;
                sum += texture2D(uTexture, clamp(uv + vec2(-r,  r) * 0.75, 0.0, 1.0)).rgb * 0.08;
                sum += texture2D(uTexture, clamp(uv + vec2( r, -r) * 0.75, 0.0, 1.0)).rgb * 0.08;
                sum += texture2D(uTexture, clamp(uv + vec2(-r, -r) * 0.75, 0.0, 1.0)).rgb * 0.08;
                return sum;
            }
            void main() {
                vec3 cur = sampleOesBlurred(vTexCoord, uBlur);
                vec3 col = cur * uTransitionAlpha;
                col = applyColorGrading(col, uBrightness, uSaturation, uHueRadians, uDarken);
                gl_FragColor = vec4(col, 1.0);
            }
        """
    }
}
