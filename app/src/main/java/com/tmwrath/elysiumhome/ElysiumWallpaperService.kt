package com.tmwrath.elysiumhome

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
import com.tmwrath.elysiumhome.demo.DemoCatalog
import android.view.Display
import android.view.MotionEvent
import android.view.SurfaceHolder
import com.tmwrath.elysiumhome.workspaces.ACTIVE_WORKSPACE_ID_KEY
import com.tmwrath.elysiumhome.workspaces.SharedPreferencesWorkspaceRepository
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
        private val rawPrefs by lazy { getSharedPreferences("elysium_home", MODE_PRIVATE) }
        private val workspaceRepository by lazy { SharedPreferencesWorkspaceRepository(rawPrefs) }
        private val prefs by lazy { workspaceRepository.preferences() }
        private val renderPrefs by lazy { if (isPreview) WallpaperPreviewPreferences(prefs) else prefs }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val dockPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var source: Bitmap? = null
        private val edenAuraRenderer = EdenAuraRenderer()
        private val edenAuraFrame = Runnable { drawFrame() }
        private var edenAuraStartNs = 0L
        private var sourceUri: String? = null
        private var xPixelOffset = 0
        private var yPixelOffset = 0
        private var zoomAmount = 0f
        private var visible = false
        private var activePreviewControl = WallpaperPreviewControl.NONE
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
            setTouchEventsEnabled(isPreview)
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

        override fun onTouchEvent(event: MotionEvent) {
            if (!isPreview) return
            val metrics = wallpaperDisplayMetrics()
            val frame = surfaceHolder.surfaceFrame
            val viewportWidth = metrics.widthPixels.coerceAtMost(frame.width())
            val viewportHeight = metrics.heightPixels.coerceAtMost(frame.height())
            if (viewportWidth <= 0 || viewportHeight <= 0) return
            val viewportLeft = (-xPixelOffset).coerceIn(0, (frame.width() - viewportWidth).coerceAtLeast(0))
            val viewportTop = (-yPixelOffset).coerceIn(0, (frame.height() - viewportHeight).coerceAtLeast(0))
            val localX = event.x - viewportLeft
            val localY = event.y - viewportTop
            val builtIn = isBuiltInWallpaper()
            val layout = WallpaperPreviewDockLayout.create(
                viewportWidth,
                viewportHeight,
                metrics.density,
                showTileGrid = !isSpecialWallpaper() && renderPrefs.getBoolean("wallpaper_tile", false),
                showFillControl = !builtIn,
                showTileControl = !builtIn,
                showColorMatchControl = !isEdenAura(),
                minimumPanelHeightDp = if (isEdenAura()) 350f else if (isSpecialWallpaper()) 300f else 0f
            )
            if (previewDockHidden) {
                if (event.actionMasked == MotionEvent.ACTION_UP && layout.restoreButton.contains(localX.toInt(), localY.toInt())) {
                    previewDockHidden = false
                    drawFrame()
                }
                return
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (isEdenAura()) {
                        val swatches = EdenAuraAccentSwatches.create(
                            layout.panel.left + (18f * metrics.density).toInt(),
                            layout.panel.top + (220f * metrics.density).toInt(),
                            layout.panel.width - (36f * metrics.density).toInt(),
                            metrics.density
                        )
                        EdenAuraAccentSwatches.colorAt(localX.toInt(), localY.toInt(), swatches)?.let { color ->
                            renderPrefs.edit()
                                .putInt("theme_accent", color)
                                .putInt("theme_surface", ThemeAccentPalette.surfaceFor(color))
                                .commit()
                            drawFrame()
                            return
                        }
                    }
                    activePreviewControl = layout.hitTest(localX.toInt(), localY.toInt())
                    if (isSpecialWallpaper() && activePreviewControl != WallpaperPreviewControl.CHANGE_IMAGE && activePreviewControl != WallpaperPreviewControl.COLOR_MATCH && activePreviewControl != WallpaperPreviewControl.HIDE_DOCK) {
                        activePreviewControl = WallpaperPreviewControl.NONE
                    }
                    if (activePreviewControl == WallpaperPreviewControl.ZOOM || activePreviewControl == WallpaperPreviewControl.POSITION) {
                        updatePreviewSlider(layout, localX)
                    }
                }
                MotionEvent.ACTION_MOVE -> if (activePreviewControl == WallpaperPreviewControl.ZOOM || activePreviewControl == WallpaperPreviewControl.POSITION) {
                    updatePreviewSlider(layout, localX)
                }
                MotionEvent.ACTION_UP -> {
                    when (activePreviewControl) {
                        WallpaperPreviewControl.CHANGE_IMAGE -> launchImagePicker()
                        WallpaperPreviewControl.COLOR_MATCH -> {
                            val enabled = !renderPrefs.getBoolean("wallpaper_color_match", false)
                            renderPrefs.edit().putBoolean("wallpaper_color_match", enabled).apply()
                            if (enabled) applyWallpaperColorMatch()
                        }
                        WallpaperPreviewControl.FIT_FILL -> Unit
                        WallpaperPreviewControl.TILE -> renderPrefs.edit().putBoolean("wallpaper_tile", !renderPrefs.getBoolean("wallpaper_tile", false)).apply()
                        WallpaperPreviewControl.RESET -> renderPrefs.edit()
                            .putBoolean("wallpaper_fill", true)
                            .putInt("wallpaper_zoom_percent", 100)
                            .putInt("wallpaper_horizontal_position", 50)
                            .putBoolean("wallpaper_tile", false)
                            .putInt("wallpaper_tile_portrait_columns", 2)
                            .putInt("wallpaper_tile_portrait_rows", 3)
                            .putInt("wallpaper_tile_landscape_columns", 3)
                            .putInt("wallpaper_tile_landscape_rows", 2)
                            .apply()
                        WallpaperPreviewControl.HIDE_DOCK -> previewDockHidden = true
                        WallpaperPreviewControl.SHOW_DOCK -> previewDockHidden = false
                        WallpaperPreviewControl.PORTRAIT_COLUMNS_DOWN -> changeGrid("wallpaper_tile_portrait_columns", -1)
                        WallpaperPreviewControl.PORTRAIT_COLUMNS_UP -> changeGrid("wallpaper_tile_portrait_columns", 1)
                        WallpaperPreviewControl.PORTRAIT_ROWS_DOWN -> changeGrid("wallpaper_tile_portrait_rows", -1)
                        WallpaperPreviewControl.PORTRAIT_ROWS_UP -> changeGrid("wallpaper_tile_portrait_rows", 1)
                        WallpaperPreviewControl.LANDSCAPE_COLUMNS_DOWN -> changeGrid("wallpaper_tile_landscape_columns", -1)
                        WallpaperPreviewControl.LANDSCAPE_COLUMNS_UP -> changeGrid("wallpaper_tile_landscape_columns", 1)
                        WallpaperPreviewControl.LANDSCAPE_ROWS_DOWN -> changeGrid("wallpaper_tile_landscape_rows", -1)
                        WallpaperPreviewControl.LANDSCAPE_ROWS_UP -> changeGrid("wallpaper_tile_landscape_rows", 1)
                        WallpaperPreviewControl.ZOOM, WallpaperPreviewControl.POSITION -> updatePreviewSlider(layout, localX)
                        WallpaperPreviewControl.NONE -> Unit
                    }
                    activePreviewControl = WallpaperPreviewControl.NONE
                    drawFrame()
                }
                MotionEvent.ACTION_CANCEL -> activePreviewControl = WallpaperPreviewControl.NONE
            }
        }

        private fun launchImagePicker() {
            val intent = Intent(this@ElysiumWallpaperService, WallpaperImagePickerActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            runCatching { startActivity(intent) }
        }

        private fun updatePreviewSlider(layout: WallpaperPreviewDockLayout, x: Float) {
            when (activePreviewControl) {
                WallpaperPreviewControl.ZOOM -> renderPrefs.edit().putInt("wallpaper_zoom_percent", layout.zoomPercentAt(x)).apply()
                WallpaperPreviewControl.POSITION -> renderPrefs.edit().putInt("wallpaper_horizontal_position", layout.horizontalPositionAt(x)).apply()
                else -> return
            }
            drawFrame()
        }

        private fun changeGrid(key: String, delta: Int) {
            renderPrefs.edit().putInt(key, (renderPrefs.getInt(key, defaultGridValue(key)) + delta).coerceIn(1, 8)).apply()
        }

        private fun defaultGridValue(key: String): Int = if (key.endsWith("columns")) {
            if (key.contains("landscape")) 3 else 2
        } else {
            if (key.contains("landscape")) 2 else 3
        }

        override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences, key: String?) {
            val workspaceChanged = key == ACTIVE_WORKSPACE_ID_KEY || key?.startsWith("workspace_state_") == true
            val previewChanged = isPreview && key?.contains("wallpaper_preview_") == true
            val wallpaperSelectionChanged = key == "wallpaper_uri" ||
                key == "wallpaper_source_kind" ||
                (isPreview && (key == WallpaperPreviewTransaction.previewKey("wallpaper_uri") ||
                    key == WallpaperPreviewTransaction.previewKey("wallpaper_source_kind")))
            if (wallpaperSelectionChanged) {
                // A gallery selection writes URI and renderer identity as one preference batch, but
                // Android dispatches one listener callback per key. Stop the old animated loop now,
                // then process the settled pair together on the next main-loop turn.
                stateHandler.removeCallbacks(edenAuraFrame)
                stateHandler.post {
                    reloadSource()
                    if (!isEdenAura()) edenAuraStartNs = 0L
                    drawFrame()
                }
                return
            }
            if (key == WallpaperTargetPolicy.LOCK_URI_KEY || key == "wallpaper_special_locked_uri" || workspaceChanged || previewChanged) reloadSource()
            if (key == WallpaperTargetPolicy.LOCK_URI_KEY || key == "wallpaper_special_locked_uri" || key == "wallpaper_zoom_percent" || key == "wallpaper_fill" || key == "wallpaper_horizontal_position" || key == "wallpaper_color_match" || key == "theme_accent" || key == "theme_surface" || key?.startsWith("wallpaper_tile") == true || workspaceChanged || previewChanged) {
                drawFrame()
            }
        }

        private fun reloadSource() {
            // Preview renders the pending Home selection; lock-state swapping only applies to
            // installed engines, and only to a shared SYSTEM|LOCK engine. Separate engines use
            // their target identity (getWallpaperFlags) instead of keyguard state, which cannot
            // distinguish Home from Lock when both engines read the same preferences.
            val locked = !isPreview && deviceLocked
            val requestedUri = if (workspaceRepository.isDemoActive()) {
                val demoWallpaper = DemoCatalog.current().wallpaper
                WallpaperTargetPolicy.sourceUriForEngine(
                    engineFlags(), locked, demoWallpaper.homeUri, demoWallpaper.lockUri, specialLockedUri = null
                )
            } else {
                WallpaperTargetPolicy.sourceUriForEngine(
                    engineFlags(),
                    locked,
                    homeUri = renderPrefs.getString(WallpaperTargetPolicy.HOME_URI_KEY, null),
                    lockUri = renderPrefs.getString(WallpaperTargetPolicy.LOCK_URI_KEY, null),
                    specialLockedUri = renderPrefs.getString(WallpaperTargetPolicy.SPECIAL_LOCKED_URI_KEY, null)
                )
            }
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
                    if (generation != decodeGeneration.get() || engineDestroyed) return@post
                    pendingDecodeUri = null
                    if (replacement == null) return@post
                    val previous = source
                    source = replacement
                    sourceUri = requestedUri
                    previous?.recycle()
                    val homeUri = renderPrefs.getString(WallpaperTargetPolicy.HOME_URI_KEY, null)
                    if (
                        renderPrefs.getBoolean("wallpaper_color_match", false) &&
                        WallpaperTargetPolicy.mayDriveLauncherColors(requestedUri, homeUri)
                    ) {
                        applyWallpaperColorMatch()
                    }
                    drawFrame(force = true)
                }
            }
        }

        private fun applyWallpaperColorMatch() {
            val bitmap = source ?: return
            val sampleWidth = minOf(bitmap.width, 64)
            val sampleHeight = minOf(bitmap.height, 64)
            if (sampleWidth <= 0 || sampleHeight <= 0) return
            val sampled = Bitmap.createScaledBitmap(bitmap, sampleWidth, sampleHeight, true)
            val pixels = IntArray(sampleWidth * sampleHeight)
            sampled.getPixels(pixels, 0, sampleWidth, 0, 0, sampleWidth, sampleHeight)
            if (sampled !== bitmap) sampled.recycle()
            val match = WallpaperColorMatcher.match(pixels)
            renderPrefs.edit()
                .putInt("theme_accent", match.accent)
                .putInt("theme_surface", match.surface)
                .apply()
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

        private fun isSpecialWallpaper(): Boolean = workspaceRepository.isDemoActive() ||
            !renderPrefs.getString("wallpaper_special_locked_uri", null).isNullOrBlank()

        private fun isBuiltInWallpaper(): Boolean {
            if (workspaceRepository.isDemoActive()) return true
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

            if (isEdenAura()) {
                if (edenAuraStartNs == 0L) edenAuraStartNs = System.nanoTime()
                val time = if (visible) (System.nanoTime() - edenAuraStartNs) / 1_000_000_000f else EdenAuraContract.STATIC_TIME_SECONDS
                edenAuraRenderer.render(canvas, viewportLeft, viewportTop, viewportWidth, viewportHeight, time, resources.displayMetrics.density, renderPrefs.getInt("theme_accent", ThemeAccentPalette.colors.first()))
                if (visible) { stateHandler.removeCallbacks(edenAuraFrame); stateHandler.postDelayed(edenAuraFrame, EdenAuraContract.FRAME_MS) }
                if (isPreview) {
                    if (previewDockHidden) drawPreviewDockRestore(canvas, viewportLeft, viewportTop, viewportWidth, viewportHeight)
                    else drawPreviewDock(canvas, viewportLeft, viewportTop, viewportWidth, viewportHeight)
                }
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
            if (isPreview) {
                if (previewDockHidden) drawPreviewDockRestore(canvas, viewportLeft, viewportTop, viewportWidth, viewportHeight)
                else drawPreviewDock(canvas, viewportLeft, viewportTop, viewportWidth, viewportHeight)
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

        private fun drawPreviewDock(canvas: Canvas, viewportLeft: Int, viewportTop: Int, viewportWidth: Int, viewportHeight: Int) {
            val density = resources.displayMetrics.density
            val tile = !isSpecialWallpaper() && renderPrefs.getBoolean("wallpaper_tile", false)
            val builtIn = isBuiltInWallpaper()
            val layout = WallpaperPreviewDockLayout.create(
                viewportWidth,
                viewportHeight,
                density,
                showTileGrid = tile,
                showFillControl = !builtIn,
                showTileControl = !builtIn,
                showColorMatchControl = !isEdenAura(),
                minimumPanelHeightDp = if (isEdenAura()) 350f else if (isSpecialWallpaper()) 300f else 0f
            )
            // The preview dock must follow pending Color Match values immediately. Reading the
            // committed facade here leaves the dock on the old palette until Android returns an
            // Apply result, even though the preview wallpaper has already been matched. The
            // transaction-aware view preserves Cancel/Apply isolation while making preview live.
            val accent = renderPrefs.getInt("theme_accent", 0xFFEEEEEE.toInt())
            val surface = renderPrefs.getInt("theme_surface", 0xFF121212.toInt())
            val stroke = if (surface == Color.BLACK) Color.argb(60, 255, 255, 255) else Color.argb(44, 255, 255, 255)
            fun offset(bounds: PreviewBounds) = RectF(
                (viewportLeft + bounds.left).toFloat(), (viewportTop + bounds.top).toFloat(),
                (viewportLeft + bounds.right).toFloat(), (viewportTop + bounds.bottom).toFloat()
            )
            fun themedSurface(alpha: Int, lightness: Float): Int {
                if (surface == Color.BLACK) return Color.argb(alpha, 0, 0, 0)
                val hsv = FloatArray(3)
                Color.colorToHSV(surface, hsv)
                val rgb = Color.HSVToColor(floatArrayOf(hsv[0], minOf(hsv[1], 0.60f), lightness))
                return Color.argb(alpha, Color.red(rgb), Color.green(rgb), Color.blue(rgb))
            }
            fun outlined(rect: RectF, color: Int, radiusDp: Float) {
                dockPaint.style = Paint.Style.FILL
                dockPaint.color = color
                canvas.drawRoundRect(rect, radiusDp * density, radiusDp * density, dockPaint)
                dockPaint.style = Paint.Style.STROKE
                dockPaint.strokeWidth = density
                dockPaint.color = stroke
                canvas.drawRoundRect(rect, radiusDp * density, radiusDp * density, dockPaint)
                dockPaint.style = Paint.Style.FILL
            }

            outlined(offset(layout.panel), themedSurface(210, 0.09f), 24f)
            val panel = offset(layout.panel)
            val innerLeft = panel.left + 18f * density
            drawText(canvas, "Wallpaper", innerLeft, panel.top + 39f * density, Color.rgb(248, 248, 248), 25f * density, Paint.Align.LEFT, false)
            outlined(offset(layout.resetButton), themedSurface(236, 0.07f), 16f)
            val reset = offset(layout.resetButton)
            drawText(canvas, "Reset", reset.centerX(), reset.centerY() + 4.5f * density, Color.rgb(248, 248, 248), 13f * density, Paint.Align.CENTER, false)
            outlined(offset(layout.hideButton), themedSurface(236, 0.07f), 16f)
            val hide = offset(layout.hideButton)
            drawEyeIcon(canvas, hide, density, Color.rgb(225, 225, 225))
            val imageRect = offset(layout.changeImageButton)
            outlined(imageRect, themedSurface(236, 0.07f), 16f)
            drawText(canvas, "Change image", imageRect.left + 14f * density, imageRect.top + 21f * density, Color.rgb(248, 248, 248), 15f * density, Paint.Align.LEFT, false)
            drawText(canvas, "Presets or device", imageRect.left + 14f * density, imageRect.top + 39f * density, Color.rgb(150, 150, 150), 11f * density, Paint.Align.LEFT, false)
            if (layout.showColorMatchControl) {
                val colorMatchRect = offset(layout.colorMatchButton)
                outlined(colorMatchRect, themedSurface(236, 0.07f), 16f)
                val colorMatchEnabled = renderPrefs.getBoolean("wallpaper_color_match", false)
                drawText(canvas, "Color match", colorMatchRect.left + 14f * density, colorMatchRect.top + 21f * density, Color.rgb(248, 248, 248), 15f * density, Paint.Align.LEFT, false)
                drawText(canvas, "Accent + surface", colorMatchRect.left + 14f * density, colorMatchRect.top + 39f * density, Color.rgb(150, 150, 150), 11f * density, Paint.Align.LEFT, false)
                drawCheckbox(canvas, colorMatchRect, colorMatchEnabled, accent, density)
            }
            if (isEdenAura()) {
                drawText(canvas, "EdenAura accent", innerLeft, panel.top + 142f * density, accent, 14f * density, Paint.Align.LEFT, true)
                drawText(canvas, "Follows your selected Elysium theme", innerLeft, panel.top + 169f * density, Color.rgb(238, 238, 238), 16f * density, Paint.Align.LEFT, false)
                drawText(canvas, "Choose an accent", innerLeft, panel.top + 201f * density, Color.rgb(150, 150, 150), 12f * density, Paint.Align.LEFT, false)
                val swatches = EdenAuraAccentSwatches.create(innerLeft.toInt(), (panel.top + 220f * density).toInt(), (panel.right - innerLeft - 18f * density).toInt(), density)
                swatches.forEachIndexed { index, bounds ->
                    val color = ThemeAccentPalette.colors[index]
                    val circle = RectF(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat())
                    dockPaint.style = Paint.Style.FILL; dockPaint.color = color; canvas.drawOval(circle, dockPaint)
                    dockPaint.style = Paint.Style.STROKE; dockPaint.strokeWidth = (if (color == accent) 3f else 1f) * density
                    dockPaint.color = if (color == accent) Color.WHITE else stroke; canvas.drawOval(circle, dockPaint)
                }
                drawText(canvas, "Your choice also updates Theme settings.", innerLeft, panel.top + 285f * density, Color.rgb(150, 150, 150), 12f * density, Paint.Align.LEFT, false)
                return
            }
            if (isSpecialWallpaper()) {
                drawText(canvas, "E.373 interactive pair", innerLeft, panel.top + 142f * density, accent, 14f * density, Paint.Align.LEFT, true)
                drawText(canvas, "Off while locked · On when unlocked", innerLeft, panel.top + 169f * density, Color.rgb(238, 238, 238), 16f * density, Paint.Align.LEFT, false)
                drawText(canvas, "Framing controls are locked to preserve alignment.", innerLeft, panel.top + 195f * density, Color.rgb(150, 150, 150), 12f * density, Paint.Align.LEFT, false)
                drawText(canvas, "When applying, choose:", innerLeft, panel.top + 239f * density, Color.rgb(150, 150, 150), 12f * density, Paint.Align.LEFT, false)
                drawText(canvas, "Home screen and lock screen", innerLeft, panel.top + 266f * density, accent, 16f * density, Paint.Align.LEFT, true)
                return
            }
            drawText(canvas, "Framing", innerLeft, panel.top + 137f * density, accent, 13f * density, Paint.Align.LEFT, true)

            val zoom = renderPrefs.getInt("wallpaper_zoom_percent", 100).coerceIn(100, 200)
            val position = renderPrefs.getInt("wallpaper_horizontal_position", 50).coerceIn(0, 100)
            drawSettingSlider(canvas, layout.zoomTrack, viewportLeft, viewportTop, "Zoom: $zoom%", (zoom - 100) / 100f, density, accent, stroke, themedSurface(236, 0.07f))
            drawSettingSlider(canvas, layout.positionTrack, viewportLeft, viewportTop, "Horizontal position: $position%", position / 100f, density, accent, stroke, themedSurface(236, 0.07f))

            if (layout.showFillControl) {
                val fillRect = offset(layout.fitButton)
                outlined(fillRect, themedSurface(236, 0.07f), 16f)
                drawText(canvas, "Fill screen", fillRect.left + 14f * density, fillRect.top + 21f * density, Color.rgb(248, 248, 248), 15f * density, Paint.Align.LEFT, false)
                drawText(canvas, "Cover every edge", fillRect.left + 14f * density, fillRect.top + 39f * density, Color.rgb(150, 150, 150), 11f * density, Paint.Align.LEFT, false)
                drawCheckbox(canvas, fillRect, true, accent, density)
            }

            if (layout.showTileControl) {
                val tileRect = offset(layout.tileButton)
                outlined(tileRect, themedSurface(236, 0.07f), 16f)
                drawText(canvas, "Tile image", tileRect.left + 14f * density, tileRect.top + 21f * density, Color.rgb(248, 248, 248), 15f * density, Paint.Align.LEFT, false)
                drawText(canvas, "Repeat in separate portrait and landscape grids", tileRect.left + 14f * density, tileRect.top + 39f * density, Color.rgb(150, 150, 150), 11f * density, Paint.Align.LEFT, false)
                drawCheckbox(canvas, tileRect, tile, accent, density)
            }

            if (tile) {
                drawGridCard(canvas, "Portrait", layout.portraitPreview, layout.portraitColumnDown, layout.portraitColumnUp, layout.portraitRowDown, layout.portraitRowUp, renderPrefs.getInt("wallpaper_tile_portrait_columns", 2).coerceIn(1, 8), renderPrefs.getInt("wallpaper_tile_portrait_rows", 3).coerceIn(1, 8), viewportLeft, viewportTop, density, accent, stroke, themedSurface(236, 0.07f))
                drawGridCard(canvas, "Landscape", layout.landscapePreview, layout.landscapeColumnDown, layout.landscapeColumnUp, layout.landscapeRowDown, layout.landscapeRowUp, renderPrefs.getInt("wallpaper_tile_landscape_columns", 3).coerceIn(1, 8), renderPrefs.getInt("wallpaper_tile_landscape_rows", 2).coerceIn(1, 8), viewportLeft, viewportTop, density, accent, stroke, themedSurface(236, 0.07f))
            }
        }

        private fun drawPreviewDockRestore(canvas: Canvas, viewportLeft: Int, viewportTop: Int, viewportWidth: Int, viewportHeight: Int) {
            val density = resources.displayMetrics.density
            val layout = WallpaperPreviewDockLayout.create(viewportWidth, viewportHeight, density)
            val bounds = layout.restoreButton
            val button = RectF(
                (viewportLeft + bounds.left).toFloat(), (viewportTop + bounds.top).toFloat(),
                (viewportLeft + bounds.right).toFloat(), (viewportTop + bounds.bottom).toFloat()
            )
            dockPaint.style = Paint.Style.FILL
            dockPaint.color = Color.argb(220, 10, 10, 10)
            canvas.drawRoundRect(button, 16f * density, 16f * density, dockPaint)
            dockPaint.style = Paint.Style.STROKE
            dockPaint.strokeWidth = density
            dockPaint.color = Color.argb(70, 255, 255, 255)
            canvas.drawRoundRect(button, 16f * density, 16f * density, dockPaint)
            drawEyeIcon(canvas, button, density, Color.rgb(238, 238, 238))
        }

        private fun drawEyeIcon(canvas: Canvas, bounds: RectF, density: Float, color: Int) {
            val eye = RectF(
                bounds.centerX() - 10f * density, bounds.centerY() - 6f * density,
                bounds.centerX() + 10f * density, bounds.centerY() + 6f * density
            )
            dockPaint.style = Paint.Style.STROKE
            dockPaint.strokeWidth = 1.6f * density
            dockPaint.color = color
            canvas.drawOval(eye, dockPaint)
            dockPaint.style = Paint.Style.FILL
            canvas.drawCircle(bounds.centerX(), bounds.centerY(), 3f * density, dockPaint)
        }

        private fun drawCheckbox(canvas: Canvas, row: RectF, checked: Boolean, accent: Int, density: Float) {
            val box = RectF(row.right - 33f * density, row.centerY() - 9.5f * density, row.right - 14f * density, row.centerY() + 9.5f * density)
            dockPaint.style = Paint.Style.STROKE; dockPaint.strokeWidth = 1.5f * density; dockPaint.color = if (checked) accent else Color.rgb(150, 150, 150)
            canvas.drawRoundRect(box, 3f * density, 3f * density, dockPaint)
            if (checked) {
                dockPaint.style = Paint.Style.FILL; dockPaint.color = accent; canvas.drawRoundRect(box, 3f * density, 3f * density, dockPaint)
                drawText(canvas, "✓", box.centerX(), box.centerY() + 5f * density, Color.BLACK, 15f * density, Paint.Align.CENTER, true)
            }
        }

        private fun drawGridCard(canvas: Canvas, title: String, preview: PreviewBounds, columnDown: PreviewBounds, columnUp: PreviewBounds, rowDown: PreviewBounds, rowUp: PreviewBounds, columns: Int, rows: Int, ox: Int, oy: Int, density: Float, accent: Int, stroke: Int, cardColor: Int) {
            fun rect(b: PreviewBounds) = RectF((ox + b.left).toFloat(), (oy + b.top).toFloat(), (ox + b.right).toFloat(), (oy + b.bottom).toFloat())
            val previewRect = rect(preview)
            val columnDownRect = rect(columnDown); val columnUpRect = rect(columnUp); val rowUpRect = rect(rowUp)
            val card = RectF(columnDownRect.left - 12f * density, columnDownRect.top - 108f * density, columnUpRect.right + 12f * density, rowUpRect.bottom + 8f * density)
            dockPaint.style = Paint.Style.FILL; dockPaint.color = cardColor; canvas.drawRoundRect(card, 16f * density, 16f * density, dockPaint)
            dockPaint.style = Paint.Style.STROKE; dockPaint.strokeWidth = density; dockPaint.color = stroke; canvas.drawRoundRect(card, 16f * density, 16f * density, dockPaint)
            drawText(canvas, title, card.left + 12f * density, card.top + 18f * density, accent, 12f * density, Paint.Align.LEFT, true)
            source?.let { bitmap ->
                for (row in 0 until rows) for (column in 0 until columns) {
                    val cell = RectF(previewRect.left + previewRect.width() * column / columns, previewRect.top + previewRect.height() * row / rows, previewRect.left + previewRect.width() * (column + 1) / columns, previewRect.top + previewRect.height() * (row + 1) / rows)
                    canvas.drawBitmap(bitmap, null, cell, paint)
                }
            }
            dockPaint.style = Paint.Style.STROKE; dockPaint.strokeWidth = density; dockPaint.color = stroke; canvas.drawRoundRect(previewRect, 5f * density, 5f * density, dockPaint)
            drawStepper(canvas, columnDown, columnUp, "Columns", columns, ox, oy, density, stroke)
            drawStepper(canvas, rowDown, rowUp, "Rows", rows, ox, oy, density, stroke)
        }

        private fun drawStepper(canvas: Canvas, down: PreviewBounds, up: PreviewBounds, label: String, value: Int, ox: Int, oy: Int, density: Float, stroke: Int) {
            fun rect(b: PreviewBounds) = RectF((ox + b.left).toFloat(), (oy + b.top).toFloat(), (ox + b.right).toFloat(), (oy + b.bottom).toFloat())
            val downRect = rect(down); val upRect = rect(up)
            drawText(canvas, "$label $value", (downRect.right + upRect.left) / 2f, downRect.centerY() + 4f * density, Color.rgb(235, 235, 235), 11f * density, Paint.Align.CENTER, false)
            dockPaint.style = Paint.Style.STROKE; dockPaint.strokeWidth = density; dockPaint.color = stroke
            canvas.drawRoundRect(downRect, 8f * density, 8f * density, dockPaint); canvas.drawRoundRect(upRect, 8f * density, 8f * density, dockPaint)
            drawText(canvas, "−", downRect.centerX(), downRect.centerY() + 5f * density, Color.WHITE, 16f * density, Paint.Align.CENTER, false)
            drawText(canvas, "+", upRect.centerX(), upRect.centerY() + 5f * density, Color.WHITE, 16f * density, Paint.Align.CENTER, false)
        }

        private fun drawSettingSlider(canvas: Canvas, track: PreviewBounds, ox: Int, oy: Int, title: String, fraction: Float, density: Float, accent: Int, stroke: Int, cardColor: Int) {
            val card = RectF(
                (ox + track.left - 18f * density), (oy + track.centerY - 37f * density),
                (ox + track.right + 18f * density), (oy + track.centerY + 11f * density)
            )
            dockPaint.style = Paint.Style.FILL; dockPaint.color = cardColor
            canvas.drawRoundRect(card, 16f * density, 16f * density, dockPaint)
            dockPaint.style = Paint.Style.STROKE; dockPaint.strokeWidth = density; dockPaint.color = stroke
            canvas.drawRoundRect(card, 16f * density, 16f * density, dockPaint)
            drawText(canvas, title, card.left + 14f * density, card.top + 21f * density, Color.rgb(248, 248, 248), 15f * density, Paint.Align.LEFT, false)
            val y = oy + track.centerY.toFloat()
            val left = ox + track.left.toFloat(); val right = ox + track.right.toFloat()
            dockPaint.strokeCap = Paint.Cap.ROUND; dockPaint.strokeWidth = 2f * density; dockPaint.color = Color.rgb(92, 92, 92)
            canvas.drawLine(left, y, right, y, dockPaint)
            val knobX = left + (right - left) * fraction.coerceIn(0f, 1f)
            dockPaint.color = accent
            canvas.drawLine(left, y, knobX, y, dockPaint)
            canvas.drawCircle(knobX, y, 6f * density, dockPaint)
            dockPaint.style = Paint.Style.FILL
        }

        private fun drawText(canvas: Canvas, text: String, x: Float, y: Float, color: Int, size: Float, align: Paint.Align, bold: Boolean) {
            // Canvas Paint is shared with card borders and sliders. Always restore text-safe state so a
            // preceding STROKE operation cannot turn labels into outlined/ghosted lettering.
            dockPaint.style = Paint.Style.FILL
            dockPaint.color = color
            dockPaint.textSize = size
            dockPaint.textAlign = align
            dockPaint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            canvas.drawText(text, x, y, dockPaint)
        }
    }

    private companion object {
        const val WALLPAPER_MAX_SCALE = 1.1f
    }
}
