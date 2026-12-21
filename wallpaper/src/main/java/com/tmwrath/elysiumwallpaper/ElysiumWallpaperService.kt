package com.tmwrath.tmw

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.hardware.display.DisplayManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.util.DisplayMetrics
import android.view.Display
import android.view.MotionEvent
import android.view.SurfaceHolder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * System-owned live wallpaper renderer. Artwork exists only inside the active visible viewport;
 * launcher-requested oversized surfaces and offsets never change its fit or center.
 * The native picker preview receives a Canvas-rendered control dock; installed engines never do.
 */
class ElysiumWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = ElysiumEngine()

    /**
     * Wallpaper canvases cover the physical display, including status/navigation-bar regions.
     * `resources.displayMetrics` is app-window scoped on newer Android builds and can exclude those
     * insets (159 px + 117 px on Pixel Fold), which leaves black bands when used as the viewport.
     */
    // DisplayManager.getDisplay() is a binder round-trip and render() consults these metrics on
    // every frame; cache them and refresh only when the wallpaper surface changes (fold/unfold).
    @Volatile private var cachedWallpaperMetrics: DisplayMetrics? = null

    @Suppress("DEPRECATION")
    private fun wallpaperDisplayMetrics(): DisplayMetrics {
        cachedWallpaperMetrics?.let { return it }
        val real = DisplayMetrics()
        val display = (getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
            .getDisplay(Display.DEFAULT_DISPLAY)
        display?.getRealMetrics(real)
        return if (real.widthPixels > 0 && real.heightPixels > 0) {
            cachedWallpaperMetrics = real
            real
        } else resources.displayMetrics
    }

    private fun invalidateWallpaperDisplayMetrics() { cachedWallpaperMetrics = null }

    private inner class ElysiumEngine : Engine(), SharedPreferences.OnSharedPreferenceChangeListener {
        private val prefs by lazy {
            val store = WallpaperSettingsStore(this@ElysiumWallpaperService)
            store.ensureDefault()
            val pending = getSharedPreferences("wallpaper_pending", Context.MODE_PRIVATE)
            if (isPreview && pending.contains("wallpaper_source_kind")) pending else store.active
        }
        private val renderPrefs get() = prefs
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val dockPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var source: Bitmap? = null
        private val edenAuraRenderer = EdenAuraRenderer()
        private val edenAuraFrame = Runnable { drawFrame() }
        private val lamp by lazy { BeastLava(resources) }
        private val clock = android.view.Choreographer.getInstance()
        private val lavaFrame = android.view.Choreographer.FrameCallback { if (visible && !engineDestroyed && isLava()) drawFrame() }
        private val lavaEpoch = System.nanoTime()
        private fun isLava() = renderPrefs.getString("wallpaper_source_kind", null) == "built_in_animated:beast_lava"
        private var edenAuraStartNs = 0L
        private var sourceUri: String? = null
        private var xPixelOffset = 0
        private var yPixelOffset = 0
        private var zoomAmount = 0f
        private var visible = false
        private var previewDockHidden = false
        private var currentSurfaceWidth = 0
        private var currentSurfaceHeight = 0
        private val stateHandler = Handler(Looper.getMainLooper())
        // Full-res wallpaper decodes used to run on the main looper, hitching the whole process
        // (launcher + engine + picker share one thread) for 100-600 ms per URI change. Decodes now
        // run here and swap atomically; the previous bitmap keeps rendering until the new one lands.
        private val decodeExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "ElysiumWallpaperDecode").apply { priority = Thread.NORM_PRIORITY - 1 }
        }
        private val decodeGeneration = AtomicInteger()
        private var pendingDecodeUri: String? = null
        private var engineDestroyed = false
        private var deviceLocked = false
        private var stateReceiverRegistered = false
        private val stateReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                deviceLocked = when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> true
                    Intent.ACTION_USER_PRESENT -> false
                    else -> isKeyguardLocked()
                }
                reloadSource()
                drawFrame(force = true)
                if (intent?.action == Intent.ACTION_SCREEN_ON || intent?.action == Intent.ACTION_USER_PRESENT) {
                    scheduleKeyguardRechecks()
                }
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setOffsetNotificationsEnabled(true)
            setTouchEventsEnabled(false)
            prefs.registerOnSharedPreferenceChangeListener(this)
            deviceLocked = isKeyguardLocked()
            val stateFilter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // Keyguard transitions are emitted by privileged framework components. EXPORTED is
                // required here or Pixel can silently filter ACTION_USER_PRESENT from this receiver.
                this@ElysiumWallpaperService.registerReceiver(stateReceiver, stateFilter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                this@ElysiumWallpaperService.registerReceiver(stateReceiver, stateFilter)
            }
            stateReceiverRegistered = true
            reloadSource()
        }

        override fun onDestroy() {
            prefs.unregisterOnSharedPreferenceChangeListener(this)
            if (stateReceiverRegistered) {
                runCatching { this@ElysiumWallpaperService.unregisterReceiver(stateReceiver) }
                stateReceiverRegistered = false
            }
            clock.removeFrameCallback(lavaFrame)
            stateHandler.removeCallbacksAndMessages(null)
            engineDestroyed = true
            decodeGeneration.incrementAndGet()
            pendingDecodeUri = null
            decodeExecutor.shutdownNow()
            edenAuraRenderer.recycle()
            source?.recycle()
            source = null
            sourceUri = null
            super.onDestroy()
        }

        override fun onVisibilityChanged(isVisible: Boolean) {
            visible = isVisible
            clock.removeFrameCallback(lavaFrame)
            stateHandler.removeCallbacks(edenAuraFrame)
            if (isVisible) {
                deviceLocked = isKeyguardLocked()
                reloadSource()
                edenAuraStartNs = 0L
                drawFrame()
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            currentSurfaceWidth = width
            currentSurfaceHeight = height
            invalidateWallpaperDisplayMetrics()
            drawFrame()
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) {
            super.onSurfaceRedrawNeeded(holder)
            drawFrame()
        }

        override fun onOffsetsChanged(
            xOffset: Float,
            yOffset: Float,
            xOffsetStep: Float,
            yOffsetStep: Float,
            xPixelOffset: Int,
            yPixelOffset: Int
        ) {
            this.xPixelOffset = xPixelOffset
            this.yPixelOffset = yPixelOffset
            drawFrame()
        }

        override fun onZoomChanged(zoom: Float) {
            zoomAmount = zoom.coerceIn(0f, 1f)
            drawFrame()
        }

        override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences, key: String?) {
            if (Build.VERSION.SDK_INT >= 27) notifyColorsChanged()
            stateHandler.removeCallbacks(edenAuraFrame)
            reloadSource()
            drawFrame()
        }

        private fun reloadSource() {
            // Preview renders the pending Home selection; lock-state swapping only applies to
            // installed engines, and only to a shared SYSTEM|LOCK engine. Separate engines use
            // their target identity (getWallpaperFlags) instead of keyguard state, which cannot
            // distinguish Home from Lock when both engines read the same preferences.
            val locked = !isPreview && deviceLocked
            val requestedUri = WallpaperTargetPolicy.sourceUriForEngine(
                engineFlags(), locked,
                renderPrefs.getString(WallpaperTargetPolicy.HOME_URI_KEY, null),
                renderPrefs.getString(WallpaperTargetPolicy.LOCK_URI_KEY, null),
                renderPrefs.getString(WallpaperTargetPolicy.SPECIAL_LOCKED_URI_KEY, null)
            )
            if (requestedUri == sourceUri) {
                // The request reverted to what is already on screen — drop any in-flight decode.
                if (pendingDecodeUri != null) {
                    decodeGeneration.incrementAndGet()
                    pendingDecodeUri = null
                }
                return
            }
            if (requestedUri == null) {
                decodeGeneration.incrementAndGet()
                pendingDecodeUri = null
                source?.recycle()
                source = null
                sourceUri = null
                return
            }
            if (requestedUri == pendingDecodeUri) return
            pendingDecodeUri = requestedUri
            val generation = decodeGeneration.incrementAndGet()
            decodeExecutor.execute {
                val replacement = decodeWallpaper(requestedUri)
                stateHandler.post {
                    if (generation != decodeGeneration.get() || engineDestroyed) { replacement?.recycle(); return@post }
                    pendingDecodeUri = null
                    if (replacement == null) return@post
                    val previous = source
                    source = replacement
                    sourceUri = requestedUri
                    previous?.recycle()
                    if (Build.VERSION.SDK_INT >= 27) notifyColorsChanged()
                    drawFrame(force = true)
                }
            }
        }

        override fun onComputeColors(): android.app.WallpaperColors? {
            if (Build.VERSION.SDK_INT < 27) return null
            if (isLava()) return android.app.WallpaperColors(
                Color.valueOf(renderPrefs.getInt("theme_accent", BeastLava.COLOR)), Color.valueOf(Color.BLACK), null)
            if (isEdenAura()) {
                return android.app.WallpaperColors(
                    Color.valueOf(renderPrefs.getInt("theme_accent", ThemeAccentPalette.colors.first())),
                    Color.valueOf(Color.BLACK), null)
            }
            return source?.let { android.app.WallpaperColors.fromBitmap(it) }
        }

        private fun decodeWallpaper(uriText: String): Bitmap? = runCatching {
            val uri = android.net.Uri.parse(uriText)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val metrics = wallpaperDisplayMetrics()
            val targetWidth = (metrics.widthPixels * WALLPAPER_MAX_SCALE).toInt()
            val targetHeight = (metrics.heightPixels * WALLPAPER_MAX_SCALE).toInt()
            contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply {
                    inSampleSize = WallpaperBitmapSampling.sampleSize(
                        bounds.outWidth,
                        bounds.outHeight,
                        targetWidth,
                        targetHeight
                    )
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                })
            }
        }.getOrNull()

        private fun isSpecialWallpaper(): Boolean = false ||
            !renderPrefs.getString("wallpaper_special_locked_uri", null).isNullOrBlank()

        private fun isBuiltInWallpaper(): Boolean {
            val sourceKind = renderPrefs.getString("wallpaper_source_kind", null)
            if (sourceKind != null) return sourceKind.startsWith("built_in_")
            // Workspaces saved before source-kind tracking still carry an unambiguous packaged
            // resource URI. This lets the active wallpaper migrate without being reselected.
            return renderPrefs.getString("wallpaper_uri", null)?.startsWith("android.resource://$packageName/") == true
        }

        private fun isKeyguardLocked(): Boolean =
            (getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked

        /** Surface(s) this engine serves. Before API 34, one engine is treated as serving both. */
        private fun engineFlags(): Int =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                wallpaperFlags
            } else {
                WallpaperTargetPolicy.FLAG_SYSTEM or WallpaperTargetPolicy.FLAG_LOCK
            }

        private fun scheduleKeyguardRechecks() {
            listOf(100L, 350L, 800L).forEach { delay ->
                stateHandler.postDelayed({
                    val lockedNow = isKeyguardLocked()
                    if (deviceLocked != lockedNow) {
                        deviceLocked = lockedNow
                        reloadSource()
                    }
                    // Pixel can keep the wallpaper engine marked non-visible throughout the
                    // keyguard exit animation. Commit the latest frame to its valid surface anyway
                    // so Home does not keep showing the lock image until another app is opened.
                    drawFrame(force = true)
                }, delay)
            }
        }

        private fun drawFrame(force: Boolean = false) {
            if ((!visible && !force) || !surfaceHolder.surface.isValid) return
            val canvasMode = WallpaperCanvasPolicy.modeFor(
                renderPrefs.getString("wallpaper_source_kind", null),
                Build.VERSION.SDK_INT
            )
            val canvas = runCatching {
                if (canvasMode == WallpaperCanvasMode.HARDWARE && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    surfaceHolder.lockHardwareCanvas()
                } else {
                    surfaceHolder.lockCanvas()
                }
            }.getOrNull() ?: return
            try {
                render(canvas)
            } finally {
                runCatching { surfaceHolder.unlockCanvasAndPost(canvas) }
            }
        }

        private fun render(canvas: Canvas) {
            canvas.drawColor(Color.BLACK)
            val metrics = wallpaperDisplayMetrics()
            val viewport = WallpaperViewportLayout.currentViewport(
                surfaceWidth = currentSurfaceWidth.coerceAtMost(canvas.width),
                surfaceHeight = currentSurfaceHeight.coerceAtMost(canvas.height),
                fallbackWidth = metrics.widthPixels.coerceAtMost(canvas.width),
                fallbackHeight = metrics.heightPixels.coerceAtMost(canvas.height)
            )
            val viewportWidth = viewport.width
            val viewportHeight = viewport.height
            if (viewportWidth <= 0 || viewportHeight <= 0) return
            // onZoomChanged() describes the launcher's transient surface transform; Android applies
            // that transform after composition. Counter-scaling our bitmap here permanently shrinks
            // the home frame by 1 / 1.1 when Pixel reports zoom=1, exposing ~107 px of the black clear
            // color at both ends of a 2364 px display. Render the viewport at its native size instead.
            val systemScale = 1f
            val viewportLeft = (-xPixelOffset).coerceIn(0, (canvas.width - viewportWidth).coerceAtLeast(0))
            val viewportTop = (-yPixelOffset).coerceIn(0, (canvas.height - viewportHeight).coerceAtLeast(0))

            if (isLava()) {
                val elapsed = ((System.nanoTime()-lavaEpoch)%60_000_000_000L)/1_000_000_000f
                lamp.draw(canvas,viewportLeft,viewportTop,viewportWidth,viewportHeight,elapsed,
                    renderPrefs.getInt("theme_accent", BeastLava.COLOR))
                clock.removeFrameCallback(lavaFrame)
                if (visible) clock.postFrameCallback(lavaFrame)
                return
            }
            if (isEdenAura()) {
                if (edenAuraStartNs == 0L) edenAuraStartNs = System.nanoTime()
                val time = if (visible) (System.nanoTime() - edenAuraStartNs) / 1_000_000_000f else EdenAuraContract.STATIC_TIME_SECONDS
                edenAuraRenderer.render(canvas, viewportLeft, viewportTop, viewportWidth, viewportHeight, time, resources.displayMetrics.density, renderPrefs.getInt("theme_accent", ThemeAccentPalette.colors.first()))
                if (visible) { stateHandler.removeCallbacks(edenAuraFrame); stateHandler.postDelayed(edenAuraFrame, EdenAuraContract.FRAME_MS) }
                
                return
            }

            source?.let { bitmap ->
                val special = isSpecialWallpaper()
                if (!special && renderPrefs.getBoolean("wallpaper_tile", false)) {
                    drawTiledWallpaper(canvas, bitmap, viewportLeft, viewportTop, viewportWidth, viewportHeight)
                } else {
                    val fit = WallpaperViewportLayout.layout(
                        sourceWidth = bitmap.width,
                        sourceHeight = bitmap.height,
                        viewportWidth = viewportWidth,
                        viewportHeight = viewportHeight,
                        systemScale = systemScale,
                        userScale = if (special) 1f else renderPrefs.getInt("wallpaper_zoom_percent", 100).coerceIn(100, 200) / 100f,
                        // E.373 keeps fixed 100% scale and centered framing, but it must cover the
                        // entire display rather than letterbox inside it.
                        fill = true,
                        horizontalPosition = if (special) 0.5f else renderPrefs.getInt("wallpaper_horizontal_position", 50).coerceIn(0, 100) / 100f
                    )
                    val destination = Rect(viewportLeft + fit.left, viewportTop + fit.top, viewportLeft + fit.right, viewportTop + fit.bottom)
                    canvas.drawBitmap(bitmap, null, destination, paint)
                }
            }

        }

        private fun isEdenAura(): Boolean = renderPrefs.getString("wallpaper_source_kind", null) == "built_in_animated:eden_aura"

        private fun drawTiledWallpaper(canvas: Canvas, bitmap: Bitmap, left: Int, top: Int, width: Int, height: Int) {
            val landscape = width > height
            val prefix = if (landscape) "wallpaper_tile_landscape" else "wallpaper_tile_portrait"
            val columns = renderPrefs.getInt("${prefix}_columns", if (landscape) 3 else 2).coerceIn(1, 8)
            val rows = renderPrefs.getInt("${prefix}_rows", if (landscape) 2 else 3).coerceIn(1, 8)
            for (row in 0 until rows) {
                for (column in 0 until columns) {
                    val destination = Rect(
                        left + width * column / columns,
                        top + height * row / rows,
                        left + width * (column + 1) / columns,
                        top + height * (row + 1) / rows
                    )
                    canvas.drawBitmap(bitmap, null, destination, paint)
                }
            }
        }

    }

    private companion object {
        const val WALLPAPER_MAX_SCALE = 1.1f
    }
}
