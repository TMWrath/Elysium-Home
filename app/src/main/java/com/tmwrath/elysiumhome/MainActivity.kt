package com.tmwrath.elysiumhome

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.app.WallpaperManager
import android.app.role.RoleManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ContentValues
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.util.Log
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.ToneGenerator
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.DragEvent
import android.view.View
import android.view.MotionEvent
import android.view.GestureDetector
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.TranslateAnimation
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnPreDraw
import androidx.core.widget.TextViewCompat
import com.tmwrath.elysiumhome.workspaces.SharedPreferencesWorkspaceRepository
import com.tmwrath.elysiumhome.workspaces.WorkspaceLimitException
import com.tmwrath.elysiumhome.workspaces.DEFAULT_DOCK_ENABLED
import com.tmwrath.elysiumhome.demo.DemoCatalog
import com.tmwrath.elysiumhome.demo.DemoWidgetKind
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private class AnimatedDismissPopupWindow(
        contentView: View,
        width: Int,
        height: Int
    ) : PopupWindow(contentView, width, height, true) {
        var animatedDismiss: (() -> Unit)? = null
        private var immediateDismissAllowed = false

        override fun dismiss() {
            if (immediateDismissAllowed || !isShowing) {
                super.dismiss()
            } else {
                animatedDismiss?.invoke() ?: super.dismiss()
            }
        }

        fun dismissAfterAnimation() {
            immediateDismissAllowed = true
            super.dismiss()
        }
    }

    private companion object {
        const val REQUEST_IMPORT_NOVA_BACKUP = 7302
        const val DOCK_EMPTY_SLOT = "__dock_empty_slot__"
        const val REQUEST_LIVE_WALLPAPER_PREVIEW = 7303
        const val REQUEST_BIND_WIDGET = 7304
        const val REQUEST_CONFIGURE_WIDGET = 7305
        const val REQUEST_PICK_FOLDER_ICON = 7306
        const val REQUEST_IMPORT_FONT = 7307
        const val REQUEST_HOME_ROLE = 7308
        const val STATE_WALLPAPER_PREVIEW_PENDING = "wallpaper_preview_result_pending"
        const val FIRST_RUN_INTRO_TAG = "elysium_first_run_intro"
        const val APPLY_BASE_SYSTEM_WALLPAPER_ID_KEY = "wallpaper_apply_base_system_id"
        const val APPLY_BASE_LOCK_WALLPAPER_ID_KEY = "wallpaper_apply_base_lock_id"
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    /** Lawnchair-style default-home notice on the main Settings page; hidden once Elysium holds the HOME role. */
    private var defaultHomeBanner: View? = null
    private val rawPrefs by lazy { getSharedPreferences("elysium_home", MODE_PRIVATE) }
    private val workspaceRepository by lazy { SharedPreferencesWorkspaceRepository(rawPrefs) }
    /** Active-workspace facade. Workspace-owned keys are isolated; global keys pass through. */
    private val prefs by lazy { workspaceRepository.preferences() }
    private var cachedFolders: List<FolderEntry>? = null
    private val folderDrawableCache = mutableMapOf<String, Drawable>()
    private fun invalidateFolderCaches() {
        cachedFolders = null
        folderDrawableCache.clear()
    }
    private var currentSettingsTitle = ""
    /** Onboarding intro instance; re-attached over each rebuilt content frame until dismissed. */
    private var firstRunIntroView: View? = null
    private val sidebladeSettingsRefresh = Runnable {
        if (launcherHasForeground && currentSettingsTitle == "Sideblade overlay") buildSidebladeSettingsUi()
    }
    private val sidebladePreferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key.startsWith("folder_") || key == "theme_accent" || key == "theme_surface") {
            invalidateFolderCaches()
        }
        if (key != null && key.startsWith("sideblade_") && currentSettingsTitle == "Sideblade overlay") {
            mainHandler.removeCallbacks(sidebladeSettingsRefresh)
            mainHandler.postDelayed(sidebladeSettingsRefresh, 120)
        }
        if (key == "theme_accent" || key == "theme_surface" || key == MediaWidgetTintPolicy.PREF_KEY || key == null) {
            mainHandler.removeCallbacks(refreshPalette)
            mainHandler.post(refreshPalette)
        }
    }

    private val paletteBindings = LiveBindings<Pair<Int, Int>>()
    private var renderedPalette: Pair<Int, Int>? = null
    private val refreshPalette = Runnable {
        if (isDestroyed || isFinishing) return@Runnable
        val palette = accentColor() to surfaceTint()
        applySimpleMediaTint()
        if (renderedPalette == palette) return@Runnable
        renderedPalette = palette
        folderDrawableCache.clear()
        ThemedAppIcons.colors(prefs)?.let { colors ->
            allApps.forEach { ThemedAppIcons.retint(it.icon, colors) }
        }
        paletteBindings.publish(palette)
        if (inDrawer && ::adapter.isInitialized) adapter.notifyDataSetChanged()
        simpleAdapter?.notifyDataSetChanged()
        if (launcherHasForeground) applyNavigationBarTransparency()
    }

    private fun <T : Any> View.bindWhileAttached(bindings: LiveBindings<T>, paint: (T) -> Unit) {
        val binding = bindings.binding(paint)
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = binding.attach()
            override fun onViewDetachedFromWindow(v: View) = binding.detach()
        })
        if (isAttachedToWindow) binding.attach()
    }

    // Paint before measurement, then only when the palette really changes. No hierarchy replacement.
    private fun View.onPalette(paint: () -> Unit) {
        paint()
        var seen = renderedPalette
        bindWhileAttached(paletteBindings) { value ->
            if (seen != value) {
                seen = value
                paint()
            }
        }
    }
    private val allApps = mutableListOf<AppEntry>()

    // O(1) component-key lookup over [allApps], rebuilt whenever allApps is repopulated. The old
    // per-lookup linear scans (allApps.firstOrNull { flattenToString() == key }) allocated a
    // flattened component string per app per comparison; dock, folder-icon, home and gesture
    // resolution run those lookups per item per rebuild and the string churn piled onto the main
    // thread (2026-08-17 ANR). Callers get identical results — index miss == empty scan result.
    private val appIndex = HashMap<String, AppEntry>()
    private fun rebuildAppIndex() {
        appIndex.clear()
        appIndex.putAll(allApps.associateBy { it.component.flattenToString() })
    }

    private val shownItems = mutableListOf<DrawerItem>()
    private var drawerRailAlphabetical = false
    private var drawerRailResetRunnable: Runnable? = null
    private val favoriteKeys = linkedSetOf<String>()
    private val drawerFolderStack = mutableListOf<String>()
    private enum class FolderEntryOrigin { DRAWER, HOME }
    private var folderEntryOrigin = FolderEntryOrigin.DRAWER
    private var drawerScopeTransition = 0 // -1 descends from the left; +1 returns from the right.
    private var inDrawer = false
    private var inSettings = false

    // Folder Studio — in-memory edit sessions keyed by folder id (fresh UUID for a not-yet-created
    // folder), plus which one (if any) is currently on screen so the icon-picker result callback can
    // return to it instead of the legacy settings list.
    private val folderStudioStore by lazy { FolderStudioStore(prefs) }
    private val fontLibraryStore by lazy { FontLibraryStore(rawPrefs) }
    private val fontTypefaceCache = mutableMapOf<String, Typeface?>()
    // The shared folder-icon renderer (FolderIconRenderer.kt) — the exact same drawable Sideblade
    // uses, so the launcher and the edge panel can never drift apart.
    private val folderIconRenderer by lazy {
        FolderIconRenderer(
            density = resources.displayMetrics.density,
            accentColor = ::accentColor,
            defaultFolderStyle = ::defaultFolderStyle,
            defaultCustomIcon = { folderCustomIconBitmap(DEFAULT_FOLDER_STYLE_ID) }
        )
    }
    // Icon Forge settings (docs/ICON_FORGE_MASTER_PLAN.md) — read by loadApps()'s resolution pass
    // (Phase 2) and the Theme > Icons tab; every save that changes resolution inputs re-runs loadApps().
    private val iconForgeSettingsStore by lazy { IconForgeSettingsStore(prefs) }
    // Forged-icon bitmap cache (plan §5). Process-scoped singleton: this Activity is recreated on
    // rotation, and the cache (plus its fingerprint memo) must survive that, not re-render cold.
    private val iconForgeCache by lazy { IconForgeCache.get(this) }
    // Packages whose forge-cache entries must drop before the next resolve pass. Written by
    // packageChangeReceiver on the main thread, drained at the top of loadApps()'s worker thread so
    // disk deletes stay off the main thread and always land before that package is re-forged.
    private val pendingIconInvalidations = linkedSetOf<String>()
    private val appReloadCoordinator = AppReloadCoordinator()
    // Theme editor state: which of Theme's three tabs (global/folders/icons) is showing — persists
    // across rebuilds so every existing buildThemeSettingsUi() refresh call re-enters the same tab.
    private var themeTab = "global"
    // The selected icon pack's parsed appfilter resolver, loaded off-main (huge packs are hundreds
    // of KB of XML — plan §10). [iconPackResolverFor] is the pack the cached resolver belongs to;
    // [iconPackResolverLoadingFor] is the pack a background parse is in flight for, so switching
    // packs mid-parse just drops the stale result instead of racing.
    private var iconPackResolver: IconPackResolver? = null
    private var iconPackResolverFor: String? = null
    private var iconPackResolverLoadingFor: String? = null
    // The Folders list is reachable from Settings root and from Theme > Folders; this routes its
    // Back button to whichever page opened it.
    private var folderListReturnsToTheme = false
    private val folderStudioDrafts = mutableMapOf<String, FolderStudioDraft>()
    private var activeFolderStudioId: String? = null
    // The tab body's live ScrollView plus its last scroll offset, so a toggle that shows/hides
    // dependent rows can rebuild the tab in place without visually jumping back to the top.
    private var folderStudioScroll: ScrollView? = null

    private data class FolderStudioDraft(
        val id: String,
        var name: String,
        val isNew: Boolean,
        var state: FolderStudioState,
        var tab: String = "style"
    )
    private var launcherHasForeground = false
    private var dockCurrentPage = 0
    private var dockIndicatorRow: LinearLayout? = null

    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private lateinit var search: EditText
    // Simple launcher mode — clock + search + alphabetical app list over the wallpaper.
    private var simpleClockTicker: Runnable? = null
    private var simpleClockText: TextView? = null
    private var simpleDateText: TextView? = null
    private var simpleTopCarousel: ViewFlipper? = null
    private var simpleCarouselPage = SimpleTopCarouselPolicy.CLOCK_PAGE
    // Host for Simple mode's pinned favorites row (below the app list); GONE when the bar is
    // disabled/empty so the list reclaims the space. Children are swapped in place by
    // [refreshSimpleFavoritesRow] so favorite toggles never reset list scroll or search text.
    private var simpleFavoritesHost: LinearLayout? = null
    private var simpleMediaController: MediaController? = null
    private var simpleMediaTitle: TextView? = null
    private var simpleMediaTitleViewport: FrameLayout? = null
    private var simpleMediaTitleScrollRunnable: Runnable? = null
    private var simpleMediaTitleValue = ""
    private var simpleMediaSubtitle: TextView? = null
    private var simpleMediaPlayPause: ImageButton? = null
    private var simpleMediaProgress: SeekBar? = null
    private var simpleMediaRemainingText: TextView? = null
    private var simpleMediaDurationMs = 0L
    private var simpleMediaScrubbing = false
    private var simpleMediaRefreshRunnable: Runnable? = null
    private var simpleMediaAlbumArtTint: Int? = null
    private var simpleMediaAlbumArtBitmap: Bitmap? = null
    private data class MediaPaint(val panel: Int, val source: String, val art: Bitmap?, val stroke: Int)
    private val mediaBindings = LiveBindings<MediaPaint>()
    private var simpleSearchRunnable: Runnable? = null
    private var simpleListView: ListView? = null
    private var simpleRailAlphabetical = false
    // Delayed one-shots owned through slots: replacing always removes the queued predecessor, so
    // a Simple rebuild can never orphan a runnable by overwriting its field.
    private val simpleRailResetSlot = RunnableSlot(mainHandler::removeCallbacks)
    private val simpleMediaRetrySlot = RunnableSlot(mainHandler::removeCallbacks)
    private val simpleMediaTitleRetrySlot = RunnableSlot(mainHandler::removeCallbacks)
    private val simpleRows = mutableListOf<SimpleRow>()
    // Simple mode renders the SAME folders as normal mode (loadFolders()) but overrides every
    // folder icon with the outlined simple glyph and shows only the label. Read/modify goes through
    // the real folder store (saveFolder/deleteFolder), so edits here and in normal mode stay in
    // sync; only workspace layout state stays untouched. Tapping a folder drills into it; back
    // pops one level (mirrors drawerFolderStack).
    private val simpleFolderStack = mutableListOf<String>()

    /** One row of the simple-mode list: a folder (drill-in target) or an app. */
    private sealed class SimpleRow {
        data class Folder(val id: String, val name: String) : SimpleRow()
        data class App(val entry: AppEntry) : SimpleRow()
    }
    private var simpleAdapter: BaseAdapter? = null
    private var drawerSearchRunnable: Runnable? = null
    private var drawerSearchIndex: List<Pair<DrawerItem, String>> = emptyList()
    private var dockEditorHost: LinearLayout? = null
    private lateinit var favoritesRow: LinearLayout
    private lateinit var grid: GridView
    private lateinit var adapter: DrawerAdapter
    private lateinit var widgetHost: ElysiumWidgetHost
    private lateinit var appWidgetManager: AppWidgetManager
    private lateinit var widgetLayer: FrameLayout
    // Launcher processes live for a long time (rarely killed), so without this the drawer only
    // ever reflected whatever was installed at the last process start / manual "Refresh app
    // list" tap — installing or uninstalling anything while Elysium Home stayed resident left
    // the drawer stale until one of those happened. Package add/remove/replace are protected
    // system broadcasts (no other app can spoof them), so RECEIVER_NOT_EXPORTED is safe here.
    private val packageChangeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            // An update can ship new icon art, so queue this package's forged/fingerprint cache
            // entries for targeted invalidation (plan §5) before the rescan re-resolves it. Adds
            // have nothing cached yet (harmless); removals reclaim their disk entries.
            intent?.data?.schemeSpecificPart?.let { pkg ->
                synchronized(pendingIconInvalidations) { pendingIconInvalidations.add(pkg) }
            }
            loadApps()
        }
    }
    private var activeWidgetEditId: String? = null
    /** One-shot edit target consumed after a picker drop rebuilds the widget surface. */
    private var pendingWidgetEditId: String? = null
    private var pendingWidgetProvider: AppWidgetProviderInfo? = null
    private var pendingWidgetId: Int = -1
    private var pendingWidgetDropCell: WidgetInteractionPolicy.DropCell? = null

    private sealed interface WidgetPickerDragPayload {
        val spanColumns: Int
        val spanRows: Int

        data class Internal(
            val widgetType: Int,
            override val spanColumns: Int,
            override val spanRows: Int,
            val label: String
        ) : WidgetPickerDragPayload

        data class System(
            val provider: AppWidgetProviderInfo,
            override val spanColumns: Int,
            override val spanRows: Int
        ) : WidgetPickerDragPayload
    }
    private var exitActiveWidgetEdit: (() -> Unit)? = null
    private var homeTouchStartX = 0f
    private var homeTouchStartY = 0f
    private var homeSecondStartX = 0f
    private var homeSecondStartY = 0f
    private var homeTouchEndX = 0f
    private var homeTouchEndY = 0f
    private var homeSecondEndX = 0f
    private var homeSecondEndY = 0f
    private var homePinchStarted = false
    private var homeTouchMaxPointers = 1
    private var homeLastTapTime = 0L
    private var homeLastTapX = 0f
    private var homeLastTapY = 0f
    private var homeLongPressTriggered = false
    private var homeLongPressRunnable: Runnable? = null
    private val debugGestureEvents = mutableListOf<String>()
    private val debugGesturePassed = linkedSetOf<String>()
    private var debugGestureSessionStart = 0L
    private val tone by lazy { ToneGenerator(AudioManager.STREAM_MUSIC, 80) }
    private val generatedIconViewId = View.generateViewId()
    private val generatedLabelViewId = View.generateViewId()
    private val generatedSubtitleViewId = View.generateViewId()

    private data class HomeGestureSpec(
        val key: String,
        val title: String,
        val description: String,
        val kind: String,
        val defaultLocation: String,
        val defaultWidth: Int,
        val defaultHeight: Int,
        val defaultSensitivity: Int,
        val defaultAction: String = "None"
    )


    // Surface colors derive from the theme_surface pref so every panel/card/dock retints at once.
    // Default surface hue is neutral near-black (0xFF121212) → visually identical to the old look.
    // "Blackout" preset (0xFF000000) makes them pure black like the EvoKB keyboard.
    private val C_BG_OVERLAY get() = surfaceColor(178, 0.00f)
    private val C_PANEL get() = surfaceColor(236, 0.07f)
    private val C_PANEL_SOFT get() = surfaceColor(210, 0.09f)
    private val C_STROKE get() = if (isBlackoutSurface()) Color.argb(60, 255, 255, 255) else Color.argb(44, 255, 255, 255)

    // Surface tint swatches (dark, low-saturation). First = Neutral default; second = Blackout (pure black).
    private val SURFACE_SWATCHES = listOf(
        0xFF121212.toInt(), // Neutral (default)
        0xFF000000.toInt(), // Blackout (matches keyboard)
        0xFF0B1422.toInt(), // Midnight blue
        0xFF07140F.toInt(), // Deep teal
        0xFF120A1C.toInt(), // Deep violet
        0xFF1A0E0E.toInt(), // Ember
        0xFF0A1410.toInt(), // Forest
        0xFF14110A.toInt()  // Umber
    )
    // The launcher accent — drives folder icons, section headers, titles, and the Eden Aura tint.
    // Backed by the theme_accent pref so a swatch tap retints everything on the next UI rebuild.
    private val C_GOLD get() = accentColor()
    private val C_TEXT = Color.rgb(248, 248, 248)
    private val C_MUTED = Color.rgb(150, 150, 150)
    private val C_DIM = Color.rgb(92, 92, 92)

    // Theme accent swatches shown across the top of the Theme page. First entry is the default.
    private val THEME_SWATCHES = ThemeAccentPalette.colors
    private val FOLDER_ICON_STYLES = listOf(
        "square" to "Square",
        "rounded" to "Rounded",
        "circle" to "Circle",
        "dots" to "Folder"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        wallpaperPreviewResultPending = savedInstanceState?.getBoolean(
            STATE_WALLPAPER_PREVIEW_PENDING,
            false
        ) == true
        FreshInstallProfile.installIfFresh(this, rawPrefs)
        applyLauncherRotationPreference()
        enableWallpaperWindow()
        widgetHost = ElysiumWidgetHost(this)
        appWidgetManager = AppWidgetManager.getInstance(this)
        prefs.registerOnSharedPreferenceChangeListener(sidebladePreferenceListener)
        // One-time migration: a gesture reset used to persist the old 130dp swipe-up-to-drawer
        // zone height, which the new 460dp spec default can't override. Only a stored value of
        // exactly 130 is bumped — any other value is a deliberate user choice and stays.
        if (prefs.getInt("gesture_home_swipe_up_bottom_middle_height_dp", -1) == 130) {
            prefs.edit().putInt("gesture_home_swipe_up_bottom_middle_height_dp", 460).apply()
        }
        migrateFolderPreviewGridDefaultsOff()
        migrateFolderAccentDefaultsToTheme()
        favoriteKeys.addAll(loadDockItemKeys().mapNotNull { key -> key.removePrefix("app:").takeIf { key.startsWith("app:") } })
        buildHomeUi()
        handleFolderActionIntent(intent)
        showFirstRunIntroIfNeeded()
        loadApps()
        val packageFilter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, packageChangeReceiver, packageFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun showFirstRunIntroIfNeeded() {
        if (!ElysiumFirstRunIntro.shouldShow(rawPrefs.getBoolean(ElysiumFirstRunIntro.COMPLETED_PREF_KEY, false))) return
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        enableImmersiveMode(introVisible = true)
        val intro = ElysiumFirstRunIntroView(
            this,
            onModeCommit = { mode ->
                // Synchronous commit while the intro is still opaque: the first Home hierarchy
                // built below must read the chosen mode, and the write must be durable before the
                // role request can background us.
                rawPrefs.edit()
                    .putString("launcher_mode", mode)
                    .putBoolean(ElysiumFirstRunIntro.COMPLETED_PREF_KEY, true)
                    .commit()
                // buildHomeUi() ends in setContentView, which clears the android.R.id.content
                // parent — taking any child of it (including this intro) down with the old
                // frame. Move the intro onto the freshly built content frame first, still
                // attached and opaque, so its exit fade can reveal the correctly-moded Home.
                // (References the field, not the constructor local: the lambda outlives
                // initialization, and firstRunIntroView is assigned before any tap can fire.)
                firstRunIntroView?.let { (it.parent as? ViewGroup)?.removeView(it) }
                buildHomeUi()
                firstRunIntroView?.let {
                    contentFrame.addView(it, FrameLayout.LayoutParams(-1, -1))
                    it.bringToFront()
                }
            },
            onDismissed = {
                firstRunIntroView?.let { (it.parent as? ViewGroup)?.removeView(it) }
                firstRunIntroView = null
                applyLauncherRotationPreference()
                enableImmersiveMode()
                requestDefaultHomeAfterOnboarding()
            },
        ).apply {
            tag = FIRST_RUN_INTRO_TAG
        }
        firstRunIntroView = intro
        contentFrame.addView(intro, FrameLayout.LayoutParams(-1, -1))
        intro.bringToFront()
    }

    override fun onStart() {
        super.onStart()
        widgetHost.startListening()
    }

    override fun onStop() {
        widgetHost.stopListening()
        // Persist any pending debounced usage write, pruning counts to current favorites membership.
        favoritesUsageStore.flush(loadFavoritesBarKeys().toSet())
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (Build.VERSION.SDK_INT >= 27) {
            if (wallpaperColorListener == null) {
                wallpaperColorListener = WallpaperManager.OnColorsChangedListener { colors, which ->
                    if (which and WallpaperManager.FLAG_SYSTEM != 0) syncWallpaperTheme(colors)
                }
                WallpaperManager.getInstance(this).addOnColorsChangedListener(wallpaperColorListener!!, mainHandler)
            }
            syncWallpaperTheme()
        }
        launcherHasForeground = true
        if (simpleClockText != null) startSimpleClockTicker()
        enableWallpaperWindow()
        enableImmersiveMode(introVisible = isFirstRunIntroVisible())

        if (WallpaperPreviewRecoveryPolicy.shouldDiscardStalePreview(
                previewActive = prefs.getBoolean(WallpaperPreviewTransaction.ACTIVE_KEY, false),
                previewResultPending = wallpaperPreviewResultPending
            )) {
            WallpaperPreviewTransaction.discard(prefs)
        }

        syncSidebladeService()
        // Theme changes can be committed while Android's wallpaper preview has this Activity paused.
        mainHandler.removeCallbacks(refreshPalette)
        mainHandler.post(refreshPalette)
        applyPendingFavoritesReorder()
        verifyPendingSpecialWallpaperTarget()
        refreshDefaultHomeBanner()
        maybeRestoreLiveWallpaperAfterUpdate()
        refreshWallpaperRestoreChip()
    }

    /**
     * Package updates can leave the system showing the static fallback instead of the Elysium
     * live engine (see WallpaperBindingGuard). When its notification was tapped through to
     * here, re-run the canonical activation preview — but never fight a live binding that is
     * already healthy again.
     */
    private var pendingLiveWallpaperRestore = false
    private var wallpaperPreviewResultPending = false

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(STATE_WALLPAPER_PREVIEW_PENDING, wallpaperPreviewResultPending)
        super.onSaveInstanceState(outState)
    }

    /** Floating one-tap live-wallpaper restore chip; overlays every launcher page. */
    private var wallpaperRestoreChip: TextView? = null

    private fun maybeRestoreLiveWallpaperAfterUpdate() {
        // Native wallpapers are user-owned. No launch-time repair or picker prompts.
    }

    /**
     * Play Store updates can clear the live wallpaper binding while the device is idle,
     * and the guard's notification may never be seen (dismissed, missed, or never posted
     * because the system self-healed after the guard's delayed check). Home is the one
     * surface every user is guaranteed to open, so it re-checks the binding on every
     * resume and offers the one-tap restore itself.
     */
    private fun refreshWallpaperRestoreChip() {
        wallpaperRestoreChip?.visibility = View.GONE
    }

    private fun createWallpaperRestoreChip(): TextView {
        val chip = TextView(this).apply {
            text = "Restore live wallpaper"
            setTextColor(C_TEXT)
            textSize = 13f
            gravity = android.view.Gravity.CENTER
            setPadding(dp(16), dp(10), dp(16), dp(10))
            onPalette { background = roundPanel(surfaceColor(255, 0.14f), 16) }
            setOnClickListener { activateElysiumLiveWallpaper() }
        }
        // addContentView layers the chip above the page content that setLauncherContent
        // mounts via setContentView, and it survives every page rebuild untouched.
        addContentView(
            chip,
            FrameLayout.LayoutParams(-2, -2, android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = dp(96)
                marginStart = dp(24)
                marginEnd = dp(24)
            }
        )
        return chip
    }

    private fun verifyPendingSpecialWallpaperTarget() {
        if (!prefs.getBoolean("wallpaper_special_apply_pending", false)) return
        prefs.edit().putBoolean("wallpaper_special_apply_pending", false).apply()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return

        mainHandler.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            val expected = ComponentName(this, ElysiumWallpaperService::class.java)
            val manager = WallpaperManager.getInstance(this)
            val systemComponent = manager.getWallpaperInfo(WallpaperManager.FLAG_SYSTEM)?.component
            val lockComponent = manager.getWallpaperInfo(WallpaperManager.FLAG_LOCK)?.component
            if (!SpecialWallpaperReminderPolicy.shouldShow(
                    systemUsesElysium = systemComponent == expected,
                    lockWallpaperComponentPresent = lockComponent != null,
                    lockUsesElysium = lockComponent == expected,
                    suppressed = prefs.getBoolean("wallpaper_special_target_reminder_suppressed", false)
                )) return@postDelayed

            showSpecialWallpaperTargetReminder()
        }, 500L)
    }

    /**
     * Re-renders the Favorites bar when returning to the foreground if the learned order has drifted
     * from what's currently shown (a favorite was launched from any surface, including the Sideblade
     * panel). Applied only at this safe rebuild point, never while an item is being dragged, and only
     * when the order actually changed — if the bar was never shown ([lastRenderedFavoritesOrder] null)
     * its first build already orders correctly, so there is nothing to do.
     */
    private fun applyPendingFavoritesReorder() {
        if (favoritesBarMoveKey != null) return
        val rendered = lastRenderedFavoritesOrder ?: return
        val newOrder = if(prefs.getBoolean("favorites_bar_manual_order",false)) loadFavoritesBarKeys() else favoritesUsageStore.rank(loadFavoritesBarKeys())
        if (newOrder != rendered) refreshFavoritesBarSurfaces()
    }

    override fun onPause() {
        if (Build.VERSION.SDK_INT >= 27) {
            wallpaperColorListener?.let { WallpaperManager.getInstance(this).removeOnColorsChangedListener(it) }
            wallpaperColorListener = null
        }
        launcherHasForeground = false
        stopSimpleClockTicker()
        super.onPause()
    }

    override fun onDestroy() {
        prefs.unregisterOnSharedPreferenceChangeListener(sidebladePreferenceListener)
        mainHandler.removeCallbacks(sidebladeSettingsRefresh)
        mainHandler.removeCallbacks(refreshPalette)
        teardownSimpleUi()
        runCatching { unregisterReceiver(packageChangeReceiver) }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent?) {
        val wasAlreadyShowing = launcherHasForeground
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent?.getBooleanExtra(WallpaperBindingGuard.RESTORE_LIVE_EXTRA, false) == true) {
            pendingLiveWallpaperRestore = true
        }
        if (handleFolderActionIntent(intent)) return
        if (isHomeIntent(intent)) handleHomeButtonIntent(wasAlreadyShowing)
    }

    private fun handleFolderActionIntent(source: Intent?): Boolean {
        return when (source?.action) {
            "com.tmwrath.elysiumhome.ADD_FOLDER_TO_HOME" -> {
                val id = source.getStringExtra("folder_id") ?: return false
                val name = source.getStringExtra("folder_name") ?: "Folder"
                addToHomeScreen("folder:$id", name)
                true
            }
            "com.tmwrath.elysiumhome.OPEN_FOLDER_SETTINGS" -> {
                folderListReturnsToTheme = false
                buildFolderSettingsUi()
                true
            }
            else -> false
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersiveMode(introVisible = isFirstRunIntroVisible())
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        if (widgetSidebarPanel != null) {
            closeWidgetSidebar()
        } else if (inDrawer && drawerFolderStack.isNotEmpty()) {
            drawerFolderStack.removeAt(drawerFolderStack.lastIndex)
            buildDrawerUi(drawerFolderStack.lastOrNull())
        } else if (inDrawer) {
            closeDrawerToHome()
        } else if (inSettings) {
            buildHomeUi()
        } else if (simpleFolderStack.isNotEmpty()) {
            // Simple mode drill-in: back walks up one folder level, mirroring the drawer stack.
            simpleFolderStack.removeAt(simpleFolderStack.lastIndex)
            filterSimpleApps("")
        } else super.onBackPressed()
    }

    private fun closeDrawerToHome() {
        if (!inDrawer || !::root.isInitialized) {
            buildHomeUi()
            return
        }
        drawerSearchRunnable?.let(mainHandler::removeCallbacks)
        root.animate().cancel()
        root.animate()
            .translationY(resources.displayMetrics.heightPixels * 0.16f)
            .alpha(0f)
            .setDuration(220L)
            .withEndAction { if (inDrawer) buildHomeUi() }
            .start()
    }

    /**
     * Adds a downward-to-close gesture without consuming the underlying touch stream. The drawer grid
     * therefore keeps normal scrolling and item taps; dismissal only wins for a deliberate mostly-
     * vertical pull that began while [canClose] was true (the grid is already at its top edge).
     */
    private fun installDrawerCloseGesture(
        view: View,
        canClose: () -> Boolean,
        onTouchObserved: (MotionEvent) -> Unit = {}
    ) {
        var downX = 0f
        var downY = 0f
        var eligible = false
        view.setOnTouchListener { _, event ->
            onTouchObserved(event)
            when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.rawX
                        downY = event.rawY
                        eligible = canClose()
                    }
                    MotionEvent.ACTION_CANCEL -> eligible = false
                    MotionEvent.ACTION_UP -> {
                        if (eligible) {
                            val rawDx = event.rawX - downX
                            val absDx = kotlin.math.abs(rawDx)
                            val dy = event.rawY - downY
                            if (drawerFolderStack.isNotEmpty() && rawDx >= dp(72) && absDx > kotlin.math.abs(dy) * 1.35f) {
                                navigateBackFromFolder()
                            } else if (dy >= dp(90) && absDx <= dp(120) && dy > absDx) {
                                closeDrawerToHome()
                            }
                        }
                        eligible = false
                    }
                }
            false
        }
    }

    private fun isHomeIntent(intent: Intent?): Boolean {
        return intent?.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)
    }

    private fun handleHomeButtonIntent(wasAlreadyShowing: Boolean) {
        if (simpleModeEnabled() && !inSettings) {
            // Home always restores Simple mode's center clock page and exits nested app state.
            showSimpleCarouselPage(SimpleTopCarouselPolicy.homePage(), animate = false)
            returnSimpleListToTop()
            return
        }
        when {
            inDrawer -> closeDrawerToHome()
            wasAlreadyShowing && !inSettings -> performHomeGestureAction(homeButtonGestureSpec())
            else -> {
                drawerFolderStack.clear()
                buildHomeUi()
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 7722) {
            if (resultCode == RESULT_OK) applyNativeWallpaperImage(data)
            return
        }
        if (requestCode == REQUEST_LIVE_WALLPAPER_PREVIEW) {
            wallpaperPreviewResultPending = false
            // Demo preview adjustments are intentionally projection-only. Never commit its matched
            // accent/surface into the user's global theme when Android reports Apply.
            if (resultCode == RESULT_OK && !workspaceRepository.isDemoActive()) {
                // The picker's Home/Lock/Both choice is not exposed in the result intent. Wallpaper
                // ids are reassigned per flag on every successful set (and FLAG_LOCK reports -1
                // while no separate lock wallpaper exists), so diffing the ids captured at launch
                // against the post-apply ids identifies the applied target.
                val manager = WallpaperManager.getInstance(this)
                val target = WallpaperTargetPolicy.resolveApplyTarget(
                    baseSystemId = prefs.getInt(APPLY_BASE_SYSTEM_WALLPAPER_ID_KEY, -1),
                    baseLockId = prefs.getInt(APPLY_BASE_LOCK_WALLPAPER_ID_KEY, -1),
                    systemId = manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM),
                    lockId = manager.getWallpaperId(WallpaperManager.FLAG_LOCK)
                )
                WallpaperPreviewTransaction.commit(prefs, target)
            } else {
                WallpaperPreviewTransaction.discard(prefs)
            }
            return
        }
        if (requestCode == REQUEST_IMPORT_NOVA_BACKUP && resultCode == RESULT_OK) {
            val uri = data?.data
            if (uri == null) {
                Toast.makeText(this, "No backup file selected", Toast.LENGTH_SHORT).show()
            } else {
                previewNovaBackupImport(uri)
            }
        } else if (requestCode == REQUEST_PICK_FOLDER_ICON) {
            val folderId = pendingFolderIconId
            pendingFolderIconId = null
            val uri = data?.data
            if (resultCode == RESULT_OK && folderId != null) {
                if (uri == null) {
                    Toast.makeText(this, "No image selected", Toast.LENGTH_SHORT).show()
                } else {
                    onFolderIconPicked(folderId, uri)
                }
            }
        } else if (requestCode == REQUEST_IMPORT_FONT) {
            if (resultCode == RESULT_OK) data?.data?.let(::onFontPicked)
        } else if (requestCode == REQUEST_BIND_WIDGET) {
            val provider = pendingWidgetProvider
            val id = pendingWidgetId
            pendingWidgetProvider = null
            pendingWidgetId = -1
            if (resultCode == RESULT_OK && provider != null && id != -1) {
                finishAddWidget(id, provider)
            } else if (id != -1) {
                widgetHost.deleteAppWidgetId(id)
            }
        } else if (requestCode == REQUEST_CONFIGURE_WIDGET) {
            val provider = pendingWidgetProvider
            val id = pendingWidgetId
            pendingWidgetProvider = null
            pendingWidgetId = -1
            if (resultCode == RESULT_OK && provider != null && id != -1) {
                placeWidget(id, provider)
            } else if (id != -1) {
                widgetHost.deleteAppWidgetId(id)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun enableWallpaperWindow() {
        // Show the system wallpaper behind the launcher — same as Lawnchair/Launcher3.
        // No custom background layer; the system wallpaper IS the background.
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.decorView.setBackgroundColor(Color.TRANSPARENT)
    }


    private fun immersiveModeEnabled(): Boolean = prefs.getBoolean("immersive_mode", true)

    private fun immersiveModeSummary(): String = if (immersiveModeEnabled()) {
        "On · hide Android status bar and navigation bar"
    } else {
        "Off · show Android status bar and navigation bar"
    }

    private fun immersiveModeDisabledGestureTitles(): List<String> = homeGestureSpecs()
        .filter { it.key == "swipe_down_top_middle" }
        .map { it.title }

    private fun showImmersiveModeGestureDialog(enabled: Boolean) {
        val disabled = immersiveModeDisabledGestureTitles()
        val message = if (enabled) {
            if (disabled.isEmpty()) {
                "Immersive mode is on. No gestures are currently disabled by immersive mode."
            } else {
                "Immersive mode is on. These gestures are disabled while it stays on:\n\n" +
                    disabled.joinToString("\n") { "• $it" }
            }
        } else {
            if (disabled.isEmpty()) {
                "Immersive mode is off. No immersive-only gesture disables are configured."
            } else {
                "Immersive mode is off. These gestures are available again, but will be disabled whenever immersive mode is turned back on:\n\n" +
                    disabled.joinToString("\n") { "• $it" }
            }
        }
        showStyledInfoDialog(
            title = if (enabled) "Immersive mode on" else "Immersive mode off",
            message = message
        )
    }

    private fun showSpecialWallpaperTargetReminder() {
        val dialog = Dialog(this)
        var suppressReminder = false
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(18))
            onPalette { background = roundPanel(C_PANEL, DialogVisualContract.CORNER_RADIUS_DP) }

            addView(TextView(this@MainActivity).apply {
                text = "E.373 needs both screens"
                setTextColor(C_TEXT)
                textSize = DialogVisualContract.TITLE_SIZE_SP
                setPadding(dp(2), 0, dp(2), dp(12))
            }, LinearLayout.LayoutParams(-1, -2))

            addView(TextView(this@MainActivity).apply {
                text = "The On/Off effect only works when Elysium controls both wallpaper targets. Open the preview again and choose “Home screen and lock screen.”"
                setTextColor(C_TEXT)
                textSize = 16f
                setLineSpacing(0f, 1.12f)
                setPadding(dp(2), 0, dp(2), dp(14))
            }, LinearLayout.LayoutParams(-1, -2))

            val reminderRow = LinearLayout(this@MainActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(2), 0, dp(2), dp(14))
            }
            val check = android.widget.CheckBox(this@MainActivity).apply {
                onPalette { buttonTintList = android.content.res.ColorStateList.valueOf(C_GOLD) }
                setOnCheckedChangeListener { _, checked -> suppressReminder = checked }
            }
            reminderRow.addView(check, LinearLayout.LayoutParams(dp(42), dp(42)))
            reminderRow.addView(TextView(this@MainActivity).apply {
                text = "Don't remind me again"
                setTextColor(C_TEXT)
                textSize = 15f
                setOnClickListener { check.isChecked = !check.isChecked }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(reminderRow, LinearLayout.LayoutParams(-1, -2))

            val buttons = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            buttons.addView(TextView(this@MainActivity).apply {
                text = "Later"
                gravity = Gravity.CENTER
                setTextColor(C_TEXT)
                textSize = 15f
                onPalette { background = roundPanel(C_PANEL_SOFT, 12) }
                setOnClickListener {
                    if (suppressReminder) prefs.edit().putBoolean("wallpaper_special_target_reminder_suppressed", true).apply()
                    dialog.dismiss()
                }
            }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(6) })
            buttons.addView(TextView(this@MainActivity).apply {
                text = "Open preview"
                gravity = Gravity.CENTER
                setTextColor(C_TEXT)
                textSize = 15f
                onPalette { background = roundPanel(C_PANEL_SOFT, DialogVisualContract.BUTTON_RADIUS_DP) }
                setOnClickListener {
                    if (suppressReminder) prefs.edit().putBoolean("wallpaper_special_target_reminder_suppressed", true).apply()
                    dialog.dismiss()
                    activateElysiumLiveWallpaper()
                }
            }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(6) })
            addView(buttons, LinearLayout.LayoutParams(-1, -2))
        }

        dialog.setContentView(card)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setDimAmount(0.48f)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setLayout((resources.displayMetrics.widthPixels * 0.86f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT)
        }
    }

    /** Elysium-styled informational popup using the app-wide black/silver dialog contract. */
    private fun showStyledInfoDialog(title: String, message: String, buttonLabel: String = "OK") {
        showStyledDialog(title, message, null, buttonLabel) {}
    }

    @Suppress("DEPRECATION")
    private fun enableImmersiveMode(introVisible: Boolean = false) {
        if (FirstRunSystemUiPolicy.useImmersiveMode(introVisible, immersiveModeEnabled())) {
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            )
        } else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        }
        window.statusBarColor = Color.TRANSPARENT
        applyNavigationBarTransparency()
    }

    private fun isFirstRunIntroVisible(): Boolean = firstRunIntroView != null

    private fun buildHomeUi() {
        val buildStartedAt = android.os.SystemClock.elapsedRealtime()
        fun mark(stage: String) {
            Log.i("ElysiumPerf", "buildHomeUi $stage +${android.os.SystemClock.elapsedRealtime() - buildStartedAt}ms")
        }
        inDrawer = false
        inSettings = false
        currentSettingsTitle = ""
        favoritesBarMoveKey = null
        if (simpleModeEnabled()) {
            buildSimpleHomeUi()
            return
        }
        mark("normal-start")
        teardownSimpleUi()
        mark("simple-teardown")
        simpleFolderStack.clear()
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(42), dp(18), dp(18))
            setBackgroundColor(Color.TRANSPARENT)
        }

        val homeRoot = root

        installHomeGestureDetector(homeRoot)

        favoritesRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(2))
            clipChildren = false // a dock item mid-drag may poke past the row edge
        }
        installDockPageSwipe(favoritesRow)

        // Dock = icon row + page-indicator dots, wrapped in one glass column.
        val indicatorRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        val dockColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            onPalette { background = roundPanel(C_PANEL_SOFT, 24) }
            clipChildren = false
            addView(favoritesRow, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(indicatorRow, LinearLayout.LayoutParams(-1, dp(16)))
        }
        installDockPageSwipe(dockColumn)

        root.addView(Space(this), LinearLayout.LayoutParams(-1, 0, 1f))
        // When the dock is disabled it isn't added at all, so the weighted Space above reclaims
        // the area for the home screen.
        if (dockEnabled()) {
            dockIndicatorRow = indicatorRow
            root.addView(dockColumn, LinearLayout.LayoutParams(-1, dp(92)))
        } else {
            dockIndicatorRow = null
        }

        activeWidgetEditId = null
        exitActiveWidgetEdit = null
        homeMoveItemId = null
        val homeFrame = FrameLayout(this).apply { setBackgroundColor(Color.TRANSPARENT); clipChildren = false }
        homeFrame.addView(homeRoot, FrameLayout.LayoutParams(-1, -1))
        widgetLayer = FrameLayout(this).apply {
            // Temporary grid, drawn only while a home widget is being moved/resized.
            background = GridDrawable(
                ::widgetCols, ::widgetRows, ::widgetCellPx,
                visible = { MoveModeGridPolicy.homeWidgetGridVisible(activeWidgetEditId) }
            )
            // Off by default so empty-area touches fall through to root's gestures below; only turned on
            // while a widget is being edited, so a tap off the widget can end editing.
            setOnClickListener { exitActiveWidgetEdit?.invoke() }
            isClickable = false
            setOnDragListener { _, event ->
                val payload = event.localState as? WidgetPickerDragPayload
                    ?: return@setOnDragListener false
                when (event.action) {
                    DragEvent.ACTION_DRAG_STARTED -> true
                    DragEvent.ACTION_DRAG_ENTERED -> { isClickable = true; true }
                    DragEvent.ACTION_DROP -> {
                        val cellSize = widgetCellPx()
                        val cell = WidgetInteractionPolicy.homeDropCell(
                            event.x, event.y, cellSize, cellSize,
                            widgetCols(), widgetRows(), payload.spanColumns, payload.spanRows,
                            anchorX = payload.spanColumns * cellSize / 2f,
                            anchorY = payload.spanRows * cellSize / 2f
                        )
                        finishPickerWidgetDrop(payload, cell)
                        true
                    }
                    DragEvent.ACTION_DRAG_ENDED -> {
                        if (!event.result) {
                            pendingWidgetDropCell = null
                            isClickable = false
                        }
                        true
                    }
                    else -> true
                }
            }
        }
        homeFrame.addView(widgetLayer, FrameLayout.LayoutParams(-1, -1))
        // Icon layer sits above the widget layer: app/folder icons stay tappable, and its empty space
        // is transparent to touches so gestures and widget editing keep working through it.
        homeItemLayer = FrameLayout(this).apply {
            // Temporary grid aligned to the icon cells, drawn only while an item is in move mode.
            background = GridDrawable(
                ::homeGridCols, ::homeGridRows, ::homeGridCellPx, ::homeGridRowStepPx,
                visible = { MoveModeGridPolicy.homeIconGridVisible(homeMoveItemId) },
                offsetXPx = ::homeGridLeftPx, offsetYPx = ::homeGridTopPx
            )
            clipChildren = false
            isClickable = false
        }
        homeFrame.addView(homeItemLayer, FrameLayout.LayoutParams(-1, -1))
        // Insets are applied after the first home-grid build, which changes the measured height of
        // this layer. Rebuild from the real laid-out viewport whenever that height changes instead
        // of leaving the grid positioned from an early full-display estimate.
        var lastHomeItemLayerHeight = -1
        homeItemLayer.addOnLayoutChangeListener { _, _, _, _, bottom, _, _, _, oldBottom ->
            val laidOutHeight = bottom - homeItemLayer.top
            val oldHeight = oldBottom - homeItemLayer.top
            if (laidOutHeight > 0 && laidOutHeight != lastHomeItemLayerHeight && laidOutHeight != oldHeight) {
                lastHomeItemLayerHeight = laidOutHeight
                homeItemLayer.post { rebuildHomeItemLayer() }
            }
        }
        widgetSidebarPanel = null
        sidebarWidgetLayer = null
        if (widgetSidebarEnabled()) {
            homeFrame.addView(TextView(this).apply {
                text = "▦"
                textSize = 13f
                gravity = Gravity.CENTER
                onPalette { setTextColor(accentColor()) }
                onPalette { background = roundPanel(surfaceColor(150, 0.07f), 12) }
                setOnClickListener { openWidgetSidebar() }
            }, FrameLayout.LayoutParams(dp(24), dp(110)).apply {
                gravity = (if (widgetSidebarSide() == "left") Gravity.START else Gravity.END) or Gravity.CENTER_VERTICAL
            })
        }
        rebuildWidgetLayer()
        mark("widgets-built")

        setLauncherContent(homeFrame, debugOverlay = "home")
        mark("content-mounted")
        rebuildFavorites()
        mark("dock-built")
        enableImmersiveMode()
        mark("complete")
    }

    // ── Simple launcher mode ────────────────────────────────────────────────

    private fun simpleModeEnabled(): Boolean = prefs.getString("launcher_mode", "normal") == "simple"

    private fun returnSimpleListToTop(): Boolean {
        val hadFolder = simpleFolderStack.isNotEmpty()
        val hadSearch = ::search.isInitialized && search.text.isNotEmpty()
        if (!hadFolder && !hadSearch) return false
        simpleFolderStack.clear()
        if (::search.isInitialized) search.setText("")
        filterSimpleApps("")
        return true
    }

    private fun simpleClockSize(): SimpleClockSizePolicy =
        SimpleClockSizePolicy.fromKey(prefs.getString("simple_clock_size", null))

    /**
     * Simple mode home: digital clock, search filter, outlined-icon folders, and a plain
     * alphabetical app list over the wallpaper — no dock, drawer, widgets, or gestures. Settings lives behind a
     * long-press on the clock. Normal mode's workspace state is untouched and fully restored on
     * switch-back because this branch never reads or writes workspace-owned keys.
     */
    private fun buildSimpleHomeUi() {
        teardownSimpleUi()
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(30), dp(24), dp(12))
            setBackgroundColor(Color.TRANSPARENT)
        }

        val clockSize = simpleClockSize()
        val clock = TextView(this).apply {
            setTextColor(C_TEXT)
            typeface = globalTypeface()
            textSize = clockSize.timeSp
            // The complete time including AM/PM must stay on one centered line. At 96sp a
            // double-digit "10:36 AM" overflowed the width and wrapped AM onto a second giant
            // line, hiding the date — so never wrap: shrink within min..max instead. The
            // auto-size measurement is against the laid-out view, active typeface, and current
            // font scale, so single-digit hours stay at full size. (Framework auto-size needs
            // API 26+; below that TextViewCompat no-ops and the fixed size stands.)
            maxLines = 1
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                this,
                clockSize.minTimeSp.toInt(),
                clockSize.timeSp.toInt(),
                SimpleClockSizePolicy.AUTOSIZE_STEP_GRANULARITY_SP,
                TypedValue.COMPLEX_UNIT_SP
            )
            setShadowLayer(2.2f, 0f, 1.5f, Color.BLACK)
            gravity = Gravity.CENTER
            setOnLongClickListener { anchor ->
                showSimpleClockMenu(anchor)
                true
            }
        }
        simpleClockText = clock
        val date = TextView(this).apply {
            setTextColor(C_TEXT)
            typeface = globalTypeface()
            textSize = clockSize.dateSp
            // Match the time's outline/shadow treatment so both lines remain equally legible over
            // bright or detailed wallpaper instead of the date looking like a separate style.
            setShadowLayer(2.2f, 0f, 1.5f, Color.BLACK)
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, 0)
        }
        simpleDateText = date
        val clockContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            translationY = -dp(8).toFloat()
            setPadding(dp(18), dp(6), dp(18), dp(4))
            addView(clock, LinearLayout.LayoutParams(-1, -2))
            addView(date, LinearLayout.LayoutParams(-1, -2))
        }
        val clockPage = FrameLayout(this).apply {
            addView(clockContent, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ))
        }

        val mediaPage = buildSimpleMediaPage()
        val carousel = ViewFlipper(this).apply {
            id = View.generateViewId()
            clipChildren = false
            addView(clockPage, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(mediaPage, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            displayedChild = SimpleTopCarouselPolicy.CLOCK_PAGE
        }
        simpleTopCarousel = carousel
        simpleCarouselPage = SimpleTopCarouselPolicy.CLOCK_PAGE

        val gestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onLongPress(e: MotionEvent) {
                if (simpleCarouselPage == SimpleTopCarouselPolicy.CLOCK_PAGE) showSimpleClockMenu(clock)
            }

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
                val start = e1 ?: return false
                val deltaX = e2.x - start.x
                val deltaY = e2.y - start.y
                if (!SimpleTopCarouselPolicy.isHorizontalSwipe(deltaX, deltaY, carousel.width.toFloat())) return false
                val nextPage = SimpleTopCarouselPolicy.pageAfterSwipe(
                    simpleCarouselPage,
                    deltaX,
                    carousel.width.toFloat(),
                    deltaY
                )
                if (nextPage == simpleCarouselPage) return false
                showSimpleCarouselPage(nextPage)
                return true
            }
        })
        val carouselTouchListener = View.OnTouchListener { _, event -> gestureDetector.onTouchEvent(event) }
        // The visible clock/date are the hit target—not an invisible strip above them.
        carousel.setOnTouchListener(carouselTouchListener)
        clockPage.setOnTouchListener(carouselTouchListener)
        clockContent.setOnTouchListener(carouselTouchListener)
        clock.setOnTouchListener(carouselTouchListener)
        date.setOnTouchListener(carouselTouchListener)
        val fontScale = resources.displayMetrics.scaledDensity / resources.displayMetrics.density
        root.addView(carousel, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(clockSize.topCarouselHeightDp(fontScale))
        ))
        startSimpleMediaRefresh()

        search = EditText(this).apply {
            hint = "Search apps"
            setTextColor(C_TEXT)
            onPalette { setHintTextColor(C_GOLD) }
            textSize = 16f
            singleLine()
            onPalette { background = roundPanel(surfaceColor(190, 0.04f), 18) }
            setPadding(dp(14), 0, dp(14), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    simpleSearchRunnable?.let(mainHandler::removeCallbacks)
                    val query = s?.toString().orEmpty()
                    simpleSearchRunnable = Runnable { filterSimpleApps(query) }.also {
                        mainHandler.postDelayed(it, 120L)
                    }
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }

        val list = ListView(this).apply {
            divider = null
            dividerHeight = 0
            setSelector(android.R.color.transparent)
            isVerticalScrollBarEnabled = false
            // Rows (including folder glyphs) stay inside the panel's inset viewport instead of
            // painting over its rounded top/bottom edge. The fading edge makes scrolling content
            // feel as though it passes underneath the frame rather than stopping at a hard crop.
            clipToPadding = true
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(dp(18))
            setPadding(0, dp(6), 0, dp(10))
        }
        simpleListView = list
        simpleAdapter = object : BaseAdapter() {
            override fun getCount(): Int = simpleRows.size
            override fun getItem(position: Int): Any = simpleRows[position]
            override fun getItemId(position: Int): Long = position.toLong()
            override fun getViewTypeCount(): Int = 2
            override fun getItemViewType(position: Int): Int =
                if (simpleRows[position] is SimpleRow.Folder) 0 else 1

            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                return when (val row = simpleRows[position]) {
                    is SimpleRow.Folder -> {
                        val group = (convertView as? LinearLayout) ?: LinearLayout(parent.context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(dp(2), dp(12), dp(2), dp(12))
                            addView(ImageView(parent.context).apply {
                                layoutParams = LinearLayout.LayoutParams(dp(19), dp(19))
                            })
                            addView(TextView(parent.context).apply {
                                typeface = globalTypeface()
                                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(11), 0, 0, 0) }
                                textSize = 16.5f
                                setTextColor(C_TEXT)
                                setShadowLayer(1.6f, 0f, 1f, Color.BLACK)
                                setSingleLine(true)
                                ellipsize = TextUtils.TruncateAt.END
                            })
                        }
                        (group.getChildAt(0) as ImageView).setImageDrawable(simpleFolderIcon(parent.context))
                        (group.getChildAt(1) as TextView).text = row.name
                        group
                    }
                    is SimpleRow.App -> {
                        val rowText = (convertView as? TextView) ?: TextView(parent.context).apply {
                            typeface = globalTypeface()
                            setSingleLine(true)
                            ellipsize = TextUtils.TruncateAt.END
                        }
                        rowText.textSize = 16.5f
                        rowText.setTextColor(C_TEXT)
                        rowText.setShadowLayer(1.6f, 0f, 1f, Color.BLACK)
                        rowText.alpha = 1f
                        rowText.setPadding(dp(2), dp(13), dp(2), dp(13))
                        rowText.text = row.entry.label
                        rowText
                    }
                }
            }
        }.also { list.adapter = it }
        list.setOnItemClickListener { _, _, position, _ ->
            when (val row = simpleRows[position]) {
                is SimpleRow.Folder -> {
                    if (search?.text?.isNotBlank() == true) search?.setText("")
                    simpleFolderStack.add(row.id)
                    filterSimpleApps("")
                }
                is SimpleRow.App -> launchApp(row.entry)
            }
        }
        list.setOnItemLongClickListener { _, view, position, _ ->
            when (val row = simpleRows[position]) {
                is SimpleRow.Folder -> showSimpleFolderMenu(view, row.id)
                is SimpleRow.App -> showSimpleAppMenu(view, row.entry)
            }
            true
        }

        var simpleAlphabetRailActive = false
        lateinit var simpleAlphabetRail: FlowingAlphabetScroller
        simpleAlphabetRail = FlowingAlphabetScroller(
                context = this@MainActivity,
                accentColor = { accentColor() },
                availableLetters = {
                    simpleRows.mapNotNull { row ->
                        when (row) {
                            is SimpleRow.Folder -> row.name.firstOrNull()?.uppercaseChar()
                            is SimpleRow.App -> row.entry.label.firstOrNull()?.uppercaseChar()
                        }
                    }.filter { it in 'A'..'Z' }.toSet()
                },
                onLetterSelected = { letter ->
                    val index = simpleRows.indexOfFirst { row ->
                        val title = when (row) {
                            is SimpleRow.Folder -> row.name
                            is SimpleRow.App -> row.entry.label
                        }
                        title.firstOrNull()?.uppercaseChar() == letter
                    }
                    if (index >= 0) list.setSelection(index)
                },
                onInteractionStart = {
                    simpleAlphabetRailActive = true
                    simpleAlphabetRail.animate().cancel()
                    simpleAlphabetRail.alpha = 1f
                    list.isVerticalScrollBarEnabled = false
                    simpleRailResetSlot.clear()
                    if (!simpleRailAlphabetical) {
                        simpleRailAlphabetical = true
                        filterSimpleApps(search?.text?.toString().orEmpty())
                    }
                },
                onInteractionEnd = {
                    simpleAlphabetRailActive = false
                    scheduleSimpleDefaultOrdering()
                }
            )
        simpleAlphabetRail.onPalette { simpleAlphabetRail.invalidate() }
        list.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(view: AbsListView?, scrollState: Int) {
                if (simpleAlphabetRailActive) return
                simpleAlphabetRail.animate().cancel()
                if (scrollState == AbsListView.OnScrollListener.SCROLL_STATE_IDLE) {
                    list.isVerticalScrollBarEnabled = false
                    simpleAlphabetRail.animate().alpha(1f).setStartDelay(280L).setDuration(180L).start()
                } else {
                    // A real list scroll owns this right edge. The delayed alphabet-order reset keeps
                    // the scrollbar disabled, so its programmatic reposition cannot overlap the rail.
                    list.isVerticalScrollBarEnabled = true
                    simpleAlphabetRail.animate().alpha(0f).setStartDelay(0L).setDuration(120L).start()
                }
            }

            override fun onScroll(
                view: AbsListView?,
                firstVisibleItem: Int,
                visibleItemCount: Int,
                totalItemCount: Int
            ) = Unit
        })
        val simpleListArea = FrameLayout(this).apply {
            onPalette { background = roundPanel(surfaceColor(190, 0.04f), 18) }
            // GradientDrawable supplies the same rounded outline as the visible panel. Clip every
            // child—including folder icons and the alphabet rail—to that exact silhouette.
            clipToOutline = true
            clipChildren = true
            addView(list, FrameLayout.LayoutParams(-1, -1).apply {
                leftMargin = dp(10)
                rightMargin = dp(14)
            })
            addView(simpleAlphabetRail, FrameLayout.LayoutParams(dp(74), -1, Gravity.END))
        }

        root.addView(search, LinearLayout.LayoutParams(-1, dp(52)).apply { setMargins(0, dp(6), 0, dp(6)) })
        root.addView(simpleListArea, LinearLayout.LayoutParams(-1, 0, 1f))

        // Pinned favorites row below the list: anchored (not list-scrolled) so favorites stay
        // reachable without scrolling back to the top. Shares the normal-mode favorites bar's
        // membership (favorites_bar_items) and usage-adaptive order.
        simpleFavoritesHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        refreshSimpleFavoritesRow()
        root.addView(simpleFavoritesHost, LinearLayout.LayoutParams(-1, dp(SimpleFavoritesRowPolicy.HOST_HEIGHT_DP)).apply { setMargins(0, dp(6), 0, 0) })

        widgetSidebarPanel = null
        sidebarWidgetLayer = null
        val simpleHomeFrame = FrameLayout(this).apply {
            addView(root, FrameLayout.LayoutParams(-1, -1))
        }
        if (widgetSidebarEnabled()) {
            simpleHomeFrame.addView(TextView(this).apply {
                text = "▦"
                textSize = 13f
                gravity = Gravity.CENTER
                onPalette { setTextColor(accentColor()) }
                onPalette { background = roundPanel(surfaceColor(150, 0.07f), 12) }
                contentDescription = "Open widget sidebar"
                setOnClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                    openWidgetSidebar()
                }
            }, FrameLayout.LayoutParams(dp(24), dp(110)).apply {
                gravity = (if (widgetSidebarSide() == "left") Gravity.START else Gravity.END) or Gravity.CENTER_VERTICAL
            })
        }

        setLauncherContent(simpleHomeFrame, debugOverlay = "home")
        updateSimpleClock()
        startSimpleClockTicker()
        filterSimpleApps("")
        enableImmersiveMode()
    }

    private fun filterSimpleApps(query: String) {
        val locale = Locale.getDefault()
        val q = query.trim().lowercase(locale)
        val folders = loadFolders()
        val foldersById = folders.associateBy { it.id }
        simpleRows.clear()
        val current = simpleFolderStack.lastOrNull()?.let { foldersById[it] }
        search?.hint = current?.name ?: "Search apps"
        if (current != null && q.isBlank()) {
            // Drill-in view: the folder's direct children become the list. Nested folders stay as
            // folder rows so back navigation (simpleFolderStack) walks one level at a time.
            val childFolders = mutableListOf<FolderEntry>()
            val childApps = mutableListOf<AppEntry>()
            effectiveFolderChildKeys(current).forEach { key ->
                when {
                    key.startsWith("folder:") -> foldersById[key.removePrefix("folder:")]?.let { childFolders += it }
                    key.startsWith("app:") -> appIndex[key.removePrefix("app:")]?.let { childApps += it }
                }
            }
            childFolders.sortedBy { it.name.lowercase(locale) }
                .forEach { simpleRows += SimpleRow.Folder(it.id, it.name) }
            childApps.sortedBy { it.label.lowercase(locale) }
                .forEach { simpleRows += SimpleRow.App(it) }
        } else if (q.isBlank()) {
            val rootFolderIds = FolderRootVisibilityPolicy.rootFolderIds(
                folders.map { it.id },
                folders.map(::effectiveFolderChildKeys)
            ).toSet()
            folders.filter { it.id in rootFolderIds }
                .forEach { folder -> simpleRows += SimpleRow.Folder(folder.id, folder.name) }
            val inFolders = folders.flatMap(::effectiveFolderChildKeys)
                .filter { it.startsWith("app:") }.toSet()
            simpleRows += allApps.asSequence()
                .filter { inFolders.contains("app:${it.component.flattenToString()}").not() }
                .sortedBy { it.label.lowercase(locale) }
                .map { SimpleRow.App(it) }
        } else {
            folders.filter { it.name.lowercase(locale).contains(q) }
                .forEach { folder -> simpleRows += SimpleRow.Folder(folder.id, folder.name) }
            simpleRows += allApps.asSequence()
                .filter { it.label.lowercase(locale).contains(q) || it.packageName.lowercase(locale).contains(q) }
                .sortedBy { it.label.lowercase(locale) }
                .map { SimpleRow.App(it) }
        }
        if (simpleRailAlphabetical) {
            simpleRows.sortBy { row ->
                when (row) {
                    is SimpleRow.Folder -> row.name.lowercase(locale)
                    is SimpleRow.App -> row.entry.label.lowercase(locale)
                }
            }
        }
        simpleAdapter?.notifyDataSetChanged()
    }

    private fun scheduleSimpleDefaultOrdering() {
        val list = simpleListView ?: return
        val reset = simpleRailResetSlot.replace(Runnable {
            if (!simpleRailAlphabetical) return@Runnable
            val visibleLabel = simpleRows.getOrNull(list.firstVisiblePosition)?.let { row ->
                when (row) {
                    is SimpleRow.Folder -> row.name
                    is SimpleRow.App -> row.entry.label
                }
            }
            list.animate().alpha(0.35f).setDuration(350L).withEndAction {
                simpleRailAlphabetical = false
                filterSimpleApps(search?.text?.toString().orEmpty())
                visibleLabel?.let { label ->
                    val restoredIndex = simpleRows.indexOfFirst { row ->
                        when (row) {
                            is SimpleRow.Folder -> row.name == label
                            is SimpleRow.App -> row.entry.label == label
                        }
                    }
                    if (restoredIndex >= 0) list.setSelection(restoredIndex)
                }
                list.animate().alpha(1f).setDuration(550L).start()
            }.start()
        })
        mainHandler.postDelayed(reset, 3000L)
    }

    private fun simpleFolderIcon(context: Context): Drawable {
        val shadow = context.getDrawable(R.drawable.ic_simple_folder)!!.mutate().apply { setTint(Color.BLACK) }
        val foreground = context.getDrawable(R.drawable.ic_simple_folder)!!.mutate().apply { setTint(C_GOLD) }
        return android.graphics.drawable.LayerDrawable(arrayOf(shadow, foreground)).apply {
            // A one-pixel black underlay keeps the thin white outline visible over bright wallpaper.
            setLayerInset(0, 0, dp(1), 0, -dp(1))
        }
    }

    private fun showSimpleFolderMenu(anchor: View, folderId: String) {
        if (workspaceRepository.isDemoActive()) { showDemoLockedFeedback(); return }
        val folder = loadFolders().firstOrNull { it.id == folderId } ?: return
        showStyledMenu(anchor, listOf(
            "Rename" to {
                showStyledTextInput("Rename folder", folder.name, "Save") { newName ->
                    val clean = newName.trim()
                    if (clean.isNotEmpty() && clean != folder.name) {
                        saveFolder(folder.copy(name = clean))
                        filterSimpleApps(search?.text?.toString().orEmpty())
                    }
                }
            },
            "Remove folder" to {
                deleteFolder(folder.id)
                simpleFolderStack.removeAll { it == folder.id }
                filterSimpleApps(search?.text?.toString().orEmpty())
            }
        ))
    }

    private fun showSimpleAppMenu(anchor: View, entry: AppEntry, extraOptions: List<Pair<String, () -> Unit>> = emptyList()) {
        val key = "app:${entry.component.flattenToString()}"
        val current = loadFolders().firstOrNull { it.childKeys.contains(key) }
        val systemApp = isSystemPackage(entry.packageName)
        val options = SimpleAppActionPolicy.actions(systemApp).map { action ->
            when (action) {
                SimpleAppAction.ADD_TO_FOLDER -> "Add to folder" to { showSimpleAddToFolderMenu(anchor, entry, current?.id) }
                SimpleAppAction.TOGGLE_FAVORITE ->
                    (if (loadFavoritesBarKeys().contains(key)) "Remove from favorites" else "Add to favorites") to { toggleFavoriteBarApp(entry) }
                SimpleAppAction.APP_INFO -> "App info" to { openAppInfo(entry) }
                SimpleAppAction.UNINSTALL -> "Uninstall" to { uninstallApp(entry) }
                SimpleAppAction.DISABLE -> "Disable" to { disableApp(entry) }
            }
        }.toMutableList()
        if (current != null) {
            options.add(0, "Remove from \"${current.name}\"" to {
                saveFolder(current.copy(childKeys = current.childKeys - key))
                filterSimpleApps(search?.text?.toString().orEmpty())
            })
        }
        showStyledMenu(anchor, options + extraOptions)
    }

    private fun showSimpleAddToFolderMenu(anchor: View, entry: AppEntry, currentFolderId: String?) {
        val key = "app:${entry.component.flattenToString()}"
        val options = mutableListOf<Pair<String, () -> Unit>>()
        options += "New folder…" to {
            showStyledTextInput("New folder", "", "Create", "Folder name") { name ->
                val clean = name.trim().ifEmpty { "Folder" }
                val id = java.util.UUID.randomUUID().toString()
                saveFolder(FolderEntry(id, clean, listOf(key)))
                simpleFolderStack.add(id)
                search?.setText("")
                filterSimpleApps("")
            }
        }
        loadFolders().filter { it.id != currentFolderId }.forEach { folder ->
            options += folder.name to {
                if (folder.childKeys.contains(key).not()) {
                    saveFolder(folder.copy(childKeys = folder.childKeys + key))
                }
                filterSimpleApps(search?.text?.toString().orEmpty())
            }
        }
        showStyledMenu(anchor, options)
    }

    private fun showSimpleClockMenu(anchor: View) {
        showStyledMenu(anchor, listOf(
            "Settings" to { buildSettingsUi() },
            "Wallpaper" to { activateElysiumLiveWallpaper() },
            "Switch to normal launcher" to {
                prefs.edit().putString("launcher_mode", "normal").apply()
                buildHomeUi()
            }
        ))
    }

    /**
     * Lets horizontal swipes starting on the media card reach the carousel while taps keep flowing
     * to the view's own click handling. Claims the gesture stream only once a swipe is recognized;
     * taps and other movement return false so click/performClick and accessibility still fire.
     */
    private fun mediaCardTouchListener(): View.OnTouchListener {
        val touchSlop = android.view.ViewConfiguration.get(this).scaledTouchSlop.toFloat()
        var downX = 0f
        var downY = 0f
        var navigating = false
        return View.OnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    navigating = false
                    false
                }
                MotionEvent.ACTION_MOVE -> when {
                    navigating -> true
                    else -> {
                        val deltaX = event.x - downX
                        val deltaY = event.y - downY
                        val width = (simpleTopCarousel?.width ?: v.width).toFloat()
                        val isSwipe = SimpleTopCarouselPolicy.mediaCardGesture(deltaX, deltaY, width, touchSlop) ==
                            SimpleTopCarouselPolicy.MediaCardGesture.HORIZONTAL_SWIPE
                        val nextPage = if (isSwipe) {
                            SimpleTopCarouselPolicy.pageAfterSwipe(simpleCarouselPage, deltaX, width, deltaY)
                        } else {
                            simpleCarouselPage
                        }
                        if (nextPage != simpleCarouselPage) {
                            navigating = true
                            v.isPressed = false
                            showSimpleCarouselPage(nextPage)
                            true
                        } else {
                            false
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val consumed = navigating
                    navigating = false
                    consumed
                }
                else -> false
            }
        }
    }

    /**
     * Title viewport that fades its children out toward the left/right edges via a DST_IN mask,
     * so a scrolling long title enters and exits softly instead of clipping hard. The mask lives
     * in dispatchDraw, so touch/click behavior is untouched. Short (centered, static) titles keep
     * the fade off via [edgeFadeEnabled].
     */
    private inner class EdgeFadeFrameLayout(context: Context) : FrameLayout(context) {
        var edgeFadeEnabled = false
        private val fadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var fadeShaderWidth = -1

        override fun dispatchDraw(canvas: Canvas) {
            if (!edgeFadeEnabled || width <= 0 || height <= 0) {
                super.dispatchDraw(canvas)
                return
            }
            if (fadeShaderWidth != width) {
                val fade = dp(16).toFloat().coerceAtMost(width / 4f)
                fadePaint.shader = LinearGradient(
                    0f, 0f, width.toFloat(), 0f,
                    intArrayOf(Color.TRANSPARENT, Color.BLACK, Color.BLACK, Color.TRANSPARENT),
                    floatArrayOf(0f, fade / width, 1f - fade / width, 1f),
                    Shader.TileMode.CLAMP
                )
                fadeShaderWidth = width
            }
            val layer = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
            super.dispatchDraw(canvas)
            fadePaint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fadePaint)
            fadePaint.xfermode = null
            canvas.restoreToCount(layer)
        }
    }

    private fun buildSimpleMediaPage(preview: Boolean = false): View {
        if (preview) {
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(10), dp(14), dp(10))
                onPalette { background = roundPanel(surfaceColor(190, 0.04f), 18) }
                addView(TextView(this@MainActivity).apply {
                    text = "Now playing"
                    textSize = 15f
                    setTextColor(C_TEXT)
                    gravity = Gravity.CENTER
                })
                addView(TextView(this@MainActivity).apply {
                    text = "◀     ▶     ▶▶"
                    textSize = 18f
                    onPalette { setTextColor(C_GOLD) }
                    gravity = Gravity.CENTER
                    setPadding(0, dp(8), 0, 0)
                })
            }
        }
        fun mediaButton(iconRes: Int, action: () -> Unit) = ImageButton(this).apply {
            setImageResource(iconRes)
            onPalette { setColorFilter(C_GOLD) }
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(14), dp(14), dp(14), dp(14))
            onPalette { background = roundPanel(surfaceColor(120, 0.04f), dp(26)) }
            setOnClickListener { action() }
        }

        simpleMediaTitle = TextView(this).apply {
            text = "Nothing playing"
            textSize = 17f
            setTextColor(C_TEXT)
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            includeFontPadding = false
            setOnClickListener { refreshSimpleMedia(true); launchSimpleMediaSourceApp() }
            setOnTouchListener(mediaCardTouchListener())
        }
        val titleViewport = EdgeFadeFrameLayout(this).apply {
            clipChildren = true
            clipToPadding = true
            setOnClickListener { refreshSimpleMedia(true); launchSimpleMediaSourceApp() }
            setOnTouchListener(mediaCardTouchListener())
            addView(simpleMediaTitle, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            ))
        }
        simpleMediaTitleViewport = titleViewport
        simpleMediaTitleValue = "Nothing playing"
        simpleMediaSubtitle = TextView(this).apply {
            textSize = 13f
            setTextColor(C_MUTED)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setOnClickListener { launchSimpleMediaSourceApp() }
            setOnTouchListener(mediaCardTouchListener())
        }
        simpleMediaProgress = SeekBar(this).apply {
            max = 1000
            progress = 0
            onPalette {
                val accent = android.content.res.ColorStateList.valueOf(C_GOLD)
                progressTintList = accent
                progressBackgroundTintList = android.content.res.ColorStateList.valueOf(surfaceColor(120, 0.04f))
                thumbTintList = accent
            }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val preview = SimpleTopCarouselPolicy.seekPositionMs(progress, seekBar.max, simpleMediaDurationMs)
                        simpleMediaRemainingText?.text = SimpleTopCarouselPolicy.remainingTimeText(preview, simpleMediaDurationMs)
                    }
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) {
                    simpleMediaScrubbing = true
                }

                override fun onStopTrackingTouch(seekBar: SeekBar) {
                    val target = SimpleTopCarouselPolicy.seekPositionMs(seekBar.progress, seekBar.max, simpleMediaDurationMs)
                    if (simpleMediaDurationMs > 0L) simpleMediaController?.transportControls?.seekTo(target)
                    simpleMediaScrubbing = false
                    val retry = simpleMediaRetrySlot.replace(Runnable { refreshSimpleMedia() })
                    mainHandler.postDelayed(retry, 200L)
                }
            })
        }
        simpleMediaRemainingText = TextView(this).apply {
            textSize = 11f
            setTextColor(C_MUTED)
            gravity = Gravity.END
            includeFontPadding = false
        }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            val prev = mediaButton(android.R.drawable.ic_media_previous) { simpleMediaController?.transportControls?.skipToPrevious() }
            val play = mediaButton(android.R.drawable.ic_media_play) {
                val controller = simpleMediaController ?: return@mediaButton
                if (controller.playbackState?.state == PlaybackState.STATE_PLAYING) controller.transportControls.pause()
                else controller.transportControls.play()
                val retry = simpleMediaRetrySlot.replace(Runnable { refreshSimpleMedia() })
                mainHandler.postDelayed(retry, 150L)
            }
            simpleMediaPlayPause = play
            val next = mediaButton(android.R.drawable.ic_media_next) { simpleMediaController?.transportControls?.skipToNext() }
            addView(prev, LinearLayout.LayoutParams(dp(52), dp(52)).apply { marginEnd = dp(14) })
            addView(play, LinearLayout.LayoutParams(dp(52), dp(52)).apply { marginEnd = dp(14) })
            addView(next, LinearLayout.LayoutParams(dp(52), dp(52)))
        }
        val mediaContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(12), dp(22), dp(12))
            setOnClickListener { launchSimpleMediaSourceApp() }
            setOnTouchListener(mediaCardTouchListener())
            addView(titleViewport, LinearLayout.LayoutParams(-1, dp(22)))
            addView(simpleMediaSubtitle, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(1) })
            addView(simpleMediaProgress, LinearLayout.LayoutParams(-1, dp(24)))
            addView(simpleMediaRemainingText, LinearLayout.LayoutParams(-1, dp(14)))
            addView(controls, LinearLayout.LayoutParams(-1, dp(52)))
        }
        val artwork = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = MediaWidgetTintPolicy.albumArtBackgroundAlpha()
            visibility = View.GONE
        }
        applySimpleMediaTint()
        return FrameLayout(this).apply {
            clipToOutline = true
            setOnClickListener { launchSimpleMediaSourceApp() }
            setOnTouchListener(mediaCardTouchListener())
            addView(artwork, FrameLayout.LayoutParams(-1, -1))
            addView(mediaContent, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ))
            bindWhileAttached(mediaBindings) { state ->
                background = roundPanel(state.panel, 18)
                val show = MediaWidgetTintPolicy.showsAlbumArtBackground(state.source, state.art != null)
                artwork.setImageBitmap(if (show) state.art else null)
                artwork.visibility = if (show) View.VISIBLE else View.GONE
            }
        }
    }

    private fun showSimpleCarouselPage(page: Int, animate: Boolean = true) {
        val carousel = simpleTopCarousel ?: return
        val target = page.coerceIn(SimpleTopCarouselPolicy.CLOCK_PAGE, SimpleTopCarouselPolicy.MEDIA_PAGE)
        if (target == simpleCarouselPage) return
        if (animate) {
            val width = carousel.width.toFloat().coerceAtLeast(1f)
            val movingToMedia = target == SimpleTopCarouselPolicy.MEDIA_PAGE
            carousel.outAnimation = TranslateAnimation(0f, if (movingToMedia) -width else width, 0f, 0f).apply {
                duration = 220L
                interpolator = AccelerateDecelerateInterpolator()
            }
            carousel.inAnimation = TranslateAnimation(if (movingToMedia) width else -width, 0f, 0f, 0f).apply {
                duration = 220L
                interpolator = AccelerateDecelerateInterpolator()
            }
        } else {
            carousel.inAnimation = null
            carousel.outAnimation = null
        }
        carousel.displayedChild = target
        simpleCarouselPage = target
        if (target == SimpleTopCarouselPolicy.MEDIA_PAGE) refreshSimpleMedia()
    }

    private fun startSimpleMediaRefresh() {
        stopSimpleMediaRefresh()
        simpleMediaRefreshRunnable = object : Runnable {
            override fun run() {
                if (simpleTopCarousel == null || SimpleTopCarouselPolicy.shouldPollMedia(simpleCarouselPage)) refreshSimpleMedia()
                mainHandler.postDelayed(this, 1000L)
            }
        }.also { mainHandler.post(it) }
    }

    private fun stopSimpleMediaRefresh() {
        simpleMediaRefreshRunnable?.let(mainHandler::removeCallbacks)
        simpleMediaRefreshRunnable = null
        stopSimpleMediaTitleScroll()
        simpleMediaController = null
    }

    private fun stopSimpleMediaTitleScroll() {
        simpleMediaTitleScrollRunnable?.let(mainHandler::removeCallbacks)
        simpleMediaTitleScrollRunnable = null
        simpleMediaTitle?.animate()?.cancel()
        simpleMediaTitle?.translationX = 0f
        simpleMediaTitle?.alpha = 1f
    }

    /**
     * Long titles rest, glide left once until the final letter reaches the viewport's left edge,
     * fade out, reset to the start while invisible, fade back in, then rest before repeating.
     * Short titles stay centered and static. Edge fades on the viewport soften entry/exit.
     */
    private fun setSimpleMediaTitle(value: CharSequence?) {
        val clean = value?.toString().orEmpty().ifBlank { "Nothing playing" }
        val title = simpleMediaTitle ?: return
        val viewport = simpleMediaTitleViewport ?: return
        if (clean == simpleMediaTitleValue && title.text.toString() == clean) return
        simpleMediaTitleValue = clean
        stopSimpleMediaTitleScroll()
        title.text = clean
        title.post {
            if (title !== simpleMediaTitle || viewport !== simpleMediaTitleViewport) return@post
            val textWidth = kotlin.math.ceil(title.paint.measureText(clean)).toInt()
            val availableWidth = viewport.width.coerceAtLeast(0)
            val params = title.layoutParams as FrameLayout.LayoutParams
            if (availableWidth <= 0) {
                // Metadata can arrive before the first layout pass. Invalidate the title identity so
                // a measured retry is not suppressed by the same-title fast path.
                simpleMediaTitleValue = ""
                val retry = simpleMediaTitleRetrySlot.replace(Runnable {
                    if (title === simpleMediaTitle) setSimpleMediaTitle(clean)
                })
                mainHandler.postDelayed(retry, 120L)
                return@post
            }
            if (textWidth <= availableWidth) {
                (viewport as? EdgeFadeFrameLayout)?.edgeFadeEnabled = false
                params.width = FrameLayout.LayoutParams.WRAP_CONTENT
                params.gravity = Gravity.CENTER
                title.layoutParams = params
                return@post
            }
            (viewport as? EdgeFadeFrameLayout)?.edgeFadeEnabled = true
            params.width = textWidth
            params.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            title.layoutParams = params
            // Travel the full measured width so the trailing letter reaches the viewport's left
            // edge (hidden inside the edge fade) before the reset — not just far enough to reveal
            // the end at the right edge.
            val travel = textWidth.toFloat()
            val duration = (((travel / resources.displayMetrics.density) * 34f).toLong()).coerceIn(2_500L, 12_000L)
            val cycle = object : Runnable {
                override fun run() {
                    if (title !== simpleMediaTitle || clean != simpleMediaTitleValue) return
                    title.translationX = 0f
                    title.alpha = 1f
                    title.animate()
                        .translationX(-travel)
                        .setStartDelay(1_500L)
                        .setDuration(duration)
                        .setInterpolator(LinearInterpolator())
                        .withEndAction {
                            if (title !== simpleMediaTitle || clean != simpleMediaTitleValue) return@withEndAction
                            // Fade the tail out at the left edge, snap back while invisible, then
                            // fade back in at the rest position so the reset reads as a soft loop.
                            title.animate()
                                .alpha(0f)
                                .setStartDelay(0L)
                                .setDuration(280L)
                                .withEndAction {
                                    title.translationX = 0f
                                    title.animate()
                                        .alpha(1f)
                                        .setDuration(420L)
                                        .withEndAction {
                                            if (title === simpleMediaTitle && clean == simpleMediaTitleValue) {
                                                mainHandler.postDelayed(this, 1_200L)
                                            }
                                        }
                                        .start()
                                }
                                .start()
                        }
                        .start()
                }
            }
            simpleMediaTitleScrollRunnable = cycle
            mainHandler.post(cycle)
        }
    }

    /** Opens the app that owns the active MediaSession; fails silently when nothing can launch. */
    private fun launchSimpleMediaSourceApp() {
        val packageName = simpleMediaController?.packageName?.takeIf { it.isNotBlank() } ?: return
        val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }

    private fun refreshSimpleMedia(openAccessSettingsOnFailure: Boolean = false) {
        val manager = getSystemService(MediaSessionManager::class.java) ?: return
        val listener = ComponentName(this, SimpleMediaNotificationListener::class.java)
        val controllers = try {
            manager.getActiveSessions(listener)
        } catch (_: SecurityException) {
            simpleMediaController = null
            simpleMediaAlbumArtTint = null
            simpleMediaAlbumArtBitmap = null
            applySimpleMediaTint()
            setSimpleMediaTitle("Enable media access")
            simpleMediaSubtitle?.text = "Tap here, then allow Elysium Home"
            simpleMediaPlayPause?.setImageResource(android.R.drawable.ic_media_play)
            simpleMediaDurationMs = 0L
            simpleMediaProgress?.progress = 0
            simpleMediaProgress?.isEnabled = false
            simpleMediaRemainingText?.text = ""
            if (openAccessSettingsOnFailure) startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            return
        }
        val controller = controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: controllers.firstOrNull()
        simpleMediaController = controller
        if (controller == null) {
            simpleMediaAlbumArtTint = null
            simpleMediaAlbumArtBitmap = null
            applySimpleMediaTint()
            setSimpleMediaTitle("Nothing playing")
            simpleMediaSubtitle?.text = ""
            simpleMediaPlayPause?.setImageResource(android.R.drawable.ic_media_play)
            simpleMediaDurationMs = 0L
            simpleMediaProgress?.progress = 0
            simpleMediaProgress?.isEnabled = false
            simpleMediaRemainingText?.text = ""
            return
        }
        val metadata = controller.metadata
        setSimpleMediaTitle(metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: controller.packageName)
        simpleMediaSubtitle?.text = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: ""
        // Album-art tint source: downsample the artwork to a 16×16 grid and let the pure policy
        // reduce it. Absent/unreadable art yields null → the card falls back to wallpaper matching.
        val albumArt = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        simpleMediaAlbumArtBitmap = albumArt
        simpleMediaAlbumArtTint = runCatching {
            val art = albumArt ?: return@runCatching null
            val sampleSize = 16
            val scaled = Bitmap.createScaledBitmap(art, sampleSize, sampleSize, true)
            val pixels = IntArray(sampleSize * sampleSize)
            scaled.getPixels(pixels, 0, sampleSize, 0, 0, sampleSize, sampleSize)
            MediaWidgetTintPolicy.dominantColor(pixels)
        }.getOrNull()
        applySimpleMediaTint()
        val state = controller.playbackState
        simpleMediaPlayPause?.setImageResource(
            if (state?.state == PlaybackState.STATE_PLAYING) android.R.drawable.ic_media_pause
            else android.R.drawable.ic_media_play
        )
        val duration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val reportedPosition = state?.position ?: 0L
        val position = if (state?.state == PlaybackState.STATE_PLAYING && state.lastPositionUpdateTime > 0L) {
            reportedPosition + ((android.os.SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) * state.playbackSpeed).toLong()
        } else reportedPosition
        simpleMediaDurationMs = duration
        simpleMediaProgress?.isEnabled = duration > 0L && ((state?.actions ?: 0L) and PlaybackState.ACTION_SEEK_TO) != 0L
        if (!simpleMediaScrubbing) {
            simpleMediaProgress?.progress = if (duration > 0L) ((position.coerceIn(0L, duration) * 1000L) / duration).toInt() else 0
            simpleMediaRemainingText?.text = SimpleTopCarouselPolicy.remainingTimeText(position, duration)
        }
    }

    private fun updateSimpleClock() {
        val now = Date()
        val format = if (android.text.format.DateFormat.is24HourFormat(this)) "HH:mm" else "h:mm a"
        simpleClockText?.text = SimpleDateFormat(format, Locale.getDefault()).format(now)
        simpleDateText?.text = SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(now)
    }

    /** Re-reads wall time at minute boundaries and immediately on resume; never accumulates drift. */
    private fun startSimpleClockTicker() {
        stopSimpleClockTicker()
        val ticker = object : Runnable {
            override fun run() {
                updateSimpleClock()
                mainHandler.postDelayed(this, ClockRefreshPolicy.nextMinuteDelay(System.currentTimeMillis()))
            }
        }
        simpleClockTicker = ticker
        mainHandler.post(ticker)
    }

    private fun stopSimpleClockTicker() {
        simpleClockTicker?.let(mainHandler::removeCallbacks)
        simpleClockTicker = null
    }

    /** Cancels every recurring, delayed, animated, and view-owned task from the Simple hierarchy. */
    private fun teardownSimpleUi() {
        simpleSearchRunnable?.let(mainHandler::removeCallbacks)
        simpleSearchRunnable = null
        simpleRailResetSlot.clear()
        simpleMediaRetrySlot.clear()
        simpleMediaTitleRetrySlot.clear()
        simpleListView?.animate()?.cancel()
        stopSimpleClockTicker()
        stopSimpleMediaRefresh()
        simpleClockText = null
        simpleDateText = null
        simpleTopCarousel = null
        simpleListView = null
        simpleAdapter = null
    }

    private fun buildDrawerUi(folderId: String? = null) {
        if (folderId == null) drawerFolderStack.clear()
        inDrawer = true
        currentSettingsTitle = ""
        inSettings = false
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(28), dp(14), dp(12))
            // Keep drawer chrome readable over bright or high-contrast wallpaper, matching the
            // edge-to-edge glass backing used by Settings rather than leaving labels unprotected.
            onPalette { setBackgroundColor(surfaceColor(205, 0.05f)) }
        }

        val drawerHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val currentFolder = folderId?.let { loadFolders().firstOrNull { folder -> folder.id == it } }
        val title = TextView(this).apply {
            text = currentFolder?.name ?: "Apps"
            onPalette { setTextColor(C_GOLD) }
            textSize = 28f
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        }
        drawerHeader.addView(title, LinearLayout.LayoutParams(-1, dp(52)))

        // Blank drawer display does not need the global search projection. Refresh it after the root
        // drawer has visibly opened so index generation can never delay the first animation frame.
        // Keystrokes continue using the last valid index until this lightweight deferred refresh lands.
        search = EditText(this).apply {
            hint = "Search apps"
            setTextColor(C_TEXT)
            onPalette { setHintTextColor(C_GOLD) }
            textSize = 16f
            singleLine()
            onPalette { background = roundPanel(surfaceColor(190, 0.04f), 18) }
            setPadding(dp(14), 0, dp(14), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    drawerSearchRunnable?.let(mainHandler::removeCallbacks)
                    val query = s?.toString().orEmpty()
                    drawerSearchRunnable = Runnable { filterApps(query) }.also {
                        mainHandler.postDelayed(it, 120L)
                    }
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }

        status = TextView(this).apply {
            text = "${allApps.size} apps · long-press to pin"
            onPalette { setTextColor(C_GOLD) }
            textSize = 12.5f
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(4))
        }

        adapter = DrawerAdapter(shownItems)
        grid = GridView(this).apply {
            numColumns = if (resources.configuration.smallestScreenWidthDp >= 600) 6 else 4
            verticalSpacing = dp(10)
            horizontalSpacing = dp(10)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            clipToPadding = false
            setPadding(0, dp(8), 0, dp(8))
            setSelector(android.R.color.transparent)
            isVerticalScrollBarEnabled = false
            adapter = this@MainActivity.adapter
            setOnItemClickListener { _, _, position, _ -> openDrawerItem(shownItems[position]) }
            setOnItemLongClickListener { _, view, position, _ -> handleDrawerItemLongPress(shownItems[position], view); true }
        }

        root.addView(drawerHeader, LinearLayout.LayoutParams(-1, -2))
        buildFavoritesBarRow()?.let { root.addView(it, LinearLayout.LayoutParams(-1, dp(70)).apply { setMargins(0, 0, 0, dp(8)) }) }
        root.addView(search, LinearLayout.LayoutParams(-1, dp(52)).apply { setMargins(0, 0, 0, dp(4)) })
        root.addView(status, LinearLayout.LayoutParams(-1, -2))
        lateinit var drawerAlphabetRail: FlowingAlphabetScroller
        var drawerAlphabetRailActive = false
        var drawerGridScrolling = false
        var drawerHasOverflow = false
        drawerAlphabetRail = FlowingAlphabetScroller(
                context = this@MainActivity,
                accentColor = { accentColor() },
                availableLetters = {
                    shownItems.mapNotNull { item ->
                        when (item) {
                            is DrawerItem.App -> item.entry.label.firstOrNull()?.uppercaseChar()
                            is DrawerItem.Folder -> item.folder.name.firstOrNull()?.uppercaseChar()
                        }
                    }.filter { it in 'A'..'Z' }.toSet()
                },
                onLetterSelected = { letter ->
                    val index = shownItems.indexOfFirst { item ->
                        val title = when (item) {
                            is DrawerItem.App -> item.entry.label
                            is DrawerItem.Folder -> item.folder.name
                        }
                        title.firstOrNull()?.uppercaseChar() == letter
                    }
                    if (index >= 0) grid.smoothScrollToPosition(index)
                },
                onInteractionStart = {
                    drawerAlphabetRailActive = true
                    grid.isVerticalScrollBarEnabled = false
                    drawerRailResetRunnable?.let(grid::removeCallbacks)
                    if (!drawerRailAlphabetical) {
                        drawerRailAlphabetical = true
                        filterApps(search.text?.toString().orEmpty())
                    }
                },
                onInteractionEnd = {
                    drawerAlphabetRailActive = false
                    scheduleDrawerDefaultOrdering()
                }
            )
        drawerAlphabetRail.onPalette { drawerAlphabetRail.invalidate() }
        drawerAlphabetRail.alpha = 0f
        drawerAlphabetRail.visibility = View.INVISIBLE
        var updateDrawerOverflowRunnable: Runnable? = null
        grid.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(view: AbsListView?, scrollState: Int) {
                if (drawerAlphabetRailActive) return
                drawerGridScrolling = scrollState != AbsListView.OnScrollListener.SCROLL_STATE_IDLE
                drawerAlphabetRail.animate().cancel()
                if (!drawerHasOverflow) {
                    grid.isVerticalScrollBarEnabled = false
                    drawerAlphabetRail.alpha = 0f
                    drawerAlphabetRail.visibility = View.INVISIBLE
                } else if (drawerGridScrolling) {
                    grid.isVerticalScrollBarEnabled = true
                    drawerAlphabetRail.animate().alpha(0f).setStartDelay(0L).setDuration(120L).start()
                } else {
                    grid.isVerticalScrollBarEnabled = false
                    drawerAlphabetRail.visibility = View.VISIBLE
                    drawerAlphabetRail.animate().alpha(1f).setStartDelay(280L).setDuration(180L).start()
                }
            }

            override fun onScroll(
                view: AbsListView?,
                firstVisibleItem: Int,
                visibleItemCount: Int,
                totalItemCount: Int
            ) {
                // GridView can report an incomplete visible-item count during its first layout pass.
                // Wait until layout settles, then ask the rendered viewport whether it can actually
                // move. This avoids flashing the rail for one frame when the final row fits exactly.
                updateDrawerOverflowRunnable?.let(grid::removeCallbacks)
                updateDrawerOverflowRunnable = Runnable {
                    val hasOverflow = DrawerOverflowPolicy.hasOverflow(
                        canScrollUp = grid.canScrollVertically(-1),
                        canScrollDown = grid.canScrollVertically(1),
                    )
                    if (drawerHasOverflow == hasOverflow) return@Runnable
                    drawerHasOverflow = hasOverflow
                    grid.isVerticalScrollBarEnabled = hasOverflow && drawerGridScrolling && !drawerAlphabetRailActive
                    drawerAlphabetRail.animate().cancel()
                    if (hasOverflow && !drawerGridScrolling) {
                        drawerAlphabetRail.visibility = View.VISIBLE
                        drawerAlphabetRail.alpha = 1f
                    } else {
                        drawerAlphabetRail.alpha = 0f
                        drawerAlphabetRail.visibility = View.INVISIBLE
                    }
                }.also(grid::post)
            }
        })
        val drawerGridArea = FrameLayout(this).apply {
            addView(grid, FrameLayout.LayoutParams(-1, -1).apply { rightMargin = dp(14) })
            addView(drawerAlphabetRail, FrameLayout.LayoutParams(dp(74), -1, Gravity.END))
        }
        root.addView(drawerGridArea, LinearLayout.LayoutParams(-1, 0, 1f))

        setLauncherContent(root)
        installDrawerCloseGesture(root, { true })
        installDrawerCloseGesture(grid, { !grid.canScrollVertically(-1) }) { event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    if (drawerHasOverflow && !drawerAlphabetRailActive) grid.isVerticalScrollBarEnabled = true
                    drawerAlphabetRail.animate().cancel()
                    drawerAlphabetRail.animate().alpha(0f).setDuration(120L).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (drawerHasOverflow && !drawerGridScrolling && !drawerAlphabetRailActive) {
                        grid.isVerticalScrollBarEnabled = false
                        drawerAlphabetRail.animate().cancel()
                        drawerAlphabetRail.visibility = View.VISIBLE
                        drawerAlphabetRail.animate().alpha(1f).setStartDelay(280L).setDuration(180L).start()
                    }
                }
            }
        }
        filterApps("")
        val scopeDirection = drawerScopeTransition
        drawerScopeTransition = 0
        if (scopeDirection != 0) {
            root.alpha = 0f
            root.translationX = resources.displayMetrics.widthPixels * 0.22f * scopeDirection
            root.animate()
                .translationX(0f)
                .alpha(1f)
                .setDuration(220L)
                .start()
        } else if (folderId == null) {
            root.alpha = 0f
            root.translationY = resources.displayMetrics.heightPixels * 0.18f
            root.animate()
                .translationY(0f)
                .alpha(1f)
                .setDuration(260L)
                .start()
            mainHandler.postDelayed({
                if (inDrawer && drawerFolderStack.isEmpty()) {
                    drawerSearchIndex = buildDrawerSearchIndex()
                }
            }, 280L)
        }
        enableImmersiveMode()
    }

    private fun buildSettingsUi() {
        buildSettingsPage(
            titleText = "Settings",
            backLabel = "Done",
            onBack = { buildHomeUi() }
        ) { list ->
            // Lawnchair-style passive notice: visible only while Elysium is not the default HOME app.
            // Tapping opens Android's native default-home settings; refreshDefaultHomeBanner() hides it
            // after the role is granted. No role dialog is ever forced on launch or resume.
            if (!isElysiumDefaultHome()) {
                list.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_VERTICAL
                    onPalette { background = roundPanel(C_PANEL_SOFT, 18) }
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    addView(TextView(this@MainActivity).apply {
                        text = "Not your default launcher"
                        onPalette { setTextColor(accentColor()) }
                        textSize = 16f
                    }, LinearLayout.LayoutParams(-1, -2))
                    addView(TextView(this@MainActivity).apply {
                        text = "Tap to set Elysium as your home app in system settings"
                        setTextColor(C_MUTED)
                        textSize = 12f
                        setPadding(0, dp(3), 0, 0)
                    }, LinearLayout.LayoutParams(-1, -2))
                    setOnClickListener { openHomeSettings() }
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(8)) }
                    defaultHomeBanner = this
                })
            } else {
                defaultHomeBanner = null
            }
            list.addView(settingsRow("Launcher mode",
                if (simpleModeEnabled()) "Simple — clock and app list" else "Normal — full launcher") {
                buildLauncherModeSettingsUi()
            })
            list.addView(settingsRow("Workspaces", "${workspaceRepository.active().name} active · ${DemoShowcaseVisibility.userWorkspaceCount(workspaceRepository.list())}/5 configured") {
                buildWorkspacesSettingsUi()
            })
            list.addView(settingsRow("Sideblade", sidebladeStatusSummary()) {
                buildSidebladeSettingsUi()
            })
            list.addView(settingsRow("Home screen", "Grid, dock, and gestures") { buildHomeScreenSettingsUi() })
            list.addView(settingsRow("App drawer", "Drawer grid and app list behavior") { buildAppDrawerSettingsUi() })
            list.addView(settingsRow("Folders", "Folder style and behavior") {
                folderListReturnsToTheme = false
                buildFolderSettingsUi()
            })
            list.addView(settingsRow("Wallpaper", "Images and installed live wallpapers") {
                buildNativeWallpaperSettingsUi()
            })
            list.addView(settingsRow("T.M. Wrath", "Designs, appearance, and wallpaper settings") {
                val target = Intent().setComponent(ComponentName("com.tmwrath.tmw", "com.tmwrath.tmw.WallpaperSettingsActivity"))
                try { startActivity(target) } catch (_: Exception) { buildNativeWallpaperSettingsUi() }
            })
            list.addView(settingsRow("Theme", "Global palette, folder styles, and icons") { buildThemeSettingsUi() })
            list.addView(settingsRow("System", "Immersive mode, backup/import, reset, and refresh") { buildSystemSettingsUi() })
            list.addView(settingsRow("About", "Version, credits, and licenses") { buildAboutUi() })
        }
    }

    private fun buildLauncherModeSettingsUi() {
        buildSettingsPage("Launcher mode", onBack = { buildSettingsUi() }) { list ->
            addSettingsSection(list, "How Elysium behaves")
            list.addView(TextView(this).apply {
                text = "Simple mode replaces the home screen with a digital clock and an alphabetical app list over your wallpaper — no dock, drawer, widgets, or gestures. Hold an app to file it into a folder; tap a folder to expand it. Hold the clock to reach this menu. Your normal setup is kept and returns when you switch back."
                textSize = 13f
                setTextColor(C_MUTED)
                setPadding(dp(18), dp(8), dp(18), dp(16))
            })
            val current = prefs.getString("launcher_mode", "normal") ?: "normal"
            listOf(
                "normal" to Pair("Normal", "Dock, folders, widgets, and gestures"),
                "simple" to Pair("Simple", "Clock, search, and a plain app list")
            ).forEach { (key, option) ->
                val (title, desc) = option
                list.addView(settingsRow(title, if (key == current) "Active" else "Tap to use") {
                    if (key != current) {
                        prefs.edit().putString("launcher_mode", key).apply()
                        buildHomeUi()
                    }
                })
            }
        }
    }

    private fun buildWorkspacesSettingsUi() {
        buildSettingsPage("Workspaces", onBack = { buildSettingsUi() }) { list ->
            addSettingsSection(list, "Launcher environments")
            list.addView(TextView(this).apply {
                text = "Each workspace keeps its own home layout, widgets, widget sidebar, dock, wallpaper, and gestures. Tap to switch; hold to rename or delete."
                textSize = 13f
                setTextColor(C_MUTED)
                setPadding(dp(18), dp(8), dp(18), dp(16))
            })
            val activeId = workspaceRepository.active().id
            visibleWorkspaces().forEach { workspace ->
                val row = settingsRow(workspace.name, if (workspace.id == activeId) "Active workspace" else "Tap to switch") {
                    switchWorkspace(workspace.id)
                }
                row.setOnLongClickListener { showWorkspaceActions(workspace.id, row); true }
                list.addView(row)
            }
            val userWorkspaceCount = workspaceRepository.list().count { !workspaceRepository.isDemo(it.id) }
            if (userWorkspaceCount < 5) {
                addSettingsSection(list, "Add")
                list.addView(settingsRow("New workspace", "Create an empty independent environment") {
                    showWorkspaceNameDialog("New workspace", "Workspace ${userWorkspaceCount + 1}") { name ->
                        try {
                            val created = workspaceRepository.create(name)
                            workspaceRepository.setEditing(created.id)
                            buildWorkspacesSettingsUi()
                        } catch (_: WorkspaceLimitException) {
                            Toast.makeText(this, "Five workspace limit reached", Toast.LENGTH_SHORT).show()
                        }
                    }
                })
            }
        }
    }

    private fun showWorkspaceActions(id: String, anchor: View) {
        val workspace = workspaceRepository.list().firstOrNull { it.id == id } ?: return
        if (workspaceRepository.isDemo(id)) {
            showStyledMenu(anchor, listOf("Protected showcase" to { showDemoLockedFeedback() }))
            return
        }
        val options = mutableListOf<Pair<String, () -> Unit>>()
        options += "Rename" to {
            showWorkspaceNameDialog("Rename workspace", workspace.name) { name ->
                workspaceRepository.rename(id, name)
                buildWorkspacesSettingsUi()
            }
        }
        if (workspaceRepository.list().size > 1) {
            options += "Delete" to {
                showStyledConfirmation(
                    title = "Delete ${workspace.name}?",
                    message = "Its layout, folders, widgets, dock, wallpaper, and gestures will be removed.",
                    confirmLabel = "Delete"
                ) {
                    val wasActive = workspaceRepository.active().id == id
                    deleteWorkspaceWidgetIds(id)
                    workspaceRepository.delete(id)
                    if (wasActive) buildHomeUi() else buildWorkspacesSettingsUi()
                }
            }
        }
        showStyledMenu(anchor, options)
    }

    private fun showWorkspaceNameDialog(title: String, initial: String, onSave: (String) -> Unit) {
        showStyledTextInput(title, initial, "Save") { value -> onSave(value) }
    }

    private fun switchWorkspace(id: String) {
        if (workspaceRepository.active().id == id) { buildHomeUi(); return }
        activeWidgetEditId = null
        exitActiveWidgetEdit = null
        workspaceRepository.activate(id)
        workspaceRepository.setEditing(id)
        // Demo projects its own Sideblade availability without changing the user's global setting.
        // Reconcile the service immediately on both entry and exit so the projection cannot linger.
        syncSidebladeService()
        dockCurrentPage = 0
        favoriteKeys.clear()
        if (workspaceRepository.isDemoActive()) setDemoApps() else {
            allApps.clear()
            shownItems.clear()
            loadApps()
        }
        favoriteKeys.addAll(loadDockItemKeys().mapNotNull { key -> key.removePrefix("app:").takeIf { key.startsWith("app:") } })
        buildHomeUi()
        if (workspaceRepository.isDemoActive()) {
            showDemoWelcome()
        } else {
            Toast.makeText(this, "Switched to ${workspaceRepository.active().name}", Toast.LENGTH_SHORT).show()
        }
    }

    /** Shown exactly when entering the protected workspace, never when a locked demo action is tapped. */
    private fun showDemoWelcome() {
        val dialog = Dialog(this)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(20), dp(22), dp(18))
            onPalette { background = roundPanel(C_PANEL, DialogVisualContract.CORNER_RADIUS_DP) }
            addView(TextView(this@MainActivity).apply {
                text = "Protected showcase"
                onPalette { setTextColor(C_GOLD) }
                textSize = 21f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            })
            addView(TextView(this@MainActivity).apply {
                text = "Demo Mode resets to its curated fictional layout. Explore freely, but changes to apps, folders, dock items, and widgets aren’t saved."
                setTextColor(C_TEXT)
                textSize = 14f
                setPadding(0, dp(10), 0, dp(16))
            })
            addView(Button(this@MainActivity).apply {
                text = "Keep exploring"
                styleButton(primary = true)
                setOnClickListener { dialog.dismiss() }
            }, LinearLayout.LayoutParams(-1, dp(48)))
        }
        dialog.setContentView(card)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout((resources.displayMetrics.widthPixels * 0.86f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.86f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT)
    }

    /** A light reminder for blocked mutations; the welcome card belongs only to workspace entry. */
    private fun showDemoLockedFeedback() {
        Toast.makeText(this, "Protected showcase · changes in Demo Mode are not saved", Toast.LENGTH_SHORT).show()
    }

    private fun deleteWorkspaceWidgetIds(id: String) {
        workspaceRepository.workspaceStrings(id, "widgets_placed", "widgets_sidebar_placed").forEach { raw ->
            runCatching {
                val array = JSONArray(raw)
                for (index in 0 until array.length()) {
                    val appWidgetId = array.getJSONObject(index).optInt("appWidgetId", -1)
                    if (appWidgetId >= 0) widgetHost.deleteAppWidgetId(appWidgetId)
                }
            }
        }
    }

    private fun buildHomeScreenSettingsUi() {
        buildSettingsPage("Home screen") { list ->
            val clockSize = simpleClockSize()
            var clockSizeRow: View? = null
            clockSizeRow = settingsRow(
                "Simple clock size",
                "${clockSize.label} · time ${clockSize.timeSp.toInt()}sp · date ${clockSize.dateSp}sp",
            ) {
                showStyledMenu(
                    clockSizeRow ?: return@settingsRow,
                    SimpleClockSizePolicy.options.map { option ->
                        option.label to {
                            prefs.edit().putString("simple_clock_size", option.key).apply()
                            buildHomeScreenSettingsUi()
                        }
                    },
                )
            }
            list.addView(clockSizeRow)
            list.addView(settingsRow("Grid", "Icon grid · ${homeGridCols()} columns · ${loadHomeItems().size} items placed") {
                buildHomeGridSettingsUi()
            })
            list.addView(settingsRow("Dock", dockSummary()) {
                buildDockSettingsUi()
            })
            list.addView(settingsRow("Widget sidebar", widgetSidebarSummary()) {
                buildWidgetSidebarSettingsUi()
            })
            var mediaColorRow: View? = null
            mediaColorRow = settingsRow(
                "Media widget color",
                "${MediaWidgetTintPolicy.sourceLabel(mediaWidgetTintSource())} · background tint source",
            ) {
                showStyledMenu(
                    mediaColorRow ?: return@settingsRow,
                    listOf(
                        MediaWidgetTintPolicy.LABEL_WALLPAPER to {
                            prefs.edit().putString(MediaWidgetTintPolicy.PREF_KEY, MediaWidgetTintPolicy.SOURCE_WALLPAPER).apply()
                            applySimpleMediaTint()
                            buildHomeScreenSettingsUi()
                        },
                        MediaWidgetTintPolicy.LABEL_ALBUM_ART to {
                            prefs.edit().putString(MediaWidgetTintPolicy.PREF_KEY, MediaWidgetTintPolicy.SOURCE_ALBUM_ART).apply()
                            refreshSimpleMedia()
                            buildHomeScreenSettingsUi()
                        },
                        MediaWidgetTintPolicy.LABEL_ALBUM_ART_BACKGROUND to {
                            prefs.edit().putString(MediaWidgetTintPolicy.PREF_KEY, MediaWidgetTintPolicy.SOURCE_ALBUM_ART_BACKGROUND).apply()
                            refreshSimpleMedia()
                            buildHomeScreenSettingsUi()
                        },
                    ),
                )
            }
            list.addView(mediaColorRow)
            list.addView(settingsRow("Gestures", "Tap, swipe, edge, middle, and multi-finger gestures") {
                buildGestureSettingsUi()
            })
        }
    }

    private fun buildHomeGridSettingsUi() {
        buildSettingsPage("Home grid", onBack = { buildHomeScreenSettingsUi() }) { list ->
            // --- Live preview at top ---
            val previewWrapper = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(-1, dp(130)).apply { setMargins(0, 0, 0, dp(6)) }
                onPalette { background = roundPanel(C_PANEL_SOFT, 18) }
                setPadding(dp(8), dp(8), dp(8), dp(8))
            }
            fun updatePreview() {
                previewWrapper.removeAllViews()
                previewWrapper.addView(gridPreview(homeGridCols(), homeGridRows()))
            }
            list.addView(previewWrapper)
            updatePreview()

            addSettingsSection(list, "Grid")
            addNumberSetting(
                list,
                title = "Columns",
                subtitle = "Icon cells across the home screen",
                key = "home_grid_cols",
                defaultValue = 4,
                min = 3,
                max = 8,
                step = 1,
                suffix = " columns",
                onChange = { updatePreview() },
                onCommit = { rebuildHomeItemLayer() }
            )
            addNumberSetting(
                list,
                title = "Rows",
                subtitle = "Icon rows down the home screen · fewer rows = sparser layout",
                key = "home_grid_rows",
                defaultValue = homeGridMaxRows(),
                min = 1,
                max = homeGridMaxRows(),
                step = 1,
                suffix = " rows",
                onChange = { updatePreview() },
                onCommit = { rebuildHomeItemLayer() }
            )
            addSettingsSection(list, "Placing items")
            list.addView(TextView(this).apply {
                text = "Add apps or folders from the app drawer: long-press an item → Add to home screen. On the home screen, long-press an item to move it, remove it, or open its details. ${loadHomeItems().size} item${if (loadHomeItems().size == 1) "" else "s"} placed."
                setTextColor(C_MUTED)
                textSize = 13f
                setPadding(dp(10), dp(2), dp(10), dp(10))
            }, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun buildDockSettingsUi() {
        buildSettingsPage("Dock", onBack = { buildHomeScreenSettingsUi() }) { list ->
            addSettingsSection(list, "Visibility")
            list.addView(checkRow(
                "Show dock",
                "Persistent bottom row on the home screen · when off, the home screen reclaims the space",
                dockEnabled(),
                false
            ) { checked ->
                prefs.edit().putBoolean("dock_enabled", checked).apply()
                if (!checked) dockMoveKey = null
                rebuildHomeItemLayer()
                buildDockSettingsUi()
            })

            addSettingsSection(list, "Layout")
            addNumberSetting(
                list,
                title = "Items per dock page",
                subtitle = "Slots shown on every dock page",
                key = "dock_items_per_page",
                defaultValue = 6,
                min = 1,
                max = 10,
                step = 1,
                suffix = " items",
                onCommit = {
                    saveDockSlotKeys(loadDockSlotKeys())
                    refreshDockEditor()
                }
            )
            addNumberSetting(
                list,
                title = "Dock pages",
                subtitle = "Pages appear and disappear below as this changes",
                key = "dock_page_count",
                defaultValue = 1,
                min = 1,
                max = 5,
                step = 1,
                suffix = " pages",
                onCommit = {
                    saveDockSlotKeys(loadDockSlotKeys())
                    refreshDockEditor()
                }
            )

            addSettingsSection(list, "Edit dock")
            list.addView(TextView(this).apply {
                text = "Tap a slot to choose an app or folder. Hold an item to drag it; release outside the previews to remove it."
                setTextColor(C_MUTED)
                textSize = 13f
                setPadding(dp(8), 0, dp(8), dp(10))
            }, LinearLayout.LayoutParams(-1, -2))
            dockEditorHost = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(dockPagesEditorPanel(), LinearLayout.LayoutParams(-1, -2))
            }
            list.addView(dockEditorHost, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun refreshDockEditor() {
        val host = dockEditorHost ?: return
        host.removeAllViews()
        host.addView(dockPagesEditorPanel(), LinearLayout.LayoutParams(-1, -2))
    }

    private fun dockPagesEditorPanel(): LinearLayout {
        val slots = loadDockSlotKeys()
        val perPage = dockItemsPerPage()
        val folders = loadFolders().associateBy { it.id }
        val apps = allApps.associateBy { it.component.flattenToString() }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            repeat(dockPageCount()) { page ->
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    onPalette { background = roundPanel(surfaceColor(185, 0.06f), 22) }
                    setPadding(dp(10), dp(10), dp(10), dp(10))
                    addView(TextView(this@MainActivity).apply {
                        text = "Dock page ${page + 1}"
                        onPalette { setTextColor(C_GOLD) }
                        textSize = 13f
                        typeface = Typeface.DEFAULT_BOLD
                        setPadding(dp(4), 0, dp(4), dp(7))
                    }, LinearLayout.LayoutParams(-1, -2))
                    addView(HorizontalScrollView(this@MainActivity).apply {
                        isHorizontalScrollBarEnabled = false
                        addView(LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            repeat(perPage) { pageSlot ->
                                val index = page * perPage + pageSlot
                                val key = slots.getOrNull(index)
                                addView(LinearLayout(this@MainActivity).apply {
                                    orientation = LinearLayout.VERTICAL
                                    gravity = Gravity.CENTER
                                    addView(dockPreviewSlot(index, key, apps, folders), LinearLayout.LayoutParams(dp(76), dp(82)))
                                    setOnClickListener { showDockSlotPicker(index) }
                                    if (key != null) {
                                        setOnLongClickListener {
                                            startDragAndDrop(
                                                ClipData.newPlainText("dock-slot", index.toString()),
                                                View.DragShadowBuilder(this),
                                                index,
                                                0
                                            )
                                            true
                                        }
                                    }
                                    setOnDragListener { _, event ->
                                        when (event.action) {
                                            DragEvent.ACTION_DRAG_ENTERED -> { animate().scaleX(1.08f).scaleY(1.08f).alpha(.78f).setDuration(85).start(); true }
                                            DragEvent.ACTION_DRAG_EXITED -> { animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(85).start(); true }
                                            DragEvent.ACTION_DROP -> {
                                                alpha = 1f
                                                val from = event.localState as? Int ?: return@setOnDragListener false
                                                moveDockSlot(from, index)
                                                true
                                            }
                                            DragEvent.ACTION_DRAG_ENDED -> {
                                                animate().cancel(); scaleX=1f; scaleY=1f; alpha=1f
                                                val source = event.localState as? Int
                                                if (!event.result && source == index && key != null) removeDockSlot(index)
                                                true
                                            }
                                            else -> true
                                        }
                                    }
                                }, LinearLayout.LayoutParams(dp(84), dp(90)).apply { setMargins(dp(3), 0, dp(3), 0) })
                            }
                        }, ViewGroup.LayoutParams(-2, -2))
                    }, LinearLayout.LayoutParams(-1, -2))
                }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(10)) })
            }
        }
    }

    private fun showDockSlotPicker(slotIndex: Int) {
        val current = loadDockSlotKeys().getOrNull(slotIndex)
        val apps = allApps.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label }).map { DrawerItem.App(it) }
        val folders = loadFolders().sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }).map { DrawerItem.Folder(it) }
        val dialog = android.app.Dialog(this)
        val visible = mutableListOf<DrawerItem>()
        val pickerAdapter = DrawerAdapter(visible)
        var showingApps = true
        var query = ""

        val grid = GridView(this).apply {
            numColumns = if (resources.configuration.smallestScreenWidthDp >= 600) 6 else 4
            verticalSpacing = dp(10)
            horizontalSpacing = dp(10)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            setPadding(0, dp(8), 0, dp(12))
            clipToPadding = false
            setSelector(android.R.color.transparent)
            adapter = pickerAdapter
            setOnItemClickListener { _, _, position, _ ->
                when (val item = visible[position]) {
                    is DrawerItem.App -> setDockSlot(slotIndex, "app:${item.entry.component.flattenToString()}")
                    is DrawerItem.Folder -> setDockSlot(slotIndex, "folder:${item.folder.id}")
                }
                dialog.dismiss()
            }
        }
        lateinit var appsTab: Button
        lateinit var foldersTab: Button
        fun refreshPicker() {
            val source = if (showingApps) apps else folders
            val needle = query.trim().lowercase(Locale.getDefault())
            visible.clear()
            visible.addAll(if (needle.isBlank()) source else source.filter { item ->
                when (item) {
                    is DrawerItem.App -> "${item.entry.label} ${item.entry.packageName}".lowercase(Locale.getDefault()).contains(needle)
                    is DrawerItem.Folder -> item.folder.name.lowercase(Locale.getDefault()).contains(needle)
                }
            })
            appsTab.styleButton(showingApps)
            foldersTab.styleButton(!showingApps)
            pickerAdapter.notifyDataSetChanged()
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(12))
            onPalette { background = roundPanel(C_PANEL, 24) }
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(this@MainActivity).apply {
                    text = "Choose dock item"
                    onPalette { setTextColor(C_GOLD) }
                    textSize = 21f
                    typeface = Typeface.DEFAULT_BOLD
                }, LinearLayout.LayoutParams(0, -2, 1f))
                if (current != null) addView(Button(this@MainActivity).apply {
                    text = "Clear"
                    styleButton(false)
                    setOnClickListener { removeDockSlot(slotIndex); dialog.dismiss() }
                }, LinearLayout.LayoutParams(-2, dp(42)).apply { setMargins(dp(8), 0, 0, 0) })
                addView(Button(this@MainActivity).apply {
                    text = "×"
                    styleButton(false)
                    setOnClickListener { dialog.dismiss() }
                }, LinearLayout.LayoutParams(dp(44), dp(42)).apply { setMargins(dp(6), 0, 0, 0) })
            }, LinearLayout.LayoutParams(-1, -2))
            addView(EditText(this@MainActivity).apply {
                hint = "Search apps and folders"
                setTextColor(C_TEXT)
                setHintTextColor(C_DIM)
                singleLine()
                onPalette { background = roundPanel(C_PANEL_SOFT, 18) }
                setPadding(dp(14), 0, dp(14), 0)
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        query = s?.toString().orEmpty()
                        refreshPicker()
                    }
                    override fun afterTextChanged(s: Editable?) {}
                })
            }, LinearLayout.LayoutParams(-1, dp(50)).apply { setMargins(0, dp(12), 0, dp(10)) })
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                appsTab = Button(this@MainActivity).apply {
                    text = "Apps"
                    setOnClickListener { showingApps = true; refreshPicker() }
                }
                foldersTab = Button(this@MainActivity).apply {
                    text = "Folders"
                    setOnClickListener { showingApps = false; refreshPicker() }
                }
                addView(appsTab, LinearLayout.LayoutParams(0, dp(44), 1f).apply { setMargins(0, 0, dp(4), 0) })
                addView(foldersTab, LinearLayout.LayoutParams(0, dp(44), 1f).apply { setMargins(dp(4), 0, 0, 0) })
            }, LinearLayout.LayoutParams(-1, -2))
            addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        dialog.setContentView(content)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.setOnShowListener {
            dialog.window?.setLayout(
                (resources.displayMetrics.widthPixels * 0.94f).toInt(),
                (resources.displayMetrics.heightPixels * 0.82f).toInt()
            )
        }
        refreshPicker()
        dialog.show()
    }

    private fun setDockSlot(index: Int, key: String) {
        val slots = loadDockSlotKeys().toMutableList()
        if (index !in slots.indices) return
        val previousIndex = slots.indexOf(key)
        if (previousIndex >= 0) slots[previousIndex] = null
        slots[index] = key
        saveDockSlotKeys(slots)
        syncFavoriteKeysFromDock()
        refreshDockEditor()
    }

    private fun moveDockSlot(from: Int, to: Int) {
        val slots = loadDockSlotKeys().toMutableList()
        if (from !in slots.indices || to !in slots.indices || from == to) return
        val displaced = slots[to]
        slots[to] = slots[from]
        slots[from] = displaced
        saveDockSlotKeys(slots)
        syncFavoriteKeysFromDock()
        mainHandler.post { refreshDockEditor() }
    }

    private fun removeDockSlot(index: Int) {
        val slots = loadDockSlotKeys().toMutableList()
        if (index !in slots.indices || slots[index] == null) return
        slots[index] = null
        saveDockSlotKeys(slots)
        syncFavoriteKeysFromDock()
        mainHandler.post { refreshDockEditor() }
    }

    private fun buildDockItemSelectorUi() {
        val selected = loadDockItemKeys().toMutableList()
        fun selectedSet() = selected.toMutableSet()
        buildSettingsPage("Select dock items", onBack = { buildDockSettingsUi() }) { list ->
            addSettingsSection(list, "Arrange dock")
            list.addView(compactDockEditor(selected, editable = true), LinearLayout.LayoutParams(-1, -2).apply {
                setMargins(0, 0, 0, dp(8))
            })
            addSettingsSection(list, "Capacity")
            list.addView(TextView(this).apply {
                text = "${selected.size}/${dockCapacity()} selected · ${dockItemsPerPage()} per page × ${dockPageCount()} pages"
                setTextColor(C_MUTED)
                textSize = 13f
                setPadding(dp(8), 0, dp(8), dp(10))
            }, LinearLayout.LayoutParams(-1, -2))
            val folders = loadFolders()
            if (folders.isNotEmpty()) {
                addSettingsSection(list, "Folders")
                folders.forEach { folder ->
                    val key = "folder:${folder.id}"
                    list.addView(checkRow(folder.name, folderPreview(folder), selectedSet().contains(key), false) { checked ->
                        updateDockSelection(selected, key, checked)
                    })
                }
            }
            addSettingsSection(list, "Apps")
            allApps.forEach { app ->
                val key = "app:${app.component.flattenToString()}"
                list.addView(checkRow(app.label, app.packageName, selectedSet().contains(key), false) { checked ->
                    updateDockSelection(selected, key, checked)
                })
            }
        }
    }

    private fun updateDockSelection(selected: MutableList<String>, key: String, checked: Boolean) {
        if (checked) {
            if (!selected.contains(key)) {
                if (selected.size >= dockCapacity()) {
                    Toast.makeText(this, "Dock is full · increase items or pages first", Toast.LENGTH_SHORT).show()
                    buildDockItemSelectorUi()
                    return
                }
                selected.add(key)
            }
        } else {
            selected.remove(key)
        }
        saveDockItemKeys(selected)
        syncFavoriteKeysFromDock()
        buildDockItemSelectorUi()
    }

    private var dockEditorPreviewPage = 0

    private fun compactDockEditor(keys: List<String>, editable: Boolean): LinearLayout {
        val perPage = dockItemsPerPage()
        val pages = dockPageCount()
        dockEditorPreviewPage = dockEditorPreviewPage.coerceIn(0, pages - 1)
        val page = dockEditorPreviewPage
        val folders = loadFolders().associateBy { it.id }
        val apps = allApps.associateBy { it.component.flattenToString() }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            onPalette { background = roundPanel(surfaceColor(185, 0.06f), 22) }
            setPadding(dp(10), dp(8), dp(10), dp(10))

            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                fun navigationButton(label: String, delta: Int) = TextView(this@MainActivity).apply {
                    text = label
                    textSize = 24f
                    gravity = Gravity.CENTER
                    setTextColor(C_TEXT)
                    setOnClickListener {
                        val next = (dockEditorPreviewPage + delta).coerceIn(0, pages - 1)
                        if (next != dockEditorPreviewPage) {
                            dockEditorPreviewPage = next
                            if (editable) buildDockItemSelectorUi() else buildDockSettingsUi()
                        }
                    }
                }
                addView(navigationButton("‹", -1), LinearLayout.LayoutParams(dp(48), dp(42)))
                addView(TextView(this@MainActivity).apply {
                    text = "Page ${page + 1} of $pages  ·  ${keys.size}/${dockCapacity()} filled"
                    textSize = 13f
                    gravity = Gravity.CENTER
                    onPalette { setTextColor(C_GOLD) }
                    typeface = Typeface.DEFAULT_BOLD
                }, LinearLayout.LayoutParams(0, dp(42), 1f))
                addView(navigationButton("›", 1), LinearLayout.LayoutParams(dp(48), dp(42)))
            }, LinearLayout.LayoutParams(-1, -2))

            addView(HorizontalScrollView(this@MainActivity).apply {
                isHorizontalScrollBarEnabled = false
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    repeat(perPage) { slot ->
                        val index = page * perPage + slot
                        val key = keys.getOrNull(index)
                        addView(LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.VERTICAL
                            addView(dockPreviewSlot(index, key, apps, folders), LinearLayout.LayoutParams(dp(76), dp(82)))
                            if (editable && key != null) {
                                addView(LinearLayout(this@MainActivity).apply {
                                    gravity = Gravity.CENTER
                                    listOf("‹" to -1, "×" to 0, "›" to 1).forEach { (label, delta) ->
                                        addView(TextView(this@MainActivity).apply {
                                            text = label
                                            textSize = 18f
                                            gravity = Gravity.CENTER
                                            setTextColor(C_TEXT)
                                            setOnClickListener {
                                                when {
                                                    delta == 0 -> changeDockEditorOrder(index, null)
                                                    index + delta in keys.indices -> changeDockEditorOrder(index, index + delta)
                                                }
                                            }
                                        }, LinearLayout.LayoutParams(0, dp(36), 1f))
                                    }
                                }, LinearLayout.LayoutParams(-1, dp(36)))
                                setOnLongClickListener {
                                    startDragAndDrop(
                                        ClipData.newPlainText("dock-index", index.toString()),
                                        View.DragShadowBuilder(this),
                                        index,
                                        0
                                    )
                                    true
                                }
                            }
                            if (editable) setOnDragListener { _, event ->
                                when (event.action) {
                                    DragEvent.ACTION_DRAG_ENTERED -> { animate().scaleX(1.08f).scaleY(1.08f).alpha(.78f).setDuration(85).start(); true }
                                    DragEvent.ACTION_DRAG_EXITED -> { animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(85).start(); true }
                                    DragEvent.ACTION_DROP -> {
                                        alpha = 1f
                                        val from = event.localState as? Int ?: return@setOnDragListener false
                                        changeDockEditorOrder(from, index.coerceAtMost(keys.size))
                                        true
                                    }
                                    DragEvent.ACTION_DRAG_ENDED -> { animate().cancel(); scaleX=1f; scaleY=1f; alpha=1f; true }
                                    else -> true
                                }
                            }
                        }, LinearLayout.LayoutParams(dp(82), -2).apply { setMargins(dp(3), 0, dp(3), 0) })
                    }
                }, ViewGroup.LayoutParams(-2, -2))
            }, LinearLayout.LayoutParams(-1, -2))

            if (editable) addView(TextView(this@MainActivity).apply {
                text = "Hold and drag a card, or use ‹  ×  › for precise changes"
                textSize = 11f
                gravity = Gravity.CENTER
                setTextColor(C_MUTED)
                setPadding(0, dp(8), 0, 0)
            }, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun changeDockEditorOrder(from: Int, to: Int?) {
        val keys = loadDockItemKeys().toMutableList()
        if (from !in keys.indices) return
        val item = keys.removeAt(from)
        if (to != null) keys.add(to.coerceIn(0, keys.size), item)
        saveDockItemKeys(keys)
        syncFavoriteKeysFromDock()
        buildDockItemSelectorUi()
    }

    private fun dockPreviewPanel(keys: List<String>): LinearLayout {
        val perPage = dockItemsPerPage()
        val pages = dockPageCount()
        val folders = loadFolders().associateBy { it.id }
        val apps = allApps.associateBy { it.component.flattenToString() }

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            onPalette { background = roundPanel(surfaceColor(185, 0.06f), 22) }
            setPadding(dp(10), dp(10), dp(10), dp(10))

            addView(TextView(this@MainActivity).apply {
                text = "${keys.size}/${dockCapacity()} slots filled · ${perPage} per page"
                setTextColor(C_MUTED)
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, dp(8))
            }, LinearLayout.LayoutParams(-1, -2))

            repeat(pages) { page ->
                addView(TextView(this@MainActivity).apply {
                    text = "Dock page ${page + 1}${if (pages > 1) " of $pages" else ""}"
                    onPalette { setTextColor(C_GOLD) }
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    setPadding(dp(4), if (page == 0) 0 else dp(8), dp(4), dp(4))
                }, LinearLayout.LayoutParams(-1, -2))

                val scroller = HorizontalScrollView(this@MainActivity).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        onPalette { background = roundPanel(C_PANEL_SOFT, 20) }
                        setPadding(dp(6), dp(6), dp(6), dp(6))
                        repeat(perPage) { slot ->
                            val index = page * perPage + slot
                            val key = keys.getOrNull(index)
                            addView(dockPreviewSlot(index, key, apps, folders), LinearLayout.LayoutParams(dp(72), dp(82)).apply {
                                setMargins(dp(3), 0, dp(3), 0)
                            })
                        }
                    }, ViewGroup.LayoutParams(-2, -2))
                }
                addView(scroller, LinearLayout.LayoutParams(-1, -2))
            }
        }
    }

    private fun dockPreviewSlot(
        index: Int,
        key: String?,
        apps: Map<String, AppEntry>,
        folders: Map<String, FolderEntry>
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        onPalette { background = roundPanel(if (key == null) surfaceColor(95, 0.09f) else surfaceColor(210, 0.11f), 16) }
        setPadding(dp(4), dp(5), dp(4), dp(4))

        val label: String
        val icon: Drawable?
        when {
            key == null -> {
                label = "Empty ${index + 1}"
                icon = null
            }
            key.startsWith("app:") -> {
                val app = apps[key.removePrefix("app:")]
                label = app?.label ?: "Missing app"
                icon = app?.icon
            }
            key.startsWith("folder:") -> {
                val folder = folders[key.removePrefix("folder:")]
                label = folder?.name ?: "Missing folder"
                icon = folder?.let { folderIconDrawable(it) }
            }
            else -> {
                label = "Unknown"
                icon = null
            }
        }

        if (icon != null) {
            addView(ImageView(this@MainActivity).apply { setImageDrawable(icon) }, LinearLayout.LayoutParams(dp(34), dp(34)))
        } else {
            addView(TextView(this@MainActivity).apply {
                text = "+"
                setTextColor(C_DIM)
                textSize = 24f
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(dp(34), dp(34)))
        }

        addView(TextView(this@MainActivity).apply {
            text = label
            setTextColor(if (key == null) C_DIM else C_TEXT)
            textSize = 9.5f
            gravity = Gravity.CENTER
            maxLines = 2
        }, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun confirmResetDock(onDone: () -> Unit = { buildResetSettingsUi() }) {
        showStyledConfirmation(
            "Reset dock?",
            "This clears dock items and restores the dock to 6 items on 1 page. Apps and folders are not deleted.",
            "Reset"
        ) {
            resetDockSettings()
            Toast.makeText(this, "Dock reset", Toast.LENGTH_SHORT).show()
            onDone()
        }
    }

    private fun resetDockSettings() {
        prefs.edit()
            .remove("dock_items_ordered")
            .remove("favorites")
            .putInt("dock_items_per_page", 6)
            .putInt("dock_page_count", 1)
            .apply()
        favoriteKeys.clear()
        dockCurrentPage = 0
    }

    private fun dockSummary(): String {
        val base = "${loadDockItemKeys().size}/${dockCapacity()} items · ${dockItemsPerPage()} per page · ${dockPageCount()} page${if (dockPageCount() == 1) "" else "s"}"
        return if (dockEnabled()) base else "Hidden · $base"
    }

    private fun dockEnabled(): Boolean = if (workspaceRepository.isDemoActive()) {
        DemoCatalog.current().dockEnabled
    } else {
        prefs.getBoolean("dock_enabled", DEFAULT_DOCK_ENABLED)
    }

    private fun dockItemsPerPage(): Int = prefs.getInt("dock_items_per_page", 6).coerceIn(1, 10)

    private fun dockPageCount(): Int = prefs.getInt("dock_page_count", 1).coerceIn(1, 5)

    private fun dockCapacity(): Int = dockItemsPerPage() * dockPageCount()

    private fun loadDockSlotKeys(): List<String?> {
        if (workspaceRepository.isDemoActive()) return DemoCatalog.current().dockSlots
        val ordered = prefs.getString("dock_items_ordered", null)
        if (!ordered.isNullOrBlank()) {
            return ordered.split("\n")
                .take(dockCapacity())
                .map { raw -> raw.trim().takeUnless { it.isBlank() || it == DOCK_EMPTY_SLOT } }
                .let { slots -> slots + List((dockCapacity() - slots.size).coerceAtLeast(0)) { null } }
        }
        val legacy = (prefs.getStringSet("favorites", emptySet()) ?: emptySet())
            .filter { it.isNotBlank() }
            .map { "app:$it" }
            .distinct()
            .take(dockCapacity())
        return legacy + List(dockCapacity() - legacy.size) { null }
    }

    private fun loadDockItemKeys(): List<String> = loadDockSlotKeys().filterNotNull().distinct()

    private fun saveDockSlotKeys(slots: List<String?>) {
        if (workspaceRepository.isDemoActive()) { showDemoLockedFeedback(); return }
        val seen = mutableSetOf<String>()
        val normalized = List(dockCapacity()) { index ->
            slots.getOrNull(index)?.takeIf { key ->
                (key.startsWith("app:") || key.startsWith("folder:")) && seen.add(key)
            }
        }
        prefs.edit()
            .putString("dock_items_ordered", normalized.joinToString("\n") { it ?: DOCK_EMPTY_SLOT })
            .putStringSet("favorites", normalized.filterNotNull().mapNotNull { key ->
                key.removePrefix("app:").takeIf { key.startsWith("app:") }
            }.toSet())
            .apply()
    }

    private fun saveDockItemKeys(keys: List<String>) {
        val valid = keys.filter { it.startsWith("app:") || it.startsWith("folder:") }.distinct().take(dockCapacity())
        saveDockSlotKeys(valid)
    }

    private fun syncFavoriteKeysFromDock() {
        favoriteKeys.clear()
        favoriteKeys.addAll(loadDockItemKeys().mapNotNull { key -> key.removePrefix("app:").takeIf { key.startsWith("app:") } })
    }

    private fun favoritesBarEnabled(): Boolean = workspaceRepository.isDemoActive() || prefs.getBoolean("favorites_bar_enabled", false)

    // Key of the favorites-bar item currently in move mode (long-press → Move item), or null when idle.
    private var favoritesBarMoveKey: String? = null

    // Usage-adaptive Favorites-bar ordering (frequently-launched favorites drift left). Process-scoped
    // singleton shared with the same-process SidebladeService via the common elysium_home prefs.
    private val favoritesUsageStore by lazy { FavoritesUsageStore.get(this) }
    // The favorites order last actually shown, so onResume can apply a newly-learned order (from any
    // surface, including the Sideblade panel) only when it truly changed — and skip a needless rebuild.
    private var lastRenderedFavoritesOrder: List<String>? = null

    /**
     * The Favorites-bar item keys in the order they should be *displayed*: usage-adaptive when idle,
     * but the raw manual order while an item is being moved so the drag (which edits the manual list)
     * stays consistent and nothing reshuffles under the finger.
     */
    private fun favoritesBarDisplayKeys(): List<String> {
        val manual = loadFavoritesBarKeys()
        if (favoritesBarMoveKey != null) return manual
        val ordered = if(prefs.getBoolean("favorites_bar_manual_order",false)) manual else favoritesUsageStore.rank(manual)
        lastRenderedFavoritesOrder = ordered
        return ordered
    }

    private fun loadFavoritesBarKeys(): List<String> {
        if (workspaceRepository.isDemoActive()) return DemoCatalog.current().favoriteKeys
        val ordered = prefs.getString("favorites_bar_items", null) ?: return emptyList()
        return ordered.split("\n").map { it.trim() }.filter { it.startsWith("app:") }.distinct()
    }

    private fun saveFavoritesBarKeys(keys: List<String>) {
        prefs.edit().putString("favorites_bar_items", keys.filter { it.startsWith("app:") }.distinct().joinToString("\n")).apply()
    }

    private fun toggleFavoriteBarApp(app: AppEntry) {
        val key = "app:${app.component.flattenToString()}"
        val items = loadFavoritesBarKeys().toMutableList()
        val added = if (items.contains(key)) {
            items.remove(key)
            false
        } else {
            items.add(key)
            true
        }
        saveFavoritesBarKeys(items)
        Toast.makeText(this, if (added) "Added ${app.label} to favorites" else "Removed ${app.label} from favorites", Toast.LENGTH_SHORT).show()
        if (inDrawer) buildDrawerUi(drawerFolderStack.lastOrNull())
        else if (simpleModeEnabled() && currentSettingsTitle.isEmpty()) refreshSimpleFavoritesRow()
    }

    private fun buildGestureSettingsUi() {
        buildSettingsPage("Gestures", onBack = { buildHomeScreenSettingsUi() }) { list ->
            list.addView(settingsRow("Home screen gestures", "Tap, swipe, edge, middle, and multi-finger gestures") {
                buildHomeGestureListUi()
            })
            list.addView(settingsRow("Sideblade gestures", "Slide the global side blade inward, up, or down") {
                buildSidebladeGestureSettingsUi()
            })
        }
    }

    private fun buildSidebladeGestureSettingsUi() {
        buildSettingsPage("Sideblade gestures", onBack = { buildGestureSettingsUi() }) { list ->
            addSettingsSection(list, "Blade")
            list.addView(settingsRow("Side", sidebladeSideLabel()) {
                cycleSidebladeSide()
                syncSidebladeService()
                buildSidebladeGestureSettingsUi()
            })
            list.addView(settingsRow("Overlay service", sidebladeStatusSummary()) { buildSidebladeSettingsUi() })
            addSettingsSection(list, "Gesture actions")
            list.addView(settingsRow("Slide ${sidebladeInwardDirectionLabel()}", sidebladeGestureActionLabel("inward")) {
                buildSidebladeActionSelectorUi("inward", "Slide ${sidebladeInwardDirectionLabel()}")
            })
            list.addView(settingsRow("Slide up", sidebladeGestureActionLabel("up")) {
                buildSidebladeActionSelectorUi("up", "Slide up")
            })
            list.addView(settingsRow("Slide down", sidebladeGestureActionLabel("down")) {
                buildSidebladeActionSelectorUi("down", "Slide down")
            })
            list.addView(settingsRow("Tap blade", sidebladeGestureActionLabel("tap")) {
                buildSidebladeActionSelectorUi("tap", "Tap blade")
            })
            list.addView(settingsRow("Reset Sideblade gestures", "Default inward/tap opens the app drawer overlay") {
                resetSidebladeGestureSettings()
                syncSidebladeService()
                buildSidebladeGestureSettingsUi()
            })
        }
    }

    private fun buildSidebladeActionSelectorUi(gesture: String, title: String) {
        buildSettingsPage("$title action", onBack = { buildSidebladeGestureSettingsUi() }) { list ->
            addSettingsSection(list, "Choose action")
            sidebladeActions().forEach { action ->
                list.addView(settingsRow(action, if (action == sidebladeGestureActionLabel(gesture)) "Selected" else "Tap to select") {
                    prefs.edit().putString("sideblade_${gesture}_action", action).apply(); syncSidebladeService(); buildSidebladeGestureSettingsUi()
                })
            }
            addSettingsSection(list, "Open an app")
            list.addView(settingsRow("Choose app", gestureSelectedAppLabel(sidebladeGestureActionValue(gesture))) {
                showGestureAppPicker("Choose app") { value ->
                    prefs.edit().putString("sideblade_${gesture}_action", value).apply()
                    syncSidebladeService()
                    buildSidebladeGestureSettingsUi()
                }
            })
            addSettingsSection(list, "Switch workspace")
            visibleWorkspaces().forEach { workspace ->
                val value = GestureActionContract.workspace(workspace.id)
                list.addView(settingsRow(workspace.name, if (value == sidebladeGestureActionValue(gesture)) "Selected" else "Switch with this gesture") {
                    prefs.edit().putString("sideblade_${gesture}_action", value).apply(); syncSidebladeService(); buildSidebladeGestureSettingsUi()
                })
            }
        }
    }

    private fun buildHomeGestureListUi() {
        buildSettingsPage("Home gestures", onBack = { buildGestureSettingsUi() }) { list ->
            addSettingsSection(list, "System button")
            list.addView(homeGestureRow(homeButtonGestureSpec()))
            addSettingsSection(list, "Tap")
            homeGestureSpecs().filter { it.kind == "tap" }.forEach { spec ->
                list.addView(homeGestureRow(spec))
            }
            addSettingsSection(list, "Double tap + slide")
            homeGestureSpecs().filter { it.kind == "double_slide" }.forEach { spec ->
                list.addView(homeGestureRow(spec))
            }
            addSettingsSection(list, "Edge gestures")
            homeGestureSpecs().filter { it.key in edgeHomeGestureKeys() }.forEach { spec ->
                list.addView(homeGestureRow(spec))
            }
            addSettingsSection(list, "Single finger swipes")
            homeGestureSpecs().filter { it.kind == "swipe" && it.key !in edgeHomeGestureKeys() }.forEach { spec ->
                list.addView(homeGestureRow(spec))
            }
            addSettingsSection(list, "Two finger swipes")
            homeGestureSpecs().filter { it.kind == "two_swipe" }.forEach { spec ->
                list.addView(homeGestureRow(spec))
            }
            addSettingsSection(list, "Pinch")
            homeGestureSpecs().filter { it.kind == "pinch" }.forEach { spec ->
                list.addView(homeGestureRow(spec))
            }
            addSettingsSection(list, "Rotate")
            homeGestureSpecs().filter { it.kind == "rotate" }.forEach { spec ->
                list.addView(homeGestureRow(spec))
            }
        }
    }

    private fun buildHomeGestureEditorUi(spec: HomeGestureSpec) {
        buildSettingsPage(spec.title, onBack = { buildHomeGestureListUi() }) { list ->
            if (spec.kind == "system") {
                addSettingsSection(list, "System button")
                list.addView(TextView(this).apply {
                    text = spec.description
                    setTextColor(C_MUTED)
                    textSize = 13f
                    setPadding(dp(8), 0, dp(8), dp(10))
                }, LinearLayout.LayoutParams(-1, -2))
            } else {
                addSettingsSection(list, "Preview")
                list.addView(HomeGesturePreviewView(this, spec), LinearLayout.LayoutParams(-1, dp(250)).apply {
                    setMargins(0, 0, 0, dp(8))
                })
                addSettingsSection(list, "Activation area")
                list.addView(settingsRow("Debug zone overlay", if (homeGestureDebugZoneEnabled(spec)) "On · show this gesture's activation zone" else "Off · hide this gesture's activation zone") {
                    prefs.edit().putBoolean(homeGesturePref(spec, "debug_zone"), !homeGestureDebugZoneEnabled(spec)).apply()
                    buildHomeGestureEditorUi(spec)
                })
                list.addView(settingsRow("Location", homeGestureLocationLabel(spec)) {
                    cycleHomeGestureLocation(spec)
                    buildHomeGestureEditorUi(spec)
                })
                if (spec.key in edgeHomeGestureKeys()) {
                    addNumberSetting(
                        list,
                        title = "Distance from edge",
                        subtitle = "How far this activation patch sits in from the ${homeGestureEdgeLabel(spec)} edge",
                        key = homeGesturePref(spec, "edge_distance_dp"),
                        defaultValue = 0,
                        min = 0,
                        max = 260,
                        step = 5,
                        suffix = "dp"
                    )
                }
                if (spec.kind == "tap") {
                    addNumberSetting(
                        list,
                        title = "Activation area size",
                        subtitle = "Changes both width and height together for this tap zone",
                        key = homeGesturePref(spec, "size_dp"),
                        defaultValue = spec.defaultWidth,
                        min = 100,
                        max = 720,
                        step = 20,
                        suffix = "dp"
                    )
                } else {
                    addNumberSetting(
                        list,
                        title = "Activation area width",
                        subtitle = "Horizontal size of this gesture's activation patch",
                        key = homeGesturePref(spec, "width_dp"),
                        defaultValue = spec.defaultWidth,
                        min = 40,
                        max = 900,
                        step = 20,
                        suffix = "dp"
                    )
                    addNumberSetting(
                        list,
                        title = "Activation area height",
                        subtitle = "Vertical size of this gesture's activation patch",
                        key = homeGesturePref(spec, "height_dp"),
                        defaultValue = spec.defaultHeight,
                        min = 40,
                        max = 900,
                        step = 20,
                        suffix = "dp"
                    )
                }
                addNumberSetting(
                    list,
                    title = if (spec.kind == "tap") "Max time between taps" else "Sensitivity / swipe length",
                    subtitle = when (spec.kind) {
                        "tap" -> "Double-tap timing window. Lower is more sensitive/faster; higher allows a slower second tap."
                        "double_slide" -> "Slide distance after a first tap needed to trigger this gesture"
                        "pinch" -> "Finger distance change needed to trigger this pinch"
                        "rotate" -> "Rotation angle needed to trigger this gesture"
                        else -> "Movement length needed to trigger this gesture"
                    },
                    key = homeGesturePref(spec, "sensitivity_dp"),
                    defaultValue = spec.defaultSensitivity,
                    min = if (spec.kind == "tap") 160 else 20,
                    max = if (spec.kind == "tap") 520 else 300,
                    step = if (spec.kind == "tap") 10 else 5,
                    suffix = when (spec.kind) { "tap" -> "ms"; "rotate" -> "°"; else -> "dp" }
                )
            }
            addSettingsSection(list, "Action")
            list.addView(settingsRow("Action", homeGestureActionLabel(spec)) {
                buildHomeGestureActionSelectorUi(spec)
            })
            list.addView(settingsRow("Reset this gesture", if (spec.kind == "system") "Restore default home-button action" else "Restore ${spec.defaultLocation} · ${spec.defaultWidth}dp × ${spec.defaultHeight}dp") {
                prefs.edit()
                    .putString(homeGesturePref(spec, "location"), spec.defaultLocation)
                    .putInt(homeGesturePref(spec, "size_dp"), spec.defaultWidth)
                    .putInt(homeGesturePref(spec, "width_dp"), spec.defaultWidth)
                    .putInt(homeGesturePref(spec, "height_dp"), spec.defaultHeight)
                    .putInt(homeGesturePref(spec, "sensitivity_dp"), spec.defaultSensitivity)
                    .putInt(homeGesturePref(spec, "edge_distance_dp"), 0)
                    .putString(homeGesturePref(spec, "action"), spec.defaultAction)
                    .putBoolean(homeGesturePref(spec, "debug_zone"), true)
                    .apply()
                buildHomeGestureEditorUi(spec)
            })
        }
    }

    private fun buildDebugSettingsUi() {
        buildSettingsPage("Debug", onBack = { buildSystemSettingsUi() }) { list ->
            addSettingsSection(list, "Showcase")
            val demoEnabled = demoShowcaseEnabled()
            list.addView(settingsRow("Demo Showcase", if (demoEnabled) "On · shown in workspace choices" else "Off · hidden from workspace choices") {
                val enabled = !demoEnabled
                prefs.edit().putBoolean(DemoShowcaseVisibility.PREF_ENABLED, enabled).apply()
                val fallbackId = DemoShowcaseVisibility.fallbackWorkspaceId(
                    workspaceRepository.list(),
                    workspaceRepository.active().id,
                    enabled
                )
                if (fallbackId != null) switchWorkspace(fallbackId) else buildDebugSettingsUi()
            })
            addSettingsSection(list, "Gestures")
            list.addView(settingsRow("Debug gestures", if (debugGesturesEnabled()) "On · enabled zones visible, events recording" else "Off · no overlay or debug file writes") {
                if (debugGesturesEnabled()) {
                    val fileName = finishDebugGestureSession()
                    prefs.edit().putBoolean("debug_gestures", false).apply()
                    Toast.makeText(this, "Debug file written: $fileName", Toast.LENGTH_LONG).show()
                } else {
                    prefs.edit().putBoolean("debug_gestures", true).apply()
                    startDebugGestureSession()
                    Toast.makeText(this, "Debug gesture recording started", Toast.LENGTH_SHORT).show()
                }
                buildDebugSettingsUi()
            })
            list.addView(settingsRow("Test beep", "Play the same tone used by Debug beep actions") {
                playDebugBeep()
            })
        }
    }

    private fun buildHomeGestureActionSelectorUi(spec: HomeGestureSpec) {
        buildSettingsPage("${spec.title} action", onBack = { buildHomeGestureEditorUi(spec) }) { list ->
            addSettingsSection(list, "Choose action")
            availableHomeGestureActions(spec).forEach { action ->
                list.addView(settingsRow(action, if (action == homeGestureActionLabel(spec)) "Selected" else "Tap to select") {
                    prefs.edit().putString(homeGesturePref(spec, "action"), action).apply()
                    if (action == "Debug beep") playDebugBeep()
                    buildHomeGestureEditorUi(spec)
                })
            }
            addSettingsSection(list, "Open an app")
            list.addView(settingsRow("Choose app", gestureSelectedAppLabel(homeGestureActionValue(spec))) {
                showGestureAppPicker("Choose app") { value ->
                    prefs.edit().putString(homeGesturePref(spec, "action"), value).apply()
                    buildHomeGestureEditorUi(spec)
                }
            })
            addSettingsSection(list, "Switch workspace")
            visibleWorkspaces().forEach { workspace ->
                val value = GestureActionContract.workspace(workspace.id)
                list.addView(settingsRow(workspace.name, if (value == homeGestureActionValue(spec)) "Selected" else "Switch with this gesture") {
                    prefs.edit().putString(homeGesturePref(spec, "action"), value).apply(); buildHomeGestureEditorUi(spec)
                })
            }
            if (!debugGesturesEnabled()) {
                addSettingsSection(list, "Debug actions hidden")
                list.addView(settingsRow("Enable debug gestures", "System → Debug → Debug gestures") {
                    prefs.edit().putBoolean("debug_gestures", true).apply()
                    buildHomeGestureActionSelectorUi(spec)
                })
            }
        }
    }

    private fun gestureSelectedAppLabel(value: String): String {
        val component = GestureActionContract.appComponent(value) ?: return "Tap to select an app"
        return appIndex[component]?.let { "Selected · ${it.label}" }
            ?: "Selected app unavailable"
    }

    /** Searchable icon grid matching Folder Studio's app selector, opened only from Choose app. */
    private fun showGestureAppPicker(title: String, onSelected: (String) -> Unit) {
        val indexedApps = allApps.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
            .map { it to "${it.label} ${it.packageName}".lowercase(Locale.getDefault()) }
        val visible = indexedApps.map { it.first }.toMutableList()
        var query = ""
        val dialog = Dialog(this)
        val pickerAdapter = object : BaseAdapter() {
            override fun getCount(): Int = visible.size
            override fun getItem(position: Int): AppEntry = visible[position]
            override fun getItemId(position: Int): Long = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val tile = (convertView as? LinearLayout) ?: LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(6), dp(8), dp(6), dp(5))
                    addView(ImageView(this@MainActivity).apply { id = generatedIconViewId }, LinearLayout.LayoutParams(dp(44), dp(44)))
                    addView(TextView(this@MainActivity).apply {
                        id = generatedLabelViewId; setTextColor(C_TEXT); textSize = 11f; gravity = Gravity.CENTER; maxLines = 2
                    }, LinearLayout.LayoutParams(-1, dp(38)))
                }
                val app = visible[position]
                tile.findViewById<ImageView>(generatedIconViewId).setImageDrawable(app.icon)
                tile.findViewById<TextView>(generatedLabelViewId).text = app.label
                tile.background = GradientDrawable().apply {
                    setColor(C_PANEL_SOFT); cornerRadius = dp(18).toFloat(); setStroke(dp(1), C_STROKE)
                }
                return tile
            }
        }
        fun refresh() {
            val needle = query.trim().lowercase(Locale.getDefault())
            visible.clear()
            visible.addAll(if (needle.isBlank()) indexedApps.map { it.first } else indexedApps.filter { it.second.contains(needle) }.map { it.first })
            pickerAdapter.notifyDataSetChanged()
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            onPalette { background = roundPanel(C_PANEL, 24) }
            addView(TextView(this@MainActivity).apply {
                text = title; setTextColor(C_TEXT); textSize = 20f; setTypeface(typeface, Typeface.BOLD); setPadding(dp(4), 0, dp(4), dp(10))
            })
            addView(EditText(this@MainActivity).apply {
                hint = "Search apps"; setTextColor(C_TEXT); setHintTextColor(C_DIM); singleLine()
                onPalette { background = roundPanel(C_PANEL_SOFT, 18); setPadding(dp(14), 0, dp(14), 0) }
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { query = s?.toString().orEmpty(); refresh() }
                    override fun afterTextChanged(s: Editable?) = Unit
                })
            }, LinearLayout.LayoutParams(-1, dp(50)).apply { setMargins(0, 0, 0, dp(10)) })
            addView(GridView(this@MainActivity).apply {
                numColumns = if (resources.configuration.smallestScreenWidthDp >= 600) 6 else 4
                verticalSpacing = dp(10); horizontalSpacing = dp(10); stretchMode = GridView.STRETCH_COLUMN_WIDTH
                setPadding(0, dp(8), 0, dp(8)); clipToPadding = false; setSelector(android.R.color.transparent)
                adapter = pickerAdapter
                setOnItemClickListener { _, _, position, _ ->
                    val app = visible[position]
                    dialog.dismiss()
                    onSelected(GestureActionContract.app(app.component.flattenToString()))
                }
            }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(Button(this@MainActivity).apply {
                text = "Cancel"; styleButton(false); setOnClickListener { dialog.dismiss() }
            }, LinearLayout.LayoutParams(-1, dp(46)).apply { setMargins(0, dp(8), 0, 0) })
        }
        dialog.setContentView(panel)
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        dialog.setOnShowListener {
            dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.94f).toInt(), (resources.displayMetrics.heightPixels * 0.82f).toInt())
            applyTypefaceRecursively(panel, globalTypeface())
        }
        refresh()
        dialog.show()
    }

    private fun buildAppDrawerSettingsUi() {
        buildSettingsPage("App drawer") { list ->
            list.addView(settingsRow("Grid", "Drawer columns, spacing, and labels") {
                showSettingsPlaceholder("App drawer > Grid")
            })
            val hiddenApps = prefs.getStringSet(AppVisibilityPolicy.PREF_HIDDEN_APPS, emptySet()) ?: emptySet()
            list.addView(settingsRow(
                "Hidden apps",
                AppVisibilityPolicy.summary(hiddenApps.size)
            ) { buildHiddenAppsSettingsUi() })
            list.addView(checkRow(
                "Favorites bar",
                "Show favorited apps in a bar at the top of folders and Sideblade",
                favoritesBarEnabled(),
                false
            ) { checked ->
                prefs.edit().putBoolean("favorites_bar_enabled", checked).apply()
            })
            list.addView(settingsRow(
                "Reset learned Favorites order",
                "Clear usage learning and restore your manual favorites order"
            ) { confirmResetFavoritesUsage() })
        }
    }

    /** Dedicated Elysium settings page for app hiding: the apps currently hidden sit at the
     *  top, an accent divider separates them from the full app list below, and toggling any
     *  row applies immediately (drawer/search/folder/Sideblade all read the same pref). */
    private fun buildHiddenAppsSettingsUi() {
        buildSettingsPage("Hidden apps", onBack = { buildAppDrawerSettingsUi() }, retainScroll = true) { list ->
            val hiddenKeys = prefs.getStringSet(AppVisibilityPolicy.PREF_HIDDEN_APPS, emptySet()) ?: emptySet()
            val (hiddenApps, visibleApps) = AppVisibilityPolicy.partitionForPicker(
                allApps, hiddenKeys,
                componentKey = { it.component.flattenToString() },
                label = { it.label }
            )
            addSettingsSection(list, "Currently hidden")
            if (hiddenApps.isEmpty()) {
                list.addView(TextView(this).apply {
                    text = "No apps hidden"
                    setTextColor(C_MUTED)
                    textSize = 13f
                    setPadding(dp(14), dp(6), dp(14), dp(6))
                }, LinearLayout.LayoutParams(-1, -2))
            } else {
                hiddenApps.forEach { app -> list.addView(hiddenAppRow(app, isHidden = true)) }
            }
            list.addView(View(this).apply {
                onPalette { setBackgroundColor(accentColor()) }
            }, LinearLayout.LayoutParams(-1, dp(1)).apply { setMargins(dp(8), dp(12), dp(8), dp(4)) })
            addSettingsSection(list, "All apps")
            visibleApps.forEach { app -> list.addView(hiddenAppRow(app, isHidden = false)) }
        }
    }

    /** Row for the Hidden apps page: icon, label, package, and a checkbox whose checked state
     *  means "hidden" — mirroring checkRow's layout with the app icon added. */
    private fun hiddenAppRow(app: AppEntry, isHidden: Boolean): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(8), dp(10), dp(8))
        onPalette { background = roundPanel(C_PANEL_SOFT, 16) }
        addView(ImageView(this@MainActivity).apply {
            setImageDrawable(app.icon); bindWhileAttached(paletteBindings) { invalidate() }
        }, LinearLayout.LayoutParams(dp(32), dp(32)).apply { setMargins(0, 0, dp(10), 0) })
        val textBox = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        textBox.addView(TextView(this@MainActivity).apply {
            text = app.label
            setTextColor(C_TEXT)
            textSize = 15f
            maxLines = 1
        })
        textBox.addView(TextView(this@MainActivity).apply {
            text = app.packageName
            setTextColor(C_MUTED)
            textSize = 12f
            maxLines = 1
        })
        addView(textBox, LinearLayout.LayoutParams(0, -2, 1f))
        val toggle = CheckBox(this@MainActivity).apply {
            isChecked = isHidden
            onPalette { buttonTintList = android.content.res.ColorStateList.valueOf(accentColor()) }
            setOnCheckedChangeListener { _, checked -> setAppHidden(app, checked) }
        }
        addView(toggle, LinearLayout.LayoutParams(dp(54), dp(48)))
        setOnClickListener { toggle.performClick() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(8)) }
    }

    private fun setAppHidden(app: AppEntry, hidden: Boolean) {
        val componentKey = app.component.flattenToString()
        val updated = (prefs.getStringSet(AppVisibilityPolicy.PREF_HIDDEN_APPS, emptySet()) ?: emptySet()).toMutableSet()
        if (hidden) {
            updated += componentKey
        } else {
            updated -= componentKey
            updated -= app.packageName
        }
        prefs.edit().putStringSet(AppVisibilityPolicy.PREF_HIDDEN_APPS, updated).apply()
        loadApps()
        buildHiddenAppsSettingsUi()
    }

    /** Confirms, then clears only the learned launch counts — favorites membership and the manual
     *  order are untouched, so the bar snaps straight back to the arrangement you set by hand. */
    private fun confirmResetFavoritesUsage() {
        showStyledConfirmation(
            "Reset learned order?",
            "This clears how often each favorite has been opened and restores your manual favorites order. Your favorites themselves are not changed.",
            "Reset"
        ) {
            favoritesUsageStore.reset()
            lastRenderedFavoritesOrder = null
            refreshFavoritesBarSurfaces()
            Toast.makeText(this, "Learned favorites order reset", Toast.LENGTH_SHORT).show()
        }
    }

    private fun buildFolderSettingsUi() {
        buildSettingsPage("Folders", onBack = {
            if (folderListReturnsToTheme) buildThemeSettingsUi() else buildSettingsUi()
        }) { list ->
            list.addView(settingsRow("+ New folder", "Create a drawer folder") {
                openFolderStudio(null)
            })
            list.addView(settingsRow("Smart app organizer", "Review categories, link folders, and sort installed apps") {
                buildSmartOrganizerUi()
            })
            // Bundle presets — creates multiple folders at once
            val installedRefs = allApps.map { InstalledAppRef(it.label, it.packageName, it.component.flattenToString()) }
            val availableBundles = FolderAppPresets.BUNDLES.mapNotNull { bundle ->
                val resolvedMembers = FolderAppPresets.resolveBundleWithKeys(bundle, installedRefs)
                if (resolvedMembers.isEmpty()) null else bundle to resolvedMembers
            }
            if (availableBundles.isNotEmpty()) {
                addSettingsSection(list, "Quick create (bundles)")
                availableBundles.forEach { (bundle, resolvedMembers) ->
                    val totalApps = resolvedMembers.sumOf { it.second.size }
                    list.addView(settingsRow(
                        bundle.name,
                        "Creates ${resolvedMembers.size} folders · $totalApps apps total"
                    ) {
                        // Create all folders from this bundle, respecting parent-child relationships
                        val createdNames = mutableListOf<String>()
                        val presetIdToFolderId = mutableMapOf<String, String>()
                        
                        // First pass: create parent folders (those without parentPresetId)
                        resolvedMembers.filter { it.first.parentPresetId == null }.forEach { (preset, keys) ->
                            val id = UUID.randomUUID().toString()
                            val folder = FolderEntry(id, preset.name, keys)
                            saveFolder(folder)
                            folderStudioStore.saveState(
                                FolderStudioState(
                                    folderId = id,
                                    pinnedKeys = keys,
                                    style = FolderStyleConfig.DEFAULT.copy(showAppPreviewGrid = false)
                                )
                            )
                            presetIdToFolderId[preset.id] = id
                            createdNames.add(preset.name)
                        }
                        
                        // Second pass: create child folders and nest them inside parents
                        resolvedMembers.filter { it.first.parentPresetId != null }.forEach { (preset, keys) ->
                            val parentId = presetIdToFolderId[preset.parentPresetId]
                            if (parentId != null) {
                                val id = UUID.randomUUID().toString()
                                val childKey = "folder:$id"
                                // Add this child folder reference to the parent's children
                                val parentFolder = loadFolders().find { it.id == parentId }
                                if (parentFolder != null) {
                                    val updatedParent = parentFolder.copy(
                                        childKeys = parentFolder.childKeys + childKey
                                    )
                                    saveFolder(updatedParent)
                                    folderStudioStore.addPinnedKey(parentId, childKey, updatedParent.childKeys)
                                }
                                // Create the child folder
                                val folder = FolderEntry(id, preset.name, keys)
                                saveFolder(folder)
                                folderStudioStore.saveState(
                                    FolderStudioState(
                                        folderId = id,
                                        pinnedKeys = keys,
                                        style = FolderStyleConfig.DEFAULT.copy(showAppPreviewGrid = false)
                                    )
                                )
                                createdNames.add("${preset.name} (in ${preset.parentPresetId})")
                            }
                        }
                        
                        Toast.makeText(this, "Created ${createdNames.joinToString(", ")}", Toast.LENGTH_LONG).show()
                        buildFolderSettingsUi()
                    })
                }
            }
            // Individual presets — tap to create a single folder
            val availablePresets = FolderAppPresets.SHOWABLE.mapNotNull { preset ->
                val keys = FolderAppPresets.resolveKeys(preset, installedRefs)
                if (keys.isEmpty()) null else preset to keys
            }
            if (availablePresets.isNotEmpty()) {
                addSettingsSection(list, "Quick create (single)")
                availablePresets.forEach { (preset, keys) ->
                    list.addView(settingsRow(
                        preset.name,
                        "${keys.size} apps · ${preset.blurb}"
                    ) {
                        // Create folder immediately with resolved preset apps
                        val id = UUID.randomUUID().toString()
                        val folder = FolderEntry(id, preset.name, keys)
                        saveFolder(folder)
                        // Also save a default FolderStudioState so the folder has style metadata
                        folderStudioStore.saveState(FolderStudioState(folderId = id, pinnedKeys = keys))
                        Toast.makeText(this, "Created ${preset.name}", Toast.LENGTH_SHORT).show()
                        buildFolderSettingsUi()
                    })
                }
            }
            val folders = loadFolders()
            if (folders.isEmpty()) {
                list.addView(TextView(this).apply {
                    text = "No folders yet · tap New folder to start nesting the chaos"
                    setTextColor(C_MUTED)
                    textSize = 13f
                    gravity = Gravity.CENTER
                    setPadding(dp(10), dp(18), dp(10), dp(18))
                }, LinearLayout.LayoutParams(-1, -2))
            } else {
                addSettingsSection(list, "Folders")
                val columns = FolderSettingsGridPolicy.columnsForWidthDp(resources.configuration.screenWidthDp)
                val folderGrid = GridLayout(this).apply {
                    columnCount = columns
                    alignmentMode = GridLayout.ALIGN_BOUNDS
                    useDefaultMargins = false
                }
                folders.forEachIndexed { index, folder ->
                    folderGrid.addView(folderSettingsTile(folder), GridLayout.LayoutParams().apply {
                        width = 0
                        height = dp(142)
                        columnSpec = GridLayout.spec(index % columns, 1f)
                        rowSpec = GridLayout.spec(index / columns)
                        setMargins(dp(4), dp(4), dp(4), dp(4))
                    })
                }
                list.addView(folderGrid, LinearLayout.LayoutParams(-1, -2))
                addSettingsSection(list, "Reset")
                list.addView(settingsRow(
                    "Reset folders",
                    "Delete all ${folders.size} folders in this workspace · apps stay installed"
                ) { confirmResetFolders(folders.size) })
            }
        }
    }

    /** Review is non-destructive: only Apply changes folder memberships. Corrections are workspace-local. */
    private fun buildSmartOrganizerUi() {
        if (workspaceRepository.isDemoActive()) { showDemoLockedFeedback(); return }
        val apps = drawerVisibleApps().sortedBy { it.label.lowercase() }
        val folders = loadFolders()
        val matches = apps.associateWith { app ->
            SmartAppOrganizer.classify(app.packageName, app.label, app.category,
                prefs.getString("smart_organizer_correction_${app.packageName}", null))
        }
        val groups = apps.groupBy { matches.getValue(it).category }
        buildSettingsPage("Smart app organizer", onBack = { buildFolderSettingsUi() }) { list ->
            list.addView(TextView(this).apply {
                text = "Offline sorting using Android categories and app-name hints—not a known-app list. Uncertain apps go to Needs review. Tap an app to correct its category. Corrections and folder links are remembered. Hidden apps are excluded; existing manual memberships and nested folders are preserved. Run Apply again after installing new apps."
                setTextColor(C_MUTED); textSize = 13f; setPadding(dp(10), dp(8), dp(10), dp(14))
            })
            list.addView(settingsRow("Apply organization", "${apps.size} apps · ${groups["Needs review"]?.size ?: 0} need review · preview destinations below") {
                AlertDialog.Builder(this).setTitle("Apply organization?")
                    .setMessage("Create or update the linked folders using this review. Existing manual items stay in place; only previous organizer-owned memberships are replaced.")
                    .setPositiveButton("Apply") { _, _ ->
                        applySmartOrganization(groups)
                        buildSmartOrganizerUi()
                    }.setNegativeButton("Cancel", null).show()
            })
            SmartAppOrganizer.categories.filter { groups.containsKey(it) }.forEach { category ->
                val members = groups.getValue(category)
                addSettingsSection(list, "$category · ${members.size}")
                val linkKey = "smart_organizer_link_$category"
                val target = folders.firstOrNull { it.id == prefs.getString(linkKey, null) }
                list.addView(settingsRow("Folder: ${target?.name ?: "New $category folder"}", "Tap to link this category to an existing folder") {
                    val labels = arrayOf("Create new $category folder") + folders.map { it.name }.toTypedArray()
                    AlertDialog.Builder(this).setTitle("$category destination").setItems(labels) { _, index ->
                        val editor = prefs.edit()
                        if (index == 0) editor.remove(linkKey) else editor.putString(linkKey, folders[index - 1].id)
                        editor.apply(); buildSmartOrganizerUi()
                    }.setNegativeButton("Cancel", null).show()
                })
                members.forEach { app ->
                    list.addView(settingsRow(app.label, "${matches.getValue(app).reason} · ${app.packageName}") {
                        val choices = listOf("Automatic (clear correction)") + SmartAppOrganizer.categories
                        AlertDialog.Builder(this).setTitle("Category for ${app.label}")
                            .setItems(choices.toTypedArray()) { _, index ->
                                val key = "smart_organizer_correction_${app.packageName}"
                                val editor = prefs.edit()
                                if (index == 0) editor.remove(key) else editor.putString(key, choices[index])
                                editor.apply(); buildSmartOrganizerUi()
                            }.setNegativeButton("Cancel", null).show()
                    })
                }
            }
        }
    }

    private fun applySmartOrganization(groups: Map<String, List<AppEntry>>) {
        if (workspaceRepository.isDemoActive()) { showDemoLockedFeedback(); return }
        val assignments = mutableMapOf<String, MutableList<String>>()
        groups.forEach { (category, members) ->
            val linkKey = "smart_organizer_link_$category"
            val linkedId = prefs.getString(linkKey, null)
            val folder = loadFolders().firstOrNull { it.id == linkedId } ?: FolderEntry(UUID.randomUUID().toString(), category, emptyList()).also {
                saveFolder(it)
                prefs.edit().putString(linkKey, it.id).apply()
            }
            assignments.getOrPut(folder.id) { mutableListOf() }.addAll(members.map { "app:${it.component.flattenToString()}" })
        }
        loadFolders().forEach { folder ->
            val managedKey = "smart_organizer_managed_${folder.id}"
            val old = prefs.getStringSet(managedKey, emptySet()) ?: emptySet()
            if (old.isNotEmpty() || assignments.containsKey(folder.id)) {
                val state = folderStudioStore.loadState(folder.id, folder.childKeys)
                val existing = (folder.childKeys + state.pinnedKeys).distinct()
                val manual = existing.filterNot { it in old }.toSet()
                val assigned = assignments[folder.id].orEmpty().filterNot { it in state.excludedKeys }
                val merged = SmartAppOrganizer.merge(existing, old, assigned)
                saveFolder(folder.copy(childKeys = merged))
                folderStudioStore.saveState(state.copy(pinnedKeys = SmartAppOrganizer.merge(state.pinnedKeys, old, assigned)))
                prefs.edit().putStringSet(managedKey, assigned.filterNot { it in manual }.toSet()).apply()
            }
        }
        invalidateFolderCaches()
        Toast.makeText(this, "Organization applied. Uncertain apps are in Needs review.", Toast.LENGTH_LONG).show()
    }

    private fun confirmResetFolders(folderCount: Int) {
        showStyledConfirmation(
            "Reset all folders?",
            "This permanently deletes all $folderCount folders in the current workspace, including their nesting, contents, and custom folder styles. Installed apps and folders in other workspaces are not changed.",
            "Reset folders"
        ) {
                val removedIds = FolderReset.clear(prefs)
                removedIds.forEach { id ->
                    folderIconFile(id).delete()
                    folderIconBitmapCache.remove(id)
                    folderStudioDrafts.remove(id)
                }
                if (activeFolderStudioId in removedIds) activeFolderStudioId = null
                saveHomeItems(loadHomeItems().filterNot { item ->
                    item.key.startsWith("folder:") && item.key.removePrefix("folder:") in removedIds
                })
                drawerFolderStack.removeAll { it in removedIds }
                Toast.makeText(this, "Reset ${removedIds.size} folders", Toast.LENGTH_SHORT).show()
                buildFolderSettingsUi()
        }
    }

    private fun folderSettingsRow(folder: FolderEntry): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(8), dp(4), dp(8))
        onPalette { background = roundPanel(C_PANEL_SOFT, 16) }
        val icon = ImageView(this@MainActivity).apply {
            setImageDrawable(folderIconDrawable(folder))
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(4), dp(8), dp(8), dp(8))
        }
        val textBox = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        textBox.addView(TextView(this@MainActivity).apply {
            text = folder.name
            setTextColor(C_TEXT)
            textSize = 16f
            maxLines = 1
        })
        textBox.addView(TextView(this@MainActivity).apply {
            text = folderPreview(folder)
            setTextColor(C_MUTED)
            textSize = 12f
            maxLines = 2
        })
        val menu = Button(this@MainActivity).apply {
            text = "⋮"
            styleButton(false)
            setOnClickListener { showFolderMenu(folder, this) }
        }
        addView(icon, LinearLayout.LayoutParams(dp(44), dp(54)))
        addView(textBox, LinearLayout.LayoutParams(0, -2, 1f))
        addView(menu, LinearLayout.LayoutParams(dp(52), dp(46)))
        setOnClickListener { openFolderStudio(folder.id) }
        (layoutParams as? LinearLayout.LayoutParams)?.setMargins(0, 0, 0, dp(6))
    }

    private fun folderSettingsTile(folder: FolderEntry): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(10), dp(12), dp(10), dp(10))
        onPalette { background = roundPanel(C_PANEL_SOFT, 18) }

        addView(ImageView(this@MainActivity).apply {
            setImageDrawable(folderIconDrawable(folder))
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }, LinearLayout.LayoutParams(dp(58), dp(58)))

        addView(TextView(this@MainActivity).apply {
            text = folder.name
            setTextColor(C_TEXT)
            textSize = 14f
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })

        addView(TextView(this@MainActivity).apply {
            text = folderPreview(folder)
            setTextColor(C_MUTED)
            textSize = 11f
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(-1, -2))

        setOnClickListener { openFolderStudio(folder.id) }
        setOnLongClickListener {
            showFolderMenu(folder, this)
            true
        }
    }

    private fun showFolderMenu(folder: FolderEntry, anchor: View) {
        val dockKey = "folder:${folder.id}"
        val pinnedToDock = loadDockItemKeys().contains(dockKey)
        val options = mutableListOf(
            (if (pinnedToDock) "Remove from dock" else "Add to dock") to { toggleFolderDock(folder) },
            "Open in Folder Studio" to { openFolderStudio(folder.id) },
            "Custom icon" to { openFolderIconPicker(folder.id) }
        )
        if (hasCustomFolderIcon(folder.id)) {
            options.add("Reset icon" to {
                resetFolderIcon(folder.id)
                buildFolderSettingsUi()
            })
        }
        options.add("Delete" to { confirmDeleteFolder(folder) })
        showStyledMenu(anchor, options)
    }

    private fun confirmDeleteFolder(folder: FolderEntry) {
        showStyledConfirmation(
            title = "Delete ${folder.name}?",
            message = "This removes the folder everywhere. Apps are not uninstalled.",
            confirmLabel = "Delete"
        ) {
            deleteFolder(folder.id)
            folderStudioDrafts.remove(folder.id)
            if (activeFolderStudioId == folder.id) activeFolderStudioId = null
            Toast.makeText(this, "Deleted ${folder.name}", Toast.LENGTH_SHORT).show()
            if (inSettings) buildFolderSettingsUi() else refreshDrawerItems()
        }
    }

    // ---------------------------------------------------------------------------------------
    // Folder Studio — docs/ELYSIUM_FOLDER_STUDIO_SPEC.md. Replaces the old single-page folder
    // editor above with a split live-preview / tabbed-editor studio. The legacy FolderEntry
    // (id/name/childKeys) is still what the drawer and home screen actually render; Folder Studio
    // computes childKeys from a folder's pinned + smart membership every time it saves, so the
    // rest of the launcher needs no changes to keep working.
    // ---------------------------------------------------------------------------------------

    private fun openFolderStudio(existingId: String?) {
        val id = existingId ?: UUID.randomUUID().toString()
        folderStudioDrafts.getOrPut(id) {
            val existingFolder = existingId?.let { eid -> loadFolders().firstOrNull { it.id == eid } }
            FolderStudioDraft(
                id = id,
                name = existingFolder?.name ?: "New folder",
                isNew = existingId == null,
                state = folderStudioStore.loadState(id, existingFolder?.childKeys ?: emptyList(), hasCustomFolderIcon(id))
            )
        }
        activeFolderStudioId = id
        folderStudioScroll = null
        buildFolderStudioUi(id, resetScroll = true)
    }

    private fun folderStudioSmartMatches(rule: FolderRule): List<AppEntry> =
        if (!rule.isActive) emptyList() else allApps.filter { FolderClassifier.matches(rule, it.packageName, it.label, it.category) }

    private fun folderStudioMaterializedKeys(draft: FolderStudioDraft): List<String> {
        val smartKeys = folderStudioSmartMatches(draft.state.rule)
            .map { "app:${it.component.flattenToString()}" }
            .filterNot { draft.state.excludedKeys.contains(it) }
        return (draft.state.pinnedKeys + smartKeys).distinct()
    }

    /**
     * Resolves one pinned/smart member key to its preview Drawable — a fresh copy (not the shared
     * [AppEntry.icon] instance) for an app so mutating preview bounds is safe, or this same shared
     * folder renderer (recursively) for a nested child folder.
     */
    private fun resolveMemberIcon(key: String): Drawable? = when {
        key.startsWith("app:") -> appIndex[key.removePrefix("app:")]
            ?.icon?.let { it.constantState?.newDrawable(resources)?.mutate() ?: it }
        key.startsWith("folder:") -> loadFolders().firstOrNull { it.id == key.removePrefix("folder:") }?.let { folderIconDrawable(it) }
        else -> null
    }

    private fun folderStudioPreviewIcons(draft: FolderStudioDraft): List<Drawable> =
        folderStudioMaterializedKeys(draft).take(4).mapNotNull { resolveMemberIcon(it) }

    /** Up to four preview icons for an already-saved folder's actual (materialized) [FolderEntry.childKeys]. */
    private fun folderChildPreviewIcons(childKeys: List<String>): List<Drawable> =
        childKeys.take(4).mapNotNull { resolveMemberIcon(it) }

    /**
     * One-time correction for installs that persisted the old preview-grid-on default. New model
     * defaults are already off; this migrates the app-wide saved default and any existing standard
     * Wrath Picks folders while preserving every other style field and future user choices.
     */
    private fun migrateFolderPreviewGridDefaultsOff() {
        val migrationKey = "folder_preview_grid_defaults_off_v1"
        if (prefs.getBoolean(migrationKey, false)) return

        val rawDefault = prefs.getString("default_folder_style", null)
        val savedDefault = rawDefault?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?.let { FolderStyleConfig.fromJson(it, hasCustomFolderIcon(DEFAULT_FOLDER_STYLE_ID)) }
            ?: defaultFolderStyle()
        saveDefaultFolderStyle(savedDefault.copy(showAppPreviewGrid = false))

        val wrathPickNames = FolderAppPresets.resolveBundle(
            FolderAppPresets.BUNDLES.first { it.id == "wrath_picks" }
        ).mapTo(HashSet()) { it.name }
        loadFolders().filter { it.name in wrathPickNames }.forEach { folder ->
            val state = folderStudioStore.loadState(
                folder.id,
                folder.childKeys,
                hasCustomFolderIcon(folder.id)
            )
            folderStudioStore.saveState(
                state.copy(style = state.style.copy(showAppPreviewGrid = false))
            )
        }
        prefs.edit().putBoolean(migrationKey, true).apply()
    }

    /**
     * Older Folder Studio defaults persisted Elysium's old silver accent as an explicit override.
     * That blocks wallpaper Color Match and later theme-accent changes from reaching folders.
     * Convert only that legacy silver to null (the model's "follow theme accent" state), while
     * preserving intentional custom folder colors.
     */
    private fun migrateFolderAccentDefaultsToTheme() {
        val migrationKey = "folder_accent_follows_theme_v1"
        if (prefs.getBoolean(migrationKey, false)) return

        val legacySilver = 0xFFEEEEEE.toInt()
        val rawDefault = prefs.getString("default_folder_style", null)
        val savedDefault = rawDefault?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?.let { FolderStyleConfig.fromJson(it, hasCustomFolderIcon(DEFAULT_FOLDER_STYLE_ID)) }
        if (savedDefault?.accentColor == legacySilver) {
            saveDefaultFolderStyle(savedDefault.copy(accentColor = null))
        }

        loadFolders().forEach { folder ->
            val state = folderStudioStore.loadState(
                folder.id,
                folder.childKeys,
                hasCustomFolderIcon(folder.id)
            )
            if (state.style.accentColor == legacySilver) {
                folderStudioStore.saveState(state.copy(style = state.style.copy(accentColor = null)))
            }
        }
        prefs.edit().putBoolean(migrationKey, true).apply()
    }

    /**
     * The global/default folder style, editable from Theme's "Folders" section. Persisted as a full
     * [FolderStyleConfig] JSON blob (spec: "Global default folder style in Theme") so it exposes the
     * same complete control set Folder Studio does, using the exact same model and [FolderIconRenderer]
     * renderer rather than a second disconnected implementation. Folders with Follow Default Style on
     * read this fresh on every render (see [effectiveFolderStyle]), so a change here updates them the
     * next time they're drawn without any extra invalidation step.
     */
    private fun defaultFolderStyle(): FolderStyleConfig {
        val raw = prefs.getString("default_folder_style", null)
        val json = raw?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (json != null) return FolderStyleConfig.fromJson(json, hasCustomFolderIcon(DEFAULT_FOLDER_STYLE_ID))
        // Pre-Folder-Studio Theme only exposed a folder-icon/glyph picker (the "Folder icons" row);
        // carry that forward as the seed so upgrading doesn't silently change a user's existing look.
        val legacyIconKey = FolderStyleConfig.coerceIconKey(folderIconStyle())
        return FolderStyleConfig(
            // Null means follow the live theme accent instead of freezing the color at migration time.
            accentColor = null,
            iconSource = if (hasCustomFolderIcon(DEFAULT_FOLDER_STYLE_ID)) FolderIconSource.CUSTOM else FolderIconSource.BUILT_IN,
            builtInIconKey = legacyIconKey
        )
    }

    private fun saveDefaultFolderStyle(style: FolderStyleConfig) {
        prefs.edit().putString("default_folder_style", style.toJson().toString()).apply()
    }

    /** Resets the global default folder look to Elysium's built-in defaults without touching user-created presets. */
    private fun resetDefaultFolderStyle() {
        saveDefaultFolderStyle(FolderStyleConfig.DEFAULT.copy(iconSource = FolderIconSource.BUILT_IN, builtInIconKey = "square"))
        folderIconFile(DEFAULT_FOLDER_STYLE_ID).delete()
        folderIconBitmapCache.remove(DEFAULT_FOLDER_STYLE_ID)
    }

    /** The style a folder actually renders with: the global default when it follows it, else its own override. */
    private fun effectiveFolderStyle(followDefaultStyle: Boolean, style: FolderStyleConfig): FolderStyleConfig =
        FolderIconStylePolicy.effectiveFolderStyle(followDefaultStyle, style, defaultFolderStyle())

    /**
     * The folder-icon key that actually drives this style's look — both its inner glyph and its outer
     * silhouette. When the icon source is Default the folder has "no icon opinion", so it borrows the
     * global default's icon key rather than its own (stale) stored key, keeping silhouette and glyph in
     * step with whatever Theme's global default folder icon currently is.
     */
    private fun effectiveIconKey(style: FolderStyleConfig): String =
        FolderIconStylePolicy.effectiveIconKey(style, defaultFolderStyle())

    private fun folderStudioEffectiveStyle(draft: FolderStudioDraft): FolderStyleConfig =
        effectiveFolderStyle(draft.state.followDefaultStyle, draft.state.style)

    private fun folderStudioRuleValueLabel(rule: FolderRule): String = when (rule.source) {
        FolderRuleSource.DEVELOPER -> allApps.firstOrNull { FolderClassifier.developerKey(it.packageName) == rule.matchValue }
            ?.let { FolderClassifier.developerLabel(it.packageName) } ?: rule.matchValue
        FolderRuleSource.CATEGORY -> FolderClassifier.categoryLabel(rule.matchValue.toIntOrNull() ?: ApplicationInfo.CATEGORY_UNDEFINED)
        FolderRuleSource.SMART_TAG -> rule.matchValue
        FolderRuleSource.NONE -> ""
    }

    private fun commitFolderStudio(draft: FolderStudioDraft) {
        val name = draft.name.trim().ifBlank { "Untitled folder" }
        saveFolder(FolderEntry(draft.id, name, folderStudioMaterializedKeys(draft)))
        folderStudioStore.saveState(draft.state)
        folderStudioDrafts.remove(draft.id)
        activeFolderStudioId = null
        folderStudioScroll = null
        Toast.makeText(this, if (draft.isNew) "Created $name" else "Saved $name", Toast.LENGTH_SHORT).show()
        buildFolderSettingsUi()
    }

    private fun buildFolderStudioUi(id: String, resetScroll: Boolean = false) {
        val draft = folderStudioDrafts[id] ?: return buildFolderSettingsUi()
        activeFolderStudioId = id
        inDrawer = false
        inSettings = true
        currentSettingsTitle = "Folder Studio"
        // A toggle that shows/hides dependent rows rebuilds this whole tab body (there's no view
        // diffing here), so without this the ScrollView would always come back at offset 0 — i.e. the
        // "jump to top" bug. Carrying the offset forward keeps everything above the toggled row exactly
        // where it was; only rows below it may shift, which is expected since their presence changed.
        val savedScrollY = if (resetScroll) 0 else (folderStudioScroll?.scrollY ?: 0)

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(34), dp(18), dp(18))
            // Match the shared settings surface: one borderless backing scrim across the full
            // viewport. Cards belong to individual controls, not around the physical screen.
            onPalette { setBackgroundColor(surfaceColor(205, 0.05f)) }
        }

        val nameInput = EditText(this).apply {
            setText(draft.name)
            hint = "Folder name"
            setTextColor(C_TEXT)
            setHintTextColor(C_MUTED)
            textSize = 22f
            background = null
            singleLine()
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) { draft.name = s?.toString().orEmpty() }
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            })
        }
        val cancelButton = Button(this).apply {
            text = "Cancel"
            styleButton(false)
            setPadding(dp(16), 0, dp(16), 0)
            setOnClickListener {
                folderStudioDrafts.remove(id)
                activeFolderStudioId = null
                folderStudioScroll = null
                buildFolderSettingsUi()
            }
        }
        val saveButton = Button(this).apply {
            text = if (draft.isNew) "Create Folder" else "Save Changes"
            styleButton(primary = true)
            setPadding(dp(16), 0, dp(16), 0)
            setOnClickListener { commitFolderStudio(draft) }
        }
        val nameRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10))
            // Buttons are sized to their own text (-2/WRAP_CONTENT) rather than a fixed dp width so
            // "Create Folder"/"Save Changes" can never clip; the name field absorbs whatever width
            // is left via weight and simply shrinks on narrow screens instead.
            addView(nameInput, LinearLayout.LayoutParams(0, -2, 1f))
            addView(cancelButton, LinearLayout.LayoutParams(-2, dp(44)).apply { setMargins(dp(8), 0, dp(6), 0) })
            addView(saveButton, LinearLayout.LayoutParams(-2, dp(44)))
        }

        val previewView = FolderStudioPreviewView(this).apply {
            style = folderStudioEffectiveStyle(draft)
            childIcons = folderStudioPreviewIcons(draft)
            customIcon = folderCustomIconBitmap(draft.id)
        }
        val previewWrap = FrameLayout(this).apply {
            setPadding(0, dp(4), 0, dp(16))
            addView(previewView, FrameLayout.LayoutParams(dp(96), dp(96)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        }
        val livePreview: () -> Unit = {
            previewView.style = folderStudioEffectiveStyle(draft)
            previewView.childIcons = folderStudioPreviewIcons(draft)
            previewView.customIcon = folderCustomIconBitmap(draft.id)
        }

        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(10))
        }
        listOf("style" to "Style", "items" to "Items", "rules" to "Rules").forEach { (key, label) ->
            tabBar.addView(Button(this).apply {
                text = label
                styleButton(primary = draft.tab == key)
                setOnClickListener {
                    draft.tab = key
                    buildFolderStudioUi(id, resetScroll = true)
                }
            }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        }

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.TRANSPARENT)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        val refresh: () -> Unit = { buildFolderStudioUi(id) }
        when (draft.tab) {
            "items" -> folderStudioItemsTab(list, draft, refresh)
            "rules" -> folderStudioRulesTab(list, draft, refresh)
            else -> folderStudioStyleTab(list, draft, refresh, livePreview)
        }

        val scroll = ScrollView(this).apply {
            setFillViewport(false)
            addView(list, ViewGroup.LayoutParams(-1, -2))
        }
        folderStudioScroll = scroll
        if (savedScrollY > 0) scroll.post { scroll.scrollTo(0, savedScrollY) }

        root.addView(nameRow, LinearLayout.LayoutParams(-1, -2))
        root.addView(previewWrap, LinearLayout.LayoutParams(-1, -2))
        root.addView(tabBar, LinearLayout.LayoutParams(-1, -2))
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setLauncherContent(root, debugOverlay = null)
        enableImmersiveMode()
    }

    private fun folderStudioStyleTab(list: LinearLayout, draft: FolderStudioDraft, refresh: () -> Unit, livePreview: () -> Unit) {
        fun updateStyleLive(transform: (FolderStyleConfig) -> FolderStyleConfig) {
            draft.state = draft.state.copy(style = transform(draft.state.style))
            livePreview()
        }
        fun updateStyleAndRefresh(transform: (FolderStyleConfig) -> FolderStyleConfig) {
            draft.state = draft.state.copy(style = transform(draft.state.style))
            refresh()
        }

        addSettingsSection(list, "Default style")
        list.addView(settingsRow(
            "Follow Default Style",
            if (draft.state.followDefaultStyle) "On · uses Elysium Home's global folder style" else "Off · this folder has its own look"
        ) {
            draft.state = draft.state.copy(followDefaultStyle = !draft.state.followDefaultStyle)
            refresh()
        })

        if (draft.state.followDefaultStyle) {
            list.addView(TextView(this).apply {
                text = "Turn Follow Default Style off to customize this folder's icon, colors, transparency, and borders."
                setTextColor(C_MUTED)
                textSize = 12f
                setPadding(dp(10), dp(6), dp(10), dp(14))
            })
            return
        }

        addSettingsSection(list, "App preview")
        list.addView(settingsRow(
            "Show App Preview Grid",
            if (draft.state.style.showAppPreviewGrid) "On · shows up to four contained app icons inside the folder" else "Off · shows the folder icon below instead"
        ) {
            updateStyleAndRefresh { it.copy(showAppPreviewGrid = !it.showAppPreviewGrid) }
        })

        addSettingsSection(list, "Folder icon")
        list.addView(TextView(this).apply {
            text = "Used when the app-preview grid is off, and for empty folders."
            setTextColor(C_MUTED)
            textSize = 12f
            setPadding(dp(10), 0, dp(10), dp(8))
        })
        list.addView(studioChipRow(FolderIconSource.entries.map { it.key to it.label }, draft.state.style.iconSource.key) { key ->
            updateStyleAndRefresh { it.copy(iconSource = FolderIconSource.fromKey(key)) }
        })
        when (draft.state.style.iconSource) {
            FolderIconSource.DEFAULT -> list.addView(TextView(this).apply {
                val globalDefault = defaultFolderStyle()
                text = if (globalDefault.iconSource == FolderIconSource.CUSTOM) {
                    "Follows Theme's global default folder icon (custom image)."
                } else {
                    "Follows Theme's global default folder icon (${FOLDER_ICON_STYLES.firstOrNull { it.first == globalDefault.builtInIconKey }?.second ?: "Square"})."
                }
                setTextColor(C_MUTED)
                textSize = 12f
                setPadding(dp(10), dp(4), dp(10), dp(10))
            })
            FolderIconSource.BUILT_IN -> list.addView(folderIconStyleTileRow(draft.state.style.builtInIconKey) { key ->
                updateStyleAndRefresh { it.copy(builtInIconKey = key) }
            })
            FolderIconSource.CUSTOM -> {
                list.addView(settingsRow(
                    "Custom image",
                    if (hasCustomFolderIcon(draft.id)) "Tap to replace the picked image" else "Pick an image from this device"
                ) { openFolderIconPicker(draft.id) })
                if (hasCustomFolderIcon(draft.id)) {
                    list.addView(settingsRow("Remove custom image", "Delete the picked image and switch to the default folder icon") {
                        resetFolderIcon(draft.id)
                        refresh()
                    })
                }
            }
        }

        addSettingsSection(list, "Surface color")
        list.addView(studioColorSwatchRow(SURFACE_SWATCHES, draft.state.style.surfaceColor) { color ->
            updateStyleAndRefresh { it.copy(surfaceColor = color) }
        })

        addSettingsSection(list, "Accent color")
        list.addView(studioChipRow(listOf("launcher" to "Follow launcher accent"), if (draft.state.style.accentColor == null) "launcher" else "custom") {
            updateStyleAndRefresh { it.copy(accentColor = null) }
        })
        list.addView(studioColorSwatchRow(THEME_SWATCHES, draft.state.style.accentColor ?: -1) { color ->
            updateStyleAndRefresh { it.copy(accentColor = color) }
        })

        addSettingsSection(list, "Text color")
        list.addView(studioChipRow(listOf("light" to "Light text", "dark" to "Dark text"), if (draft.state.style.textColor == FolderStyleConfig.DEFAULT_TEXT) "light" else "dark") { key ->
            updateStyleAndRefresh { it.copy(textColor = if (key == "light") FolderStyleConfig.DEFAULT_TEXT else 0xFF121212.toInt()) }
        })

        addSettingsSection(list, "Transparency")
        list.addView(studioSliderRow("Surface opacity", draft.state.style.transparencyPercent, 0, 100, "%") { value ->
            updateStyleLive { it.copy(transparencyPercent = value) }
        })

        addSettingsSection(list, "Border")
        list.addView(settingsRow("Border", if (draft.state.style.borderEnabled) "On" else "Off") {
            updateStyleAndRefresh { it.copy(borderEnabled = !it.borderEnabled) }
        })
        if (draft.state.style.borderEnabled) {
            list.addView(studioColorSwatchRow(THEME_SWATCHES + listOf(Color.WHITE, Color.BLACK), draft.state.style.borderColor) { color ->
                updateStyleAndRefresh { it.copy(borderColor = color) }
            })
            list.addView(studioSliderRow("Border width", draft.state.style.borderWidthDp, 1, 6, "dp") { value ->
                updateStyleLive { it.copy(borderWidthDp = value) }
            })
        }

        addSettingsSection(list, "Style presets")
        folderStudioStore.loadPresets().forEach { preset ->
            list.addView(settingsRow(preset.name, if (preset.isBuiltIn) "Built-in preset · tap to apply" else "Your preset · tap to apply") {
                draft.state = draft.state.copy(followDefaultStyle = false, style = preset.style)
                refresh()
            })
        }
        list.addView(settingsRow("Save Style Preset", "Save this folder's current look for reuse elsewhere") {
            promptForText("Save Style Preset", "Preset name") { name ->
                folderStudioStore.savePreset(FolderStylePreset(id = "", name = name, style = draft.state.style))
                refresh()
            }
        })
    }

    private fun folderStudioMemberRow(
        key: String,
        canMoveUp: Boolean,
        canMoveDown: Boolean,
        onMoveUp: () -> Unit,
        onMoveDown: () -> Unit,
        onRemove: () -> Unit,
        removeLabel: String = "Remove"
    ): View {
        val label = when {
            key.startsWith("app:") -> appIndex[key.removePrefix("app:")]?.label ?: "Unknown app"
            key.startsWith("folder:") -> loadFolders().firstOrNull { it.id == key.removePrefix("folder:") }?.name?.let { "▣ $it" } ?: "Unknown folder"
            else -> key
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(6), dp(8))
            onPalette { background = roundPanel(C_PANEL_SOFT, 16) }
            addView(TextView(this@MainActivity).apply {
                text = label
                setTextColor(C_TEXT)
                textSize = 14f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (canMoveUp || canMoveDown) {
                addView(Button(this@MainActivity).apply {
                    text = "↑"
                    styleButton(false)
                    isEnabled = canMoveUp
                    alpha = if (canMoveUp) 1f else 0.35f
                    setOnClickListener { onMoveUp() }
                }, LinearLayout.LayoutParams(dp(44), dp(40)))
                addView(Button(this@MainActivity).apply {
                    text = "↓"
                    styleButton(false)
                    isEnabled = canMoveDown
                    alpha = if (canMoveDown) 1f else 0.35f
                    setOnClickListener { onMoveDown() }
                }, LinearLayout.LayoutParams(dp(44), dp(40)))
            }
            addView(Button(this@MainActivity).apply {
                text = removeLabel
                styleButton(false)
                setPadding(dp(12), 0, dp(12), 0)
                setOnClickListener { onRemove() }
            }, LinearLayout.LayoutParams(-2, dp(40)).apply { setMargins(dp(4), 0, 0, 0) })
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(4)) }
        }
    }

    private fun folderStudioItemsTab(list: LinearLayout, draft: FolderStudioDraft, refresh: () -> Unit) {
        val pinned = draft.state.pinnedKeys

        // Pre-built app bundles. Only presets that resolve to at least one installed app are
        // offered; applying one merges into (or replaces) the pinned membership, which then
        // persists through the normal FolderStudioState save on commit.
        addSettingsSection(list, "Presets")
        val installedRefs = allApps.map { InstalledAppRef(it.label, it.packageName, it.component.flattenToString()) }
        var anyPresetAvailable = false
        // Show individual presets only (not bundle-only members) in Folder Studio
        FolderAppPresets.SHOWABLE.forEach { preset ->
            val presetKeys = FolderAppPresets.resolveKeys(preset, installedRefs)
            if (presetKeys.isEmpty()) return@forEach
            anyPresetAvailable = true
            var row: View? = null
            row = settingsRow(preset.name, "${presetKeys.size} apps installed · ${preset.blurb}") {
                val anchor = row ?: return@settingsRow
                showStyledMenu(anchor, listOf(
                    "Add to existing items" to {
                        draft.state = draft.state.copy(pinnedKeys = (draft.state.pinnedKeys + presetKeys).distinct())
                        Toast.makeText(this, "Added ${presetKeys.size} apps from ${preset.name}", Toast.LENGTH_SHORT).show()
                        refresh()
                    },
                    "Replace existing items" to {
                        draft.state = draft.state.copy(pinnedKeys = presetKeys)
                        Toast.makeText(this, "Replaced items with ${preset.name}", Toast.LENGTH_SHORT).show()
                        refresh()
                    }
                ))
            }
            list.addView(row)
        }
        if (!anyPresetAvailable) {
            list.addView(TextView(this).apply {
                text = "No presets match the apps installed on this device"
                setTextColor(C_MUTED)
                textSize = 12f
                setPadding(dp(10), dp(6), dp(10), dp(12))
            })
        }

        addSettingsSection(list, "Pinned")
        if (pinned.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "No pinned apps or folders yet · add some below"
                setTextColor(C_MUTED)
                textSize = 12f
                setPadding(dp(10), dp(6), dp(10), dp(12))
            })
        } else {
            pinned.forEachIndexed { index, key ->
                list.addView(folderStudioMemberRow(
                    key,
                    canMoveUp = index > 0,
                    canMoveDown = index < pinned.size - 1,
                    onMoveUp = {
                        val mutable = pinned.toMutableList()
                        mutable.removeAt(index); mutable.add(index - 1, key)
                        draft.state = draft.state.copy(pinnedKeys = mutable)
                        refresh()
                    },
                    onMoveDown = {
                        val mutable = pinned.toMutableList()
                        mutable.removeAt(index); mutable.add(index + 1, key)
                        draft.state = draft.state.copy(pinnedKeys = mutable)
                        refresh()
                    },
                    onRemove = {
                        draft.state = draft.state.copy(pinnedKeys = pinned.filterNot { it == key })
                        refresh()
                    }
                ))
            }
        }

        if (draft.state.rule.isActive) {
            val smartKeys = folderStudioSmartMatches(draft.state.rule)
                .map { "app:${it.component.flattenToString()}" }
                .filterNot { draft.state.excludedKeys.contains(it) }
            addSettingsSection(list, "Smart members · ${draft.state.rule.source.label}")
            if (smartKeys.isEmpty()) {
                list.addView(TextView(this).apply {
                    text = "No apps currently match this folder's rule"
                    setTextColor(C_MUTED)
                    textSize = 12f
                    setPadding(dp(10), dp(6), dp(10), dp(12))
                })
            } else {
                smartKeys.forEach { key ->
                    list.addView(folderStudioMemberRow(key, canMoveUp = false, canMoveDown = false, onMoveUp = {}, onMoveDown = {}, onRemove = {
                        draft.state = draft.state.copy(excludedKeys = draft.state.excludedKeys + key)
                        refresh()
                    }, removeLabel = "Exclude"))
                }
            }
        }

        if (draft.state.excludedKeys.isNotEmpty()) {
            addSettingsSection(list, "Excluded from this folder")
            draft.state.excludedKeys.forEach { key ->
                list.addView(folderStudioMemberRow(key, canMoveUp = false, canMoveDown = false, onMoveUp = {}, onMoveDown = {}, onRemove = {
                    draft.state = draft.state.copy(excludedKeys = draft.state.excludedKeys - key)
                    refresh()
                }, removeLabel = "Restore"))
            }
        }

        addSettingsSection(list, "Select items")
        list.addView(folderStudioInlineItemPicker(draft), LinearLayout.LayoutParams(-1, -2))

        if (!draft.isNew) {
            addSettingsSection(list, "Danger")
            list.addView(settingsRow("Delete folder", "Remove this folder and clean links") {
                confirmDeleteFolder(FolderEntry(draft.id, draft.name, folderStudioMaterializedKeys(draft)))
            })
        }
    }

    private fun folderStudioInlineItemPicker(draft: FolderStudioDraft): View {
        val apps = allApps
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
            .map { DrawerItem.App(it) }
        val folders = loadFolders()
            .filter { it.id != draft.id }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            .map { DrawerItem.Folder(it) }
        val appIndex = apps.map { item -> item to "${item.entry.label} ${item.entry.packageName}".lowercase(Locale.getDefault()) }
        val folderIndex = folders.map { item -> item to item.folder.name.lowercase(Locale.getDefault()) }
        val selected = LinkedHashSet(draft.state.pinnedKeys)
        val visible = mutableListOf<DrawerItem>()
        var showingApps = true
        var query = ""
        var filterRunnable: Runnable? = null

        fun itemKey(item: DrawerItem): String = when (item) {
            is DrawerItem.App -> "app:${item.entry.component.flattenToString()}"
            is DrawerItem.Folder -> "folder:${item.folder.id}"
        }

        val pickerAdapter = object : BaseAdapter() {
            override fun getCount(): Int = visible.size
            override fun getItem(position: Int): DrawerItem = visible[position]
            override fun getItemId(position: Int): Long = position.toLong()

            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val tile = (convertView as? LinearLayout) ?: LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(6), dp(8), dp(6), dp(5))
                    addView(ImageView(this@MainActivity).apply { id = generatedIconViewId }, LinearLayout.LayoutParams(dp(44), dp(44)))
                    addView(TextView(this@MainActivity).apply {
                        id = generatedLabelViewId
                        setTextColor(C_TEXT)
                        textSize = 11f
                        gravity = Gravity.CENTER
                        maxLines = 2
                    }, LinearLayout.LayoutParams(-1, dp(34)))
                    addView(TextView(this@MainActivity).apply {
                        id = generatedSubtitleViewId
                        onPalette { setTextColor(C_GOLD) }
                        textSize = 9f
                        gravity = Gravity.CENTER
                    }, LinearLayout.LayoutParams(-1, dp(16)))
                }
                val item = visible[position]
                val key = itemKey(item)
                val isSelected = selected.contains(key)
                val isInvalidFolder = item is DrawerItem.Folder && wouldCreateFolderCycle(draft.id, item.folder.id)
                when (item) {
                    is DrawerItem.App -> {
                        tile.findViewById<ImageView>(generatedIconViewId).setImageDrawable(item.entry.icon)
                        tile.findViewById<TextView>(generatedLabelViewId).text = item.entry.label
                    }
                    is DrawerItem.Folder -> {
                        tile.findViewById<ImageView>(generatedIconViewId).setImageDrawable(folderIconDrawable(item.folder))
                        tile.findViewById<TextView>(generatedLabelViewId).text = item.folder.name
                    }
                }
                tile.findViewById<TextView>(generatedSubtitleViewId).text = when {
                    isInvalidFolder && isSelected -> "✓ Remove only"
                    isInvalidFolder -> "Unavailable"
                    isSelected -> "✓ Selected"
                    else -> ""
                }
                tile.background = GradientDrawable().apply {
                    setColor(if (isSelected) surfaceColor(245, 0.14f) else C_PANEL_SOFT)
                    cornerRadius = dp(18).toFloat()
                    setStroke(dp(if (isSelected) 2 else 1), if (isSelected) C_GOLD else C_STROKE)
                }
                tile.alpha = if (isInvalidFolder) 0.48f else 1f
                return tile
            }
        }

        val grid = GridView(this).apply {
            numColumns = if (resources.configuration.smallestScreenWidthDp >= 600) 6 else 4
            verticalSpacing = dp(10)
            horizontalSpacing = dp(10)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            setPadding(0, dp(8), 0, dp(12))
            clipToPadding = false
            setSelector(android.R.color.transparent)
            adapter = pickerAdapter
            setOnItemClickListener { _, _, position, _ ->
                val item = visible[position]
                val key = itemKey(item)
                if (item is DrawerItem.Folder && wouldCreateFolderCycle(draft.id, item.folder.id) && !selected.contains(key)) {
                    Toast.makeText(this@MainActivity, "That would create a folder loop", Toast.LENGTH_SHORT).show()
                    return@setOnItemClickListener
                }
                if (!selected.add(key)) selected.remove(key)
                draft.state = draft.state.copy(pinnedKeys = selected.toList())
                pickerAdapter.notifyDataSetChanged()
            }
        }
        lateinit var appsTab: Button
        lateinit var foldersTab: Button
        fun refreshPicker() {
            val source = if (showingApps) appIndex else folderIndex
            val needle = query.trim().lowercase(Locale.getDefault())
            visible.clear()
            visible.addAll(if (needle.isBlank()) source.map { it.first } else source.filter { it.second.contains(needle) }.map { it.first })
            appsTab.styleButton(showingApps)
            foldersTab.styleButton(!showingApps)
            pickerAdapter.notifyDataSetChanged()
            val columns = if (resources.configuration.smallestScreenWidthDp >= 600) 6 else 4
            val rows = (visible.size + columns - 1) / columns
            grid.layoutParams = (grid.layoutParams ?: LinearLayout.LayoutParams(-1, -2)).apply {
                height = dp(rows * 112)
            }
            grid.requestLayout()
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(12))
            setBackgroundColor(Color.TRANSPARENT)
            addView(EditText(this@MainActivity).apply {
                hint = "Search apps and folders"
                setTextColor(C_TEXT)
                setHintTextColor(C_DIM)
                singleLine()
                onPalette { background = roundPanel(C_PANEL_SOFT, 18) }
                setPadding(dp(14), 0, dp(14), 0)
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        query = s?.toString().orEmpty()
                        filterRunnable?.let(mainHandler::removeCallbacks)
                        filterRunnable = Runnable { refreshPicker() }.also { mainHandler.postDelayed(it, 100L) }
                    }
                    override fun afterTextChanged(s: Editable?) {}
                })
            }, LinearLayout.LayoutParams(-1, dp(50)).apply { setMargins(0, dp(12), 0, dp(10)) })
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                appsTab = Button(this@MainActivity).apply {
                    text = "Apps"
                    setOnClickListener { showingApps = true; refreshPicker() }
                }
                foldersTab = Button(this@MainActivity).apply {
                    text = "Folders"
                    setOnClickListener { showingApps = false; refreshPicker() }
                }
                addView(appsTab, LinearLayout.LayoutParams(0, dp(44), 1f).apply { setMargins(0, 0, dp(4), 0) })
                addView(foldersTab, LinearLayout.LayoutParams(0, dp(44), 1f).apply { setMargins(dp(4), 0, 0, 0) })
            }, LinearLayout.LayoutParams(-1, -2))
            addView(grid, LinearLayout.LayoutParams(-1, -2))
        }
        content.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                filterRunnable?.let(mainHandler::removeCallbacks)
            }
        })
        refreshPicker()
        return content
    }

    private fun folderStudioRulesTab(list: LinearLayout, draft: FolderStudioDraft, refresh: () -> Unit) {
        val rule = draft.state.rule

        addSettingsSection(list, "Automatic organization")
        list.addView(TextView(this).apply {
            text = if (rule.isActive) "${rule.updateMode.label} · ${rule.source.label}: ${folderStudioRuleValueLabel(rule)}" else "No automatic rule · this folder is manual only"
            setTextColor(C_MUTED)
            textSize = 12f
            setPadding(dp(10), dp(2), dp(10), dp(12))
        })

        addSettingsSection(list, "Source")
        list.addView(studioChipRow(FolderRuleSource.entries.map { it.key to it.label }, rule.source.key) { key ->
            val newSource = FolderRuleSource.fromKey(key)
            draft.state = draft.state.copy(rule = if (newSource == FolderRuleSource.NONE) FolderRule.NONE else rule.copy(source = newSource, matchValue = ""))
            refresh()
        })

        if (rule.source != FolderRuleSource.NONE) {
            addSettingsSection(list, "Match")
            val options: List<Pair<String, String>> = when (rule.source) {
                FolderRuleSource.DEVELOPER -> allApps.map { FolderClassifier.developerKey(it.packageName) to FolderClassifier.developerLabel(it.packageName) }.distinct()
                FolderRuleSource.CATEGORY -> FolderClassifier.knownCategories().map { (cat, label) -> FolderClassifier.categoryKey(cat) to label }
                FolderRuleSource.SMART_TAG -> allApps.map { FolderClassifier.smartTagPath(it.packageName, it.label, it.category) }.distinct().map { it to it }
                FolderRuleSource.NONE -> emptyList()
            }
            if (options.isEmpty()) {
                list.addView(TextView(this).apply {
                    text = "No candidates found for this source yet"
                    setTextColor(C_MUTED)
                    textSize = 12f
                    setPadding(dp(10), dp(4), dp(10), dp(10))
                })
            } else {
                list.addView(studioChipRow(options, rule.matchValue) { value ->
                    draft.state = draft.state.copy(rule = draft.state.rule.copy(matchValue = value))
                    refresh()
                })
            }

            addSettingsSection(list, "Update behavior")
            list.addView(studioChipRow(FolderUpdateMode.entries.map { it.key to it.label }, rule.updateMode.key) { key ->
                draft.state = draft.state.copy(rule = draft.state.rule.copy(updateMode = FolderUpdateMode.fromKey(key)))
                refresh()
            })

            val liveRule = draft.state.rule
            val matchCount = folderStudioSmartMatches(liveRule).size
            list.addView(TextView(this).apply {
                text = if (liveRule.isActive) "$matchCount app(s) currently match" else "Pick a match value to preview results"
                setTextColor(C_MUTED)
                textSize = 12f
                setPadding(dp(10), dp(8), dp(10), dp(8))
            })
            if (liveRule.isActive) {
                list.addView(settingsRow(
                    if (liveRule.updateMode == FolderUpdateMode.LIVE) "Review matches" else "Populate now",
                    "Open the population review checklist"
                ) { openFolderStudioPopulationReview(draft, refresh) })
            }
        }

        addSettingsSection(list, "Folder templates")
        folderStudioStore.loadTemplates().forEach { template ->
            list.addView(settingsRow(template.name, "Apply · ${template.rule.source.label}") {
                draft.name = template.suggestedName
                draft.state = draft.state.copy(
                    rule = template.rule,
                    style = template.style ?: draft.state.style,
                    followDefaultStyle = template.style == null
                )
                if (template.rule.isActive) openFolderStudioPopulationReview(draft, refresh) else refresh()
            })
        }
        list.addView(settingsRow("Save Folder Template", "Save name, style, and rule as a reusable template") {
            promptForText("Save Folder Template", "Template name") { name ->
                folderStudioStore.saveTemplate(
                    FolderTemplate(
                        id = "",
                        name = name,
                        suggestedName = draft.name,
                        style = if (draft.state.followDefaultStyle) null else draft.state.style,
                        rule = draft.state.rule
                    )
                )
                refresh()
            }
        })
    }

    private fun openFolderStudioPopulationReview(draft: FolderStudioDraft, refresh: () -> Unit) {
        val rule = draft.state.rule
        val matches = folderStudioSmartMatches(rule)
        val checked = matches.associate { app ->
            val key = "app:${app.component.flattenToString()}"
            key to !draft.state.excludedKeys.contains(key)
        }.toMutableMap()

        val dialog = Dialog(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            onPalette { background = roundPanel(C_PANEL, 22) }
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }
        container.addView(TextView(this).apply {
            text = "Review matches"
            setTextColor(C_TEXT)
            textSize = DialogVisualContract.TITLE_SIZE_SP
            setPadding(dp(4), 0, dp(4), dp(4))
        })
        container.addView(TextView(this).apply {
            text = "${matches.size} app(s) match ${rule.source.label}: ${folderStudioRuleValueLabel(rule)}"
            setTextColor(C_MUTED)
            textSize = 12f
            setPadding(dp(4), 0, dp(4), dp(10))
        })

        val listColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun rebuildRows() {
            listColumn.removeAllViews()
            matches.forEach { app ->
                val key = "app:${app.component.flattenToString()}"
                listColumn.addView(checkRow(app.label, app.packageName, checked[key] == true, false) { isChecked ->
                    checked[key] = isChecked
                })
            }
        }
        rebuildRows()

        val actionsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actionsRow.addView(Button(this).apply {
            text = "Select all"
            styleButton(false)
            setOnClickListener { matches.forEach { checked["app:${it.component.flattenToString()}"] = true }; rebuildRows() }
        }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(0, 0, dp(4), 0) })
        actionsRow.addView(Button(this).apply {
            text = "Clear all"
            styleButton(false)
            setOnClickListener { matches.forEach { checked["app:${it.component.flattenToString()}"] = false }; rebuildRows() }
        }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(4), 0, 0, 0) })
        container.addView(actionsRow, LinearLayout.LayoutParams(-1, -2))
        container.addView(ScrollView(this).apply {
            addView(listColumn)
        }, LinearLayout.LayoutParams(-1, dp(320)))

        val confirmRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, 0)
        }
        confirmRow.addView(Button(this).apply {
            text = "Cancel"
            styleButton(false)
            setOnClickListener { dialog.dismiss() }
        }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { setMargins(0, 0, dp(4), 0) })
        confirmRow.addView(Button(this).apply {
            text = "Confirm"
            styleButton(primary = true)
            setOnClickListener {
                val confirmedKeys = checked.filterValues { it }.keys
                val rejectedKeys = checked.filterValues { !it }.keys
                draft.state = if (rule.updateMode == FolderUpdateMode.POPULATE_ONCE) {
                    draft.state.copy(pinnedKeys = (draft.state.pinnedKeys + confirmedKeys).distinct(), rule = FolderRule.NONE)
                } else {
                    draft.state.copy(excludedKeys = (draft.state.excludedKeys - confirmedKeys) + rejectedKeys)
                }
                dialog.dismiss()
                refresh()
            }
        }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { setMargins(dp(4), 0, 0, 0) })
        container.addView(confirmRow, LinearLayout.LayoutParams(-1, -2))

        dialog.setContentView(container)
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.9f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
    }

    private fun promptForText(title: String, hint: String, onConfirm: (String) -> Unit) {
        showStyledTextInput(title, "", "Save", hint) { text ->
            if (text.isNotEmpty()) onConfirm(text)
        }
    }

    /**
     * Minimal wrapping row: lays children left-to-right and moves to a new line whenever the next
     * child would extend past the available width. Every Folder Studio chip/swatch row uses this
     * instead of a horizontal-scroll "reveal" so options are always fully on-screen — wrapping
     * makes it structurally impossible for a trailing chip to sit half-visible under a card or
     * viewport edge, which is what a horizontal-scroll row could still do (spec Issue 6).
     */
    private class FlowLayout(
        context: Context,
        private val horizontalSpacing: Int,
        private val verticalSpacing: Int
    ) : ViewGroup(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val availableWidth = (MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight).coerceAtLeast(0)
            var lineWidth = 0
            var lineHeight = 0
            var contentHeight = 0
            var maxLineWidth = 0
            var childrenOnLine = 0
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility == GONE) continue
                // Must derive each child's width spec from its own LayoutParams.width (as
                // getChildMeasureSpec does), not a single shared AT_MOST-with-full-row-width spec:
                // plain Views (e.g. fixed-size color swatches) don't override onMeasure, so an AT_MOST
                // spec makes their default onMeasure return the full available width instead of
                // respecting a fixed dp size, stretching them into full-width ovals.
                val childWidthSpec = getChildMeasureSpec(widthMeasureSpec, paddingLeft + paddingRight, child.layoutParams.width)
                val childHeightSpec = getChildMeasureSpec(heightMeasureSpec, paddingTop + paddingBottom, child.layoutParams.height)
                child.measure(childWidthSpec, childHeightSpec)
                val childWidth = child.measuredWidth
                val childHeight = child.measuredHeight
                val gap = if (childrenOnLine > 0) horizontalSpacing else 0
                if (childrenOnLine > 0 && lineWidth + gap + childWidth > availableWidth) {
                    contentHeight += lineHeight + if (contentHeight > 0) verticalSpacing else 0
                    maxLineWidth = maxOf(maxLineWidth, lineWidth)
                    lineWidth = 0
                    lineHeight = 0
                    childrenOnLine = 0
                }
                lineWidth += (if (childrenOnLine > 0) horizontalSpacing else 0) + childWidth
                lineHeight = maxOf(lineHeight, childHeight)
                childrenOnLine++
            }
            contentHeight += lineHeight + if (contentHeight > 0) verticalSpacing else 0
            maxLineWidth = maxOf(maxLineWidth, lineWidth)
            setMeasuredDimension(
                resolveSize(maxLineWidth + paddingLeft + paddingRight, widthMeasureSpec),
                contentHeight + paddingTop + paddingBottom
            )
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val availableWidth = (r - l - paddingLeft - paddingRight).coerceAtLeast(0)
            var x = paddingLeft
            var y = paddingTop
            var lineHeight = 0
            var childrenOnLine = 0
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility == GONE) continue
                val childWidth = child.measuredWidth
                val childHeight = child.measuredHeight
                if (childrenOnLine > 0 && (x - paddingLeft) + horizontalSpacing + childWidth > availableWidth) {
                    x = paddingLeft
                    y += lineHeight + verticalSpacing
                    lineHeight = 0
                    childrenOnLine = 0
                }
                if (childrenOnLine > 0) x += horizontalSpacing
                child.layout(x, y, x + childWidth, y + childHeight)
                x += childWidth
                lineHeight = maxOf(lineHeight, childHeight)
                childrenOnLine++
            }
        }
    }

    private fun studioChipRow(options: List<Pair<String, String>>, selectedKey: String, onPick: (String) -> Unit): View {
        return FlowLayout(this, dp(8), dp(8)).apply {
            setPadding(dp(2), dp(2), dp(2), dp(2))
            options.forEach { (key, label) ->
                val isSelected = key == selectedKey
                addView(TextView(this@MainActivity).apply {
                    text = label
                    textSize = 13f
                    setTextColor(if (isSelected) C_TEXT else C_MUTED)
                    setPadding(dp(14), dp(9), dp(14), dp(9))
                    background = if (isSelected) {
                        GradientDrawable().apply {
                            cornerRadius = dp(16).toFloat()
                            setColor(Color.argb(50, Color.red(accentColor()), Color.green(accentColor()), Color.blue(accentColor())))
                            setStroke(dp(2), accentColor())
                        }
                    } else roundPanel(C_PANEL_SOFT, 16)
                    isClickable = true
                    setOnClickListener { onPick(key) }
                })
            }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(4)) }
        }
    }

    private fun studioColorSwatchRow(
        colors: List<Int>,
        selected: Int,
        onPick: (Int) -> Unit
    ): View {
        return FlowLayout(this, dp(10), dp(10)).apply {
            setPadding(dp(2), dp(4), dp(2), dp(4))
            colors.forEach { color ->
                val isSelected = color == selected
                addView(View(this@MainActivity).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(color)
                        if (isSelected) setStroke(dp(3), Color.WHITE) else setStroke(dp(1), Color.argb(90, 255, 255, 255))
                    }
                    isClickable = true
                    setOnClickListener { onPick(color) }
                }, LinearLayout.LayoutParams(dp(32), dp(32)))
            }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(8)) }
        }
    }

    private fun studioSliderRow(title: String, value: Int, min: Int, max: Int, suffix: String, onChange: (Int) -> Unit): View {
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            onPalette { background = roundPanel(C_PANEL_SOFT, 18) }
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(8)) }
        }
        val valueText = TextView(this).apply {
            setTextColor(C_TEXT)
            textSize = 15f
            text = "$title: $value$suffix"
        }
        val seek = SeekBar(this).apply {
            this.max = (max - min).coerceAtLeast(1)
            progress = (value - min).coerceIn(0, this.max)
            onPalette {
                val tint = android.content.res.ColorStateList.valueOf(accentColor())
                progressTintList = tint
                thumbTintList = tint
            }
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val v = min + progress
                valueText.text = "$title: $v$suffix"
                if (fromUser) onChange(v)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        wrapper.addView(valueText, LinearLayout.LayoutParams(-1, -2))
        wrapper.addView(seek, LinearLayout.LayoutParams(-1, -2))
        return wrapper
    }

    private fun checkRow(title: String, subtitle: String, checked: Boolean, disabled: Boolean, onChange: (Boolean) -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(8), dp(10), dp(8))
        onPalette { background = roundPanel(C_PANEL_SOFT, 16) }
        alpha = if (disabled) 0.45f else 1f
        val textBox = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        textBox.addView(TextView(this@MainActivity).apply {
            text = title
            setTextColor(C_TEXT)
            textSize = 15f
            maxLines = 1
        })
        textBox.addView(TextView(this@MainActivity).apply {
            text = if (disabled) "$subtitle · loop blocked" else subtitle
            setTextColor(C_MUTED)
            textSize = 12f
            maxLines = 1
        })
        val cb = CheckBox(this@MainActivity).apply {
            isChecked = checked
            isEnabled = !disabled
            setOnCheckedChangeListener { _, isNowChecked -> onChange(isNowChecked) }
        }
        addView(textBox, LinearLayout.LayoutParams(0, -2, 1f))
        addView(cb, LinearLayout.LayoutParams(dp(54), dp(48)))
    }

    private fun loadFolders(requiredIds: Set<String>? = null): List<FolderEntry> {
        val folders = cachedFolders ?: if (workspaceRepository.isDemoActive()) {
            DemoCatalog.current().folders.map { FolderEntry(it.id, it.name, it.childKeys) }
        } else {
            val ids = prefs.getStringSet("folder_ids", emptySet()) ?: emptySet()
            ids.mapNotNull { id ->
                val name = prefs.getString("folder_${id}_name", null) ?: return@mapNotNull null
                val children = (prefs.getStringSet("folder_${id}_children", emptySet()) ?: emptySet()).toList()
                FolderEntry(id, name, children)
            }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        }.also { cachedFolders = it }
        return if (requiredIds == null) folders else folders.filter { it.id in requiredIds }
    }

    private fun saveFolder(folder: FolderEntry) {
        if (workspaceRepository.isDemoActive()) { showDemoLockedFeedback(); return }
        val ids = (prefs.getStringSet("folder_ids", emptySet()) ?: emptySet()).toMutableSet()
        ids.add(folder.id)
        prefs.edit()
            .putStringSet("folder_ids", ids)
            .putString("folder_${folder.id}_name", folder.name)
            .putStringSet("folder_${folder.id}_children", folder.childKeys.toSet())
            .apply()
        // Bundle creation saves parents and immediately reloads them before creating children.
        // Never let that second pass observe the folder snapshot from before the parent was saved.
        cachedFolders = null
    }

    private fun deleteFolder(folderId: String) {
        val folders = loadFolders()
        val cleanup = FolderReferenceCleanup.remove(
            folderId = folderId,
            folderIds = (prefs.getStringSet("folder_ids", emptySet()) ?: emptySet()),
            dockKeys = loadDockItemKeys(),
            homeKeys = loadHomeItems().map { it.key },
            childrenByFolder = folders.associate { it.id to it.childKeys }
        )
        val edit = prefs.edit()
            .putStringSet("folder_ids", cleanup.folderIds)
            .remove("folder_${folderId}_name")
            .remove("folder_${folderId}_children")
        cleanup.childrenByFolder.forEach { (id, children) ->
            edit.putStringSet("folder_${id}_children", children.toSet())
        }
        edit.apply()
        saveDockItemKeys(cleanup.dockKeys)
        folderIconFile(folderId).delete()
        folderIconBitmapCache.remove(folderId)
        folderStudioStore.deleteState(folderId)
        saveHomeItems(loadHomeItems().filterNot { it.key == "folder:$folderId" })
        drawerFolderStack.removeAll { it == folderId }
    }

    private fun folderPreview(folder: FolderEntry): String {
        if (folder.childKeys.isEmpty()) return "Empty folder"
        val folders = loadFolders().associateBy { it.id }
        val names = folder.childKeys.take(4).mapNotNull { key ->
            when {
                key.startsWith("app:") -> appIndex[key.removePrefix("app:")]?.label
                key.startsWith("folder:") -> folders[key.removePrefix("folder:")]?.name?.let { "▣ $it" }
                else -> null
            }
        }
        val extra = (folder.childKeys.size - names.size).coerceAtLeast(0)
        return if (names.isEmpty()) "${folder.childKeys.size} items" else names.joinToString(", ") + if (extra > 0) ", +$extra" else ""
    }

    private fun wouldCreateFolderCycle(parentId: String, childId: String): Boolean {
        if (parentId == childId) return true
        val folders = loadFolders().associateBy { it.id }
        val queue = java.util.ArrayDeque<String>()
        queue.add(childId)
        val seen = mutableSetOf<String>()
        while (!queue.isEmpty()) {
            val current = queue.removeFirst()
            if (current == parentId) return true
            if (seen.add(current)) {
                folders[current]?.childKeys?.forEach { key ->
                    if (key.startsWith("folder:")) queue.add(key.removePrefix("folder:"))
                }
            }
        }
        return false
    }

    private fun buildBackupRestoreImportUi() {
        buildSettingsPage("Backup, restore, and import", onBack = { buildSystemSettingsUi() }) { list ->
            list.addView(settingsRow("Backup layout", "Coming next: save Elysium Home folders and launcher settings") {
                Toast.makeText(this, "Backup coming next", Toast.LENGTH_SHORT).show()
            })
            list.addView(settingsRow("Restore backup", "Coming next: restore an Elysium Home backup file") {
                Toast.makeText(this, "Restore coming next", Toast.LENGTH_SHORT).show()
            })
            addSettingsSection(list, "Import")
            list.addView(settingsRow("Import from other launchers", "Choose a backup file, then select folders, dock, and available settings") {
                openNovaBackupPicker()
            })
        }
    }

    private fun openNovaBackupPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/octet-stream", "application/zip", "application/x-zip-compressed", "application/vnd.nova.backup"))
        }
        try {
            startActivityForResult(intent, REQUEST_IMPORT_NOVA_BACKUP)
        } catch (e: Exception) {
            Toast.makeText(this, "Could not open file picker: ${e.javaClass.simpleName}", Toast.LENGTH_LONG).show()
        }
    }

    private fun previewNovaBackupImport(uri: Uri) {
        Toast.makeText(this, "Reading backup…", Toast.LENGTH_SHORT).show()
        thread {
            val preview = try {
                val dbFile = extractNovaDatabaseFromBackup(uri)
                val folders = parseNovaFolders(dbFile)
                val dockKeys = parseNovaDockItems(dbFile, folders)
                NovaBackupPreview(dbFile, folders, dockKeys, gesturesAvailable = false, error = "")
            } catch (e: Exception) {
                NovaBackupPreview(null, emptyList(), emptyList(), gesturesAvailable = false, error = e.message ?: e.javaClass.simpleName)
            }
            mainHandler.post {
                if (preview.dbFile == null) {
                    Toast.makeText(this, "Backup import failed: ${preview.error}", Toast.LENGTH_LONG).show()
                } else {
                    showNovaBackupImportChoices(preview)
                }
            }
        }
    }

    private fun showNovaBackupImportChoices(preview: NovaBackupPreview) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        val foldersBox = CheckBox(this).apply {
            text = "Folders (${preview.folders.size})"
            isChecked = preview.folders.isNotEmpty()
            isEnabled = preview.folders.isNotEmpty()
        }
        val dockBox = CheckBox(this).apply {
            text = "Dock items (${preview.dockKeys.size})"
            isChecked = preview.dockKeys.isNotEmpty()
            isEnabled = preview.dockKeys.isNotEmpty()
        }
        dockBox.setOnCheckedChangeListener { _, checked ->
            if (checked && preview.folders.isNotEmpty() && !foldersBox.isChecked) {
                foldersBox.isChecked = true
                Toast.makeText(this, "Dock folders need their folder structure too", Toast.LENGTH_SHORT).show()
            }
        }
        val gesturesBox = CheckBox(this).apply {
            text = if (preview.gesturesAvailable) "Gestures" else "Gestures (not found in this backup yet)"
            isChecked = preview.gesturesAvailable
            isEnabled = preview.gesturesAvailable
        }
        panel.addView(TextView(this).apply {
            text = "Choose what to import from the backup. Existing Elysium Home items in selected sections will be replaced."
            textSize = 14f
            setTextColor(Color.LTGRAY)
        })
        panel.addView(foldersBox)
        panel.addView(dockBox)
        panel.addView(gesturesBox)
        showStyledDialog(
            title = "Import from other launchers",
            message = null,
            content = panel,
            confirmLabel = "Import selected"
        ) {
            val imported = mutableListOf<String>()
            if (foldersBox.isChecked) {
                replaceFolders(preview.folders)
                imported.add("${preview.folders.size} folders")
            }
            if (dockBox.isChecked) {
                if (!foldersBox.isChecked && preview.folders.isNotEmpty()) {
                    replaceFolders(preview.folders)
                    imported.add("${preview.folders.size} folders for dock")
                }
                applyImportedDock(preview.dockKeys)
                imported.add("${preview.dockKeys.size} dock items")
            }
            Toast.makeText(this, if (imported.isEmpty()) "Nothing selected" else "Imported ${imported.joinToString(" · ")}", Toast.LENGTH_LONG).show()
            if (inSettings) buildBackupRestoreImportUi()
        }
    }

    private fun extractNovaDatabaseFromBackup(uri: Uri): File {
        val selectedFile = copyUriToCacheFile(uri, "nova-backup-selected")
        val directDbFile = File(cacheDir, "nova-backup-direct.db")
        selectedFile.copyTo(directDbFile, overwrite = true)
        try {
            SQLiteDatabase.openDatabase(directDbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                parseNovaDrawerGroups(db, emptyMap(), emptyMap(), emptyMap())
            }
            return directDbFile
        } catch (_: Exception) {
            // Not a raw SQLite DB; keep trying as a Nova backup archive.
        }

        ZipInputStream(selectedFile.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name.lowercase(Locale.US)
                if (!entry.isDirectory && (name.endsWith(".db") || name.contains("launcher"))) {
                    val dbFile = File(cacheDir, "nova-backup-extracted.db")
                    dbFile.outputStream().use { output -> zip.copyTo(output) }
                    try {
                        SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                            parseNovaDrawerGroups(db, emptyMap(), emptyMap(), emptyMap())
                            findNovaFavoritesTable(db)
                        }
                        return dbFile
                    } catch (_: Exception) {
                        // Keep scanning archive entries until we find a readable Nova DB.
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        throw IOException("No readable launcher database found inside backup")
    }

    private fun copyUriToCacheFile(uri: Uri, name: String): File {
        val file = File(cacheDir, name)
        contentResolver.openInputStream(uri)?.use { input ->
            file.outputStream().use { output -> input.copyTo(output) }
        } ?: throw IOException("Could not read selected file")
        return file
    }

    private fun parseNovaDockItems(dbFile: File, importedFolders: List<FolderEntry>): List<String> {
        val installedByFlat = allApps.associateBy { it.component.flattenToString() }
        val installedByPackageClass = allApps.associateBy { "${it.component.packageName}/${it.component.className}" }
        val installedByPackage = allApps.groupBy { it.packageName }
        val folderByName = importedFolders.associateBy { it.name.trim().lowercase(Locale.US) }
        SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            val table = findNovaFavoritesTable(db) ?: return emptyList()
            return readNovaRows(db, table)
                .filter { it.container == -101L }
                .sortedWith(compareBy<NovaRow> { it.screen }.thenBy { it.rank }.thenBy { it.cellX }.thenBy { it.id })
                .mapNotNull { row ->
                    if (row.itemType == 2) {
                        val rawFolderId = componentFromIntentUri(row.intent)?.let { novaFolderIdFromComponent(it) }
                        val groupId = rawFolderId?.let { novaGroupIdFromRawFolderId(it) }
                        val folderByGeneratedName = folderByName[row.title.trim().lowercase(Locale.US)]
                        val folder = folderByGeneratedName ?: groupId?.let { id ->
                            importedFolders.getOrNull((id - 2L).toInt())
                        }
                        folder?.let { "folder:${it.id}" }
                    } else {
                        val component = componentFromIntentUri(row.intent) ?: return@mapNotNull null
                        novaComponentToChildKey(component, emptyMap(), installedByFlat, installedByPackageClass, installedByPackage)
                    }
                }
                .distinct()
                .take(10)
        }
    }

    private fun applyImportedDock(dockKeys: List<String>) {
        val clean = dockKeys.filter { it.startsWith("app:") || it.startsWith("folder:") }.distinct().take(10)
        if (clean.isEmpty()) return
        val perPage = clean.size.coerceIn(1, 10)
        prefs.edit()
            .putInt("dock_items_per_page", perPage)
            .putInt("dock_page_count", 1)
            .apply()
        saveDockItemKeys(clean)
        dockCurrentPage = 0
    }

    private fun parseNovaFolders(dbFile: File): List<FolderEntry> {
        val installedByFlat = allApps.associateBy { it.component.flattenToString() }
        val installedByPackageClass = allApps.associateBy { "${it.component.packageName}/${it.component.className}" }
        val installedByPackage = allApps.groupBy { it.packageName }
        SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            parseNovaDrawerGroups(db, installedByFlat, installedByPackageClass, installedByPackage).takeIf { it.isNotEmpty() }?.let { return it }

            val table = findNovaFavoritesTable(db) ?: throw IOException("No compatible folder table found")
            val rows = readNovaRows(db, table)
            val referencedContainers = rows.map { it.container }.toSet()
            val folderRows = rows.filter { row ->
                row.itemType == 2 || (referencedContainers.contains(row.id) && row.title.isNotBlank())
            }.distinctBy { it.id }
            if (folderRows.isEmpty()) throw IOException("No folders found in backup")
            // Pass 1: create every folder shell from the database first, even if its
            // child apps fail to match this device. The folder structure matters.
            val rowToImportedId = folderRows.associate { it.id to UUID.randomUUID().toString() }
            val importedFoldersByRowId = folderRows.associate { folderRow ->
                folderRow.id to FolderEntry(
                    id = rowToImportedId.getValue(folderRow.id),
                    name = folderRow.title.ifBlank { "Imported folder" },
                    childKeys = emptyList()
                )
            }

            // Pass 2: organize the already-created folders by wiring child folders
            // and installed-app matches into each folder.
            return folderRows.map { folderRow ->
                val children = rows.filter { it.container == folderRow.id }.mapNotNull { child ->
                    if (rowToImportedId.containsKey(child.id)) {
                        "folder:${rowToImportedId.getValue(child.id)}"
                    } else {
                        val component = componentFromIntentUri(child.intent) ?: return@mapNotNull null
                        novaComponentToChildKey(component, rowToImportedId, installedByFlat, installedByPackageClass, installedByPackage)
                    }
                }.distinct()
                importedFoldersByRowId.getValue(folderRow.id).copy(childKeys = children)
            }
        }
    }

    private fun parseNovaDrawerGroups(
        db: SQLiteDatabase,
        installedByFlat: Map<String, AppEntry>,
        installedByPackageClass: Map<String, AppEntry>,
        installedByPackage: Map<String, List<AppEntry>>
    ): List<FolderEntry> {
        val groupColumns = tableColumns(db, "drawer_groups")
        val appGroupColumns = tableColumns(db, "appgroups")
        if (!groupColumns.contains("_id") || !groupColumns.contains("title") || !appGroupColumns.contains("groupId") || !appGroupColumns.contains("component")) return emptyList()

        val novaIdToImportedId = linkedMapOf<Long, String>()
        val novaIdToTitle = linkedMapOf<Long, String>()
        val hasCategoryId = groupColumns.contains("category_id")
        val hasFlags = groupColumns.contains("flags")
        val categoryClause = buildString {
            if (hasCategoryId) append(" AND category_id IS NULL")
            if (hasFlags) append(" AND (flags IS NULL OR (flags & 128) = 0)")
        }
        db.rawQuery("SELECT _id, title FROM drawer_groups WHERE groupType = 'FOLDER_APP_GROUP'$categoryClause ORDER BY _id", null).use { cursor ->
            val idCol = cursor.getColumnIndex("_id")
            val titleCol = cursor.getColumnIndex("title")
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                novaIdToImportedId[id] = UUID.randomUUID().toString()
                novaIdToTitle[id] = cursor.getStringOrBlank(titleCol).ifBlank { "Imported folder" }
            }
        }
        if (novaIdToImportedId.isEmpty()) return emptyList()

        // Pass 1: create every Nova folder shell before attempting to place apps
        // or nested folder references. This prevents folders like Photo/Photography
        // from disappearing just because the app component matching is imperfect.
        val importedFoldersByNovaId = novaIdToImportedId.keys.associateWith { groupId ->
            FolderEntry(
                id = novaIdToImportedId.getValue(groupId),
                name = novaIdToTitle.getValue(groupId),
                childKeys = emptyList()
            )
        }

        val childComponentsByGroup = linkedMapOf<Long, MutableList<String>>()
        db.rawQuery("SELECT groupId, component FROM appgroups ORDER BY groupId, _id", null).use { cursor ->
            val groupCol = cursor.getColumnIndex("groupId")
            val componentCol = cursor.getColumnIndex("component")
            while (cursor.moveToNext()) {
                val groupId = cursor.getLong(groupCol)
                val component = cursor.getStringOrBlank(componentCol)
                if (novaIdToImportedId.containsKey(groupId) && component.isNotBlank()) {
                    childComponentsByGroup.getOrPut(groupId) { mutableListOf() }.add(component)
                }
            }
        }

        // Pass 2: organize those folder shells with child folder links and apps.
        return novaIdToImportedId.keys.map { groupId ->
            val children = childComponentsByGroup[groupId].orEmpty().mapNotNull { component ->
                novaComponentToChildKey(component, novaIdToImportedId, installedByFlat, installedByPackageClass, installedByPackage)
            }.distinct()
            importedFoldersByNovaId.getValue(groupId).copy(childKeys = children)
        }
    }

    private fun novaComponentToChildKey(
        component: String,
        novaIdToImportedId: Map<Long, String>,
        installedByFlat: Map<String, AppEntry>,
        installedByPackageClass: Map<String, AppEntry>,
        installedByPackage: Map<String, List<AppEntry>>,
    ): String? {
        novaFolderIdFromComponent(component)?.let { rawFolderId ->
            return novaGroupIdFromRawFolderId(rawFolderId)?.let { groupId ->
                novaIdToImportedId[groupId]?.let { "folder:$it" }
            }
        }
        val cleanComponent = component.substringBefore("#")
        val cleanPackage = cleanComponent.substringBefore("/").takeIf { it.isNotBlank() }
        val app = installedByFlat[cleanComponent]
            ?: installedByPackageClass[cleanComponent]
            ?: installedByPackageClass[cleanComponent.replaceFirst("/.", "/${cleanComponent.substringBefore('/')}." )]
            ?: cleanPackage?.let { installedByPackage[it]?.firstOrNull() }
        return app?.let { "app:${it.component.flattenToString()}" }
    }

    private fun novaGroupIdFromRawFolderId(rawFolderId: Long): Long? {
        return if (rawFolderId < -200L) -rawFolderId - 200L else rawFolderId.takeIf { it > 0L }
    }

    private fun novaFolderIdFromComponent(component: String): Long? {
        if (component.isBlank()) return null
        Regex("FOLDER:([-0-9]+)").find(component)?.groupValues?.getOrNull(1)?.toLongOrNull()?.let { return it }
        Regex("FOLDER%3A([-0-9]+)").find(component)?.groupValues?.getOrNull(1)?.toLongOrNull()?.let { return it }
        return null
    }

    private fun findNovaFavoritesTable(db: SQLiteDatabase): String? {
        val tables = mutableListOf<String>()
        db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { cursor ->
            while (cursor.moveToNext()) tables.add(cursor.getString(0))
        }
        return tables.firstOrNull { table ->
            val columns = tableColumns(db, table)
            columns.contains("_id") && columns.contains("container") && columns.contains("intent") && columns.contains("title")
        } ?: tables.firstOrNull { it.equals("favorites", ignoreCase = true) }
    }

    private fun tableColumns(db: SQLiteDatabase, table: String): Set<String> {
        val safeName = table.replace("'", "''")
        val columns = mutableSetOf<String>()
        db.rawQuery("PRAGMA table_info('$safeName')", null).use { cursor ->
            val nameIndex = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) if (nameIndex >= 0) columns.add(cursor.getString(nameIndex))
        }
        return columns
    }

    private fun readNovaRows(db: SQLiteDatabase, table: String): List<NovaRow> {
        val safeTable = table.replace("\"", "\"\"")
        val rows = mutableListOf<NovaRow>()
        db.rawQuery("SELECT * FROM \"$safeTable\"", null).use { cursor ->
            val idCol = cursor.getColumnIndex("_id")
            val titleCol = cursor.getColumnIndex("title")
            val intentCol = cursor.getColumnIndex("intent")
            val itemTypeCol = cursor.getColumnIndex("itemType")
            val containerCol = cursor.getColumnIndex("container")
            val screenCol = cursor.getColumnIndex("screen")
            val cellXCol = cursor.getColumnIndex("cellX")
            val rankCol = cursor.getColumnIndex("rank")
            if (idCol < 0 || containerCol < 0 || intentCol < 0 || titleCol < 0) throw IOException("Favorites table is missing required columns")
            while (cursor.moveToNext()) {
                rows.add(NovaRow(
                    id = cursor.getLong(idCol),
                    title = cursor.getStringOrBlank(titleCol),
                    intent = cursor.getStringOrBlank(intentCol),
                    itemType = if (itemTypeCol >= 0 && !cursor.isNull(itemTypeCol)) cursor.getInt(itemTypeCol) else -1,
                    container = if (!cursor.isNull(containerCol)) cursor.getLong(containerCol) else Long.MIN_VALUE,
                    screen = if (screenCol >= 0 && !cursor.isNull(screenCol)) cursor.getInt(screenCol) else 0,
                    cellX = if (cellXCol >= 0 && !cursor.isNull(cellXCol)) cursor.getFloat(cellXCol) else 0f,
                    rank = if (rankCol >= 0 && !cursor.isNull(rankCol)) cursor.getInt(rankCol) else 0
                ))
            }
        }
        return rows
    }

    private fun componentFromIntentUri(intentUri: String): String? {
        if (intentUri.isBlank()) return null
        Regex("component=([^;]+)").find(intentUri)?.groupValues?.getOrNull(1)?.let { return Uri.decode(it) }
        return try {
            Intent.parseUri(intentUri, 0).component?.let { "${it.packageName}/${it.className}" }
        } catch (_: Exception) {
            null
        }
    }

    private fun replaceFolders(folders: List<FolderEntry>) {
        val existingIds = (prefs.getStringSet("folder_ids", emptySet()) ?: emptySet()).toSet()
        val edit = prefs.edit()
        existingIds.forEach { id ->
            edit.remove("folder_${id}_name")
            edit.remove("folder_${id}_children")
        }
        edit.putStringSet("folder_ids", folders.map { it.id }.toSet())
        folders.forEach { folder ->
            edit.putString("folder_${folder.id}_name", folder.name)
            edit.putStringSet("folder_${folder.id}_children", folder.childKeys.toSet())
        }
        edit.apply()
        drawerFolderStack.clear()
    }

    private fun android.database.Cursor.getStringOrBlank(column: Int): String = if (column >= 0 && !isNull(column)) getString(column).orEmpty() else ""

    /**
     * Theme is one cohesive editor with exactly three tabs: Global — the launcher-wide palette,
     * surfaces, and background every other look inherits; Folders — the global default folder style
     * plus the route to per-folder Folder Studio overrides; Icons — System / Icon Pack / Icon Forge
     * source selection and preview (docs/ICON_FORGE_MASTER_PLAN.md Phase 1). The tab bar is pinned
     * between the page header and the scroll body (subHeader) so it can't scroll away, and same-tab
     * control refreshes keep their scroll offset (retainScroll) instead of jumping to the top —
     * every pre-tab buildThemeSettingsUi() call site re-enters the active tab via [themeTab].
     */
    private fun buildThemeSettingsUi(resetScroll: Boolean = false) {
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(10))
        }
        listOf("global" to "Global", "fonts" to "Fonts", "folders" to "Folders", "icons" to "Icons").forEach { (key, label) ->
            tabBar.addView(Button(this).apply {
                text = label
                styleButton(primary = themeTab == key)
                setOnClickListener {
                    if (themeTab != key) {
                        themeTab = key
                        buildThemeSettingsUi(resetScroll = true)
                    }
                }
            }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        buildSettingsPage("Theme", subHeader = tabBar, retainScroll = !resetScroll) { list ->
            when (themeTab) {
                "folders" -> buildThemeFoldersTab(list)
                "icons" -> buildThemeIconsTab(list)
                "fonts" -> buildThemeFontsTab(list)
                else -> buildThemeGlobalTab(list)
            }
        }
    }

    /** Theme > Global: the launcher-wide visual language — Folders and Icons specialize it. */
    private fun buildThemeGlobalTab(list: LinearLayout) {
        addSettingsSection(list, "Wallpaper colors")
        list.addView(settingsRow("Match wallpaper colors", if (prefs.getBoolean("wallpaper_color_match", false)) "On · follows applied home wallpaper" else "Off · manual theme colors") {
            prefs.edit().putBoolean("wallpaper_color_match", !prefs.getBoolean("wallpaper_color_match", false)).apply()
            syncWallpaperTheme()
            buildThemeSettingsUi()
        })
        // Color swatches across the top — tap to retint icons, headers, and the Eden Aura smoke.
        addSettingsSection(list, "Accent color")
        list.addView(themeSwatchRow())

        // Surface tint — recolors the Sideblade, dock, folders, and cards. Blackout = pure black.
        addSettingsSection(list, "Surface tint")
        list.addView(surfaceSwatchRow())
    }

    private fun buildThemeFontsTab(list: LinearLayout) {
        val library = fontLibraryStore.load()
        addSettingsSection(list, "Accessibility")
        list.addView(settingsRow("Use system font everywhere", if (library.forceSystemFont) "On · overrides every assignment" else "Off") {
            fontLibraryStore.setForceSystemFont(!library.forceSystemFont)
            rebuildFontSurfaces()
        })
        addSettingsSection(list, "Global font")
        list.addView(fontSelectionRow("Global", library.global, false) {
            fontLibraryStore.setGlobal(it); rebuildFontSurfaces()
        })
        addSettingsSection(list, "Imported fonts")
        list.addView(settingsRow("Import font", "Copy a .ttf or .otf into Elysium's private library") { openFontPicker() })
        if (library.fonts.isEmpty()) list.addView(mutedSettingsLine("No fonts imported yet."))
        library.fonts.forEach { font ->
            val row = settingsRow(font.name, "Tap to rename or remove") { showFontActions(font) }
            applyTypefaceRecursively(row, typefaceForFont(font.id) ?: Typeface.DEFAULT)
            list.addView(row)
        }
    }

    private fun fontSelectionRow(title: String, selection: FontSelection, includeInherit: Boolean, onSelect: (FontSelection) -> Unit): View {
        val library = fontLibraryStore.load()
        val summary = when (selection.kind) {
            FontSelectionKind.INHERIT -> "Inherited"
            FontSelectionKind.SYSTEM -> "System default"
            FontSelectionKind.IMPORTED -> library.font(selection.fontId.orEmpty())?.name ?: "Missing font · safe fallback"
        }
        var row: View? = null
        row = settingsRow(title, summary) {
            val choices = mutableListOf<Pair<String, () -> Unit>>()
            if (includeInherit) choices += "Use inherited font" to { onSelect(FontSelection.INHERIT) }
            choices += "System default" to { onSelect(FontSelection.SYSTEM) }
            library.fonts.forEach { font -> choices += font.name to { onSelect(FontSelection.imported(font.id)) } }
            showStyledMenu(row ?: return@settingsRow, choices)
        }
        return row
    }

    private fun openFontPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("font/ttf", "font/otf", "application/x-font-ttf", "application/x-font-opentype"))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivityForResult(intent, REQUEST_IMPORT_FONT) }
            .onFailure { Toast.makeText(this, "Could not open font picker", Toast.LENGTH_SHORT).show() }
    }

    private fun onFontPicked(uri: Uri) {
        thread {
            val result = runCatching {
                val displayName = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                    ?: uri.lastPathSegment ?: "font.ttf"
                val ext = FontNaming.supportedExtension(displayName) ?: throw IOException("Choose a .ttf or .otf font")
                val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IOException("Could not read font")
                if (bytes.isEmpty() || bytes.size > 32 * 1024 * 1024) throw IOException("Font file is empty or too large")
                val probe = File(cacheDir, "font-probe-${UUID.randomUUID()}.$ext")
                probe.writeBytes(bytes); try { Typeface.createFromFile(probe) } finally { probe.delete() }
                val font = fontLibraryStore.registerFont(null, displayName) ?: throw IOException("Unsupported font")
                fontFile(font).apply { parentFile?.mkdirs(); writeBytes(bytes) }
                font
            }
            mainHandler.post { result.onSuccess { fontTypefaceCache.remove(it.id); Toast.makeText(this, "Imported ${it.name}", Toast.LENGTH_SHORT).show(); buildThemeSettingsUi() }
                .onFailure { Toast.makeText(this, it.message ?: "Could not import font", Toast.LENGTH_LONG).show() } }
        }
    }

    private fun showFontActions(font: ImportedFont) {
        showStyledMenu(root, listOf(
            "Rename" to { promptForText("Rename Font", font.name) { name -> fontLibraryStore.renameFont(font.id, name); buildThemeSettingsUi() } },
            "Remove" to { fontFile(font).delete(); fontTypefaceCache.remove(font.id); fontLibraryStore.removeFont(font.id); rebuildFontSurfaces() }
        ))
    }

    private fun fontFile(font: ImportedFont) = File(File(filesDir, "fonts"), font.fileName)
    private fun typefaceForFont(id: String): Typeface? {
        if (fontTypefaceCache.containsKey(id)) return fontTypefaceCache[id]
        val value = fontLibraryStore.load().font(id)?.let { runCatching { Typeface.createFromFile(fontFile(it)) }.getOrNull() }
        fontTypefaceCache[id] = value
        return value
    }
    private fun applyTypefaceRecursively(view: View, typeface: Typeface) {
        if (view is TextView && view.typeface !== typeface) view.typeface = typeface
        if (view is ViewGroup) repeat(view.childCount) { applyTypefaceRecursively(view.getChildAt(it), typeface) }
    }

    /**
     * GridView adapters, dock rebuilds, folder contents, popups, and several home layers create or
     * recycle TextViews after [setLauncherContent] returns. Re-apply the global font after each layout
     * pass so those late children inherit it too. The identity check in [applyTypefaceRecursively]
     * makes already-correct views a no-op.
     */
    private fun installLiveGlobalTypeface(rootView: View) {
        rootView.viewTreeObserver.addOnGlobalLayoutListener {
            if (rootView.isAttachedToWindow) applyTypefaceRecursively(rootView, globalTypeface())
        }
        rootView.post { applyTypefaceRecursively(rootView, globalTypeface()) }
    }

    private fun rebuildFontSurfaces() {
        fontTypefaceCache.clear()
        when { inSettings -> buildThemeSettingsUi(); inDrawer -> refreshDrawerItems(); else -> buildHomeUi() }
        syncSidebladeService()
    }

    /**
     * Theme > Folders: the global default folder appearance — same FolderStyleConfig/
     * FolderIconRenderer Folder Studio and the actual home/drawer folders use, so this can't drift
     * into a third look — plus the route into Folder Studio for folder-specific overrides.
     */
    private fun buildThemeFoldersTab(list: LinearLayout) {
        addSettingsSection(list, "Default folder style")
        buildDefaultFolderStyleSection(list)

        addSettingsSection(list, "Per-folder overrides")
        list.addView(settingsRow("Edit individual folders", "Open a folder in Folder Studio to override the default style above") {
            folderListReturnsToTheme = true
            buildFolderSettingsUi()
        })
    }

    /**
     * Theme > Icons (docs/ICON_FORGE_MASTER_PLAN.md): icon source selection, installed icon-pack
     * discovery/selection, Icon Forge style choice, and a preview of real installed apps rendered
     * through [resolveAppIcon] — the exact function loadApps() resolves every surface through, not
     * a preview-only renderer (plan §6: preview and real render must never drift). While
     * [IconForgeAvailability.FORGE_ENABLED] is off the forge chip and its controls are absent, and
     * a stale persisted forge selection reads back as System ([IconForgeSettings.effective]).
     */
    private fun buildThemeIconsTab(list: LinearLayout) {
        val settings = iconForgeSettingsStore.load().effective()

        val themed = ThemedAppIcons.enabled(prefs)
        list.addView(checkRow("Themed icons", "Use Elysium accent and surface", themed, false) { enabled ->
            prefs.edit().putBoolean(ThemedAppIcons.KEY, enabled).apply()
            loadApps()
            buildThemeSettingsUi()
        })
        if (themed) {
            list.addView(mutedSettingsLine("Follows Color Match. Turn off to restore your icon source."))
            addSettingsSection(list, "Preview")
            addIconsTabPreview(list, settings)
            return
        }
        addSettingsSection(list, "Icon source")
        list.addView(studioChipRow(IconRenderMode.selectable().map { it.key to it.label }, settings.renderMode.key) { key ->
            iconForgeSettingsStore.save(settings.copy(renderMode = IconRenderMode.fromKey(key)))
            loadApps()
            buildThemeSettingsUi()
        })

        when (settings.renderMode) {
            IconRenderMode.SYSTEM -> {
                list.addView(
                    mutedSettingsLine("Every app keeps the icon it ships with — exactly what the launcher renders today."),
                    LinearLayout.LayoutParams(-1, -2)
                )
            }
            IconRenderMode.ICON_PACK -> {
                addSettingsSection(list, "Icon pack")
                val packs = IconPackDiscovery.discover(PackageManagerIconPackQuerySource(packageManager))
                val bundledPack = IconPackDiscovery.bundledPack(packageName)
                val selected = settings.selectedIconPackPackage
                list.addView(settingsRow(
                    if (selected == null) "None · selected" else "None",
                    "Keep system icons"
                ) {
                    iconForgeSettingsStore.save(settings.copy(selectedIconPackPackage = null))
                    loadApps()
                    buildThemeSettingsUi()
                })
                list.addView(settingsRow(
                    bundledPack.label,
                    // Unlike a third-party pack this one has no misses: apps without a supplied
                    // Elysium icon are composed dynamically (see [elysiumFallbackIcon]).
                    if (bundledPack.packageName == selected) {
                        "Selected · built into Elysium Home · covers every app"
                    } else {
                        "Built into Elysium Home · covers every app"
                    }
                ) {
                    iconForgeSettingsStore.save(settings.copy(selectedIconPackPackage = bundledPack.packageName))
                    loadApps()
                    buildThemeSettingsUi()
                })
                if (packs.isEmpty()) {
                    list.addView(
                        mutedSettingsLine("No third-party icon packs found yet. The built-in Elysium pack above is always available."),
                        LinearLayout.LayoutParams(-1, -2)
                    )
                } else {
                    packs.forEach { pack ->
                        list.addView(settingsRow(
                            pack.label,
                            if (pack.packageName == selected) "Selected · ${pack.packageName}" else pack.packageName
                        ) {
                            iconForgeSettingsStore.save(settings.copy(selectedIconPackPackage = pack.packageName))
                            loadApps()
                            buildThemeSettingsUi()
                        })
                    }
                }
            }
            IconRenderMode.ICON_FORGE -> {
                addSettingsSection(list, "Forge style")
                list.addView(studioChipRow(IconForgeStyle.entries.map { it.key to it.label }, settings.forgeStyle.key) { key ->
                    iconForgeSettingsStore.save(settings.copy(forgeStyle = IconForgeStyle.fromKey(key)))
                    loadApps()
                    buildThemeSettingsUi()
                })
                list.addView(
                    mutedSettingsLine("Icons are re-forged deterministically onto a themed plate that follows your accent and surface colors. Balanced and Reimagined arrive in a later slice — until then every style renders the Faithful treatment."),
                    LinearLayout.LayoutParams(-1, -2)
                )
            }
        }

        addSettingsSection(list, "Preview")
        addIconsTabPreview(list, settings)
    }

    /**
     * The Icons-tab preview: a handful of real installed apps rendered through [resolveAppIcon].
     * When the selected pack's appfilter hasn't been parsed yet, kicks the background parse and
     * shows a loading row instead of blocking the main thread on a potentially huge XML file.
     */
    private fun addIconsTabPreview(list: LinearLayout, settings: IconForgeSettings) {
        val colors = ThemedAppIcons.colors(prefs)
        val selectedPack = if (colors == null && settings.renderMode == IconRenderMode.ICON_PACK) settings.selectedIconPackPackage else null
        if (selectedPack != null && iconPackResolverFor != selectedPack) {
            ensureIconPackResolver(selectedPack)
            list.addView(mutedSettingsLine("Loading icon pack…"), LinearLayout.LayoutParams(-1, -2))
            return
        }
        val resolver = if (selectedPack != null) iconPackResolver else null
        val sample = allApps.take(8)
        if (sample.isEmpty()) {
            list.addView(
                mutedSettingsLine("App scan still running — the preview appears once apps load."),
                LinearLayout.LayoutParams(-1, -2)
            )
            return
        }
        sample.chunked(4).forEach { rowApps ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(4), dp(6), dp(4), dp(6))
            }
            rowApps.forEach { entry ->
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                }
                cell.addView(ImageView(this).apply {
                    setImageDrawable(resolveAppIcon(entry, resolver, settings, colors))
                    bindWhileAttached(paletteBindings) {
                        ThemedAppIcons.colors(prefs)?.let { palette -> drawable?.let { ThemedAppIcons.retint(it, palette) } }
                    }
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }, LinearLayout.LayoutParams(dp(48), dp(48)))
                cell.addView(TextView(this).apply {
                    text = entry.label
                    setTextColor(C_MUTED)
                    textSize = 10f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER_HORIZONTAL
                }, LinearLayout.LayoutParams(-1, -2))
                row.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
            }
            list.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        if (resolver != null) {
            val matched = sample.count { resolver.hasEntryFor(it.component) }
            // The built-in pack covers its misses with the dynamic Elysium composition; a
            // third-party pack's misses genuinely do keep the stock icon.
            val unmatched = if (resolver.packPackageName == packageName) {
                "unmatched apps get a dynamic Elysium tile."
            } else {
                "unmatched apps keep their system icon."
            }
            list.addView(
                mutedSettingsLine("$matched of ${sample.size} previewed apps matched in this pack · $unmatched"),
                LinearLayout.LayoutParams(-1, -2)
            )
        }
    }

    /**
     * Parses the selected pack's appfilter off the main thread (plan §10: huge packs, Pi-class
     * hardware), then refreshes the Icons tab if it's still on screen. Switching packs mid-parse
     * changes [iconPackResolverLoadingFor], so the stale result is dropped instead of racing.
     */
    private fun ensureIconPackResolver(packPackageName: String) {
        if (iconPackResolverLoadingFor == packPackageName) return
        iconPackResolverLoadingFor = packPackageName
        thread {
            val resolver = IconPackResolver.load(packageManager, packPackageName)
            mainHandler.post {
                if (isDestroyed || isFinishing) return@post
                if (iconPackResolverLoadingFor != packPackageName) return@post
                iconPackResolverLoadingFor = null
                iconPackResolver = resolver
                iconPackResolverFor = packPackageName
                // The freshly parsed pack must reach the live surfaces, not just this tab's
                // preview: loadApps() snapshots these fields on the main thread and re-resolves.
                loadApps()
                if (inSettings && currentSettingsTitle == "Theme" && themeTab == "icons") buildThemeSettingsUi()
            }
        }
    }

    /**
     * THE per-app icon resolution hook (plan §4.2/§6): override → pack → forge → stock. Called by
     * loadApps()'s worker thread (the only production write of [AppEntry.icon]) and by the Theme >
     * Icons preview with the same saved settings — one implementation, so preview and live surfaces
     * can never drift. Deliberately parameter-driven: it reads no mutable Activity state (prefs and
     * the forge cache are thread-safe). Never returns the shared [AppEntry.sourceIcon] instance,
     * always a fresh clone (the [resolveMemberIcon] convention), so preview bounds can't corrupt
     * the live grid/dock/drawer.
     */
    private fun resolveAppIcon(entry: AppEntry, resolver: IconPackResolver?, settings: IconForgeSettings,
                               colors: ThemeGlyph.Palette? = ThemedAppIcons.colors(prefs)): Drawable {
        if (colors != null) return ThemedAppIcons.resolve(resources, entry.sourceIcon,
            entry.component.flattenToString(), entry.sourceStamp, dp(64), colors)
        val decision = IconResolution.decide(
            settings,
            entry.component.flattenToString(),
            packHasEntry = resolver?.hasEntryFor(entry.component) == true,
            packIsElysiumBundled = resolver?.packPackageName == packageName
        )
        when (decision) {
            IconResolutionDecision.ICON_PACK -> resolver?.resolve(entry.component)?.let { return it }
            IconResolutionDecision.ELYSIUM_FALLBACK -> elysiumFallbackIcon(entry)?.let { return it }
            IconResolutionDecision.ICON_FORGE -> forgedAppIcon(entry)?.let { return it }
            IconResolutionDecision.SYSTEM -> Unit
        }
        return entry.sourceIcon.constantState?.newDrawable(resources)?.mutate() ?: entry.sourceIcon
    }

    /**
     * The dynamic Elysium fallback (tools/icon_forge/LAYER_METHOD_LOCK.md): matte tile → paint
     * recolored from the app's own icon → one white letter, composed at runtime for any app the
     * built-in pack ships no supplied icon for. This replaces the retired bulk placeholder
     * generator — nothing is ever produced as a per-app PNG resource, so an arbitrary installed app
     * is covered with no asset work.
     *
     * Shares [IconForgeCache] (memory LRU + bounded disk, per-package invalidation) with the forge
     * path under its own [ElysiumFallbackIconSpec.TREATMENT] key segment, so the two treatments can
     * never collide. Unlike [forgedAppIcon] an unfingerprintable source doesn't abort: the accent
     * degrades to the deterministic package color and the icon still renders.
     */
    private fun elysiumFallbackIcon(entry: AppEntry): Drawable? {
        val componentKey = entry.component.flattenToString()
        val sourceHash = iconForgeCache.fingerprints.hashFor(componentKey, entry.sourceStamp) {
            IconForgeRenderer.sourceFingerprint(entry.sourceIcon, resources)
        } ?: ElysiumFallbackIconSpec.NO_SOURCE_HASH
        val letter = ElysiumFallbackMark.letterFor(entry.label, entry.packageName)
        val sizePx = dp(64)
        val key = IconForgeKeys.cacheKey(
            componentKey,
            sourceHash,
            ElysiumFallbackIconSpec.TREATMENT,
            ElysiumFallbackIconSpec.signature(letter),
            sizePx
        )
        val bitmap = iconForgeCache.get(key)
            ?: ElysiumFallbackIconRenderer
                .render(resources, entry.sourceIcon, entry.label, entry.packageName, sizePx)
                ?.also { iconForgeCache.put(key, it) }
            ?: return null
        return BitmapDrawable(resources, bitmap)
    }

    /**
     * The deterministic Icon Forge path (plan Phase 3, Faithful): fingerprint the stock source
     * (memoized by APK timestamp), build the §5 cache key, and render only on a true miss —
     * identical inputs always return the cached, pixel-identical bitmap. Returns null on any
     * failure (no constantState, draw error) so the caller falls back to stock: forging degrades,
     * never breaks an icon. Every style currently renders the Faithful treatment (Balanced/
     * Reimagined are later phases), so the key's treatment segment is fixed at "faithful" and a
     * style switch doesn't duplicate cache entries.
     */
    private fun forgedAppIcon(entry: AppEntry): Drawable? {
        val componentKey = entry.component.flattenToString()
        val sourceHash = iconForgeCache.fingerprints.hashFor(componentKey, entry.sourceStamp) {
            IconForgeRenderer.sourceFingerprint(entry.sourceIcon, resources)
        } ?: return null
        val recipe = IconForgeRecipe.derive(accentColor(), surfaceTint())
        val sizePx = dp(64)
        val key = IconForgeKeys.cacheKey(componentKey, sourceHash, "faithful", recipe.signature(), sizePx)
        val bitmap = iconForgeCache.get(key)
            ?: IconForgeRenderer.renderFaithful(entry.sourceIcon, recipe, sizePx, resources)
                ?.also { iconForgeCache.put(key, it) }
            ?: return null
        return BitmapDrawable(resources, bitmap)
    }

    /** See [pendingIconInvalidations] — runs on loadApps()'s worker thread, before any re-forging. */
    private fun drainPendingIconInvalidations() {
        val packages = synchronized(pendingIconInvalidations) {
            pendingIconInvalidations.toList().also { pendingIconInvalidations.clear() }
        }
        packages.forEach { iconForgeCache.invalidatePackage(it) }
    }

    private fun mutedSettingsLine(value: String): TextView = TextView(this).apply {
        text = value
        setTextColor(C_MUTED)
        textSize = 13f
        setPadding(dp(10), dp(4), dp(10), dp(12))
    }

    /**
     * Theme's "Folders" area: the global/default folder look, edited with the same controls, model,
     * and [FolderIconRenderer] renderer as a per-folder Folder Studio override (spec: "Global default
     * folder style in Theme"). There is no "Follow Default Style" switch here — this section *is* the
     * default — and no "Default" icon-source choice, since there's nothing above the global default to
     * inherit from. Folders with Follow Default Style on read [defaultFolderStyle] fresh on every
     * render, so saving a change here updates them the next time they're drawn; folders with their own
     * override are unaffected because they never call [defaultFolderStyle] for their own look.
     */
    private fun buildDefaultFolderStyleSection(list: LinearLayout) {
        var style = defaultFolderStyle()

        val previewView = FolderStudioPreviewView(this).apply {
            this.style = style
            childIcons = allApps.take(4).map { it.icon.constantState?.newDrawable(resources)?.mutate() ?: it.icon }
            customIcon = folderCustomIconBitmap(DEFAULT_FOLDER_STYLE_ID)
        }
        list.addView(FrameLayout(this).apply {
            setPadding(0, dp(4), 0, dp(14))
            addView(previewView, FrameLayout.LayoutParams(dp(88), dp(88)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        }, LinearLayout.LayoutParams(-1, -2))

        // Slider drags update the live preview and persist on every tick without rebuilding the whole
        // Theme page (a full rebuild per drag tick is what causes jank/scroll loss elsewhere).
        fun updateLive(transform: (FolderStyleConfig) -> FolderStyleConfig) {
            style = transform(style)
            saveDefaultFolderStyle(style)
            previewView.style = style
        }
        // Everything else (icon, toggles, colors, presets) shows/hides dependent rows, so it rebuilds
        // the Theme page the same way the rest of Theme's controls already do.
        fun updateAndRefresh(transform: (FolderStyleConfig) -> FolderStyleConfig) {
            saveDefaultFolderStyle(transform(style))
            buildThemeSettingsUi()
        }

        addSettingsSection(list, "App preview")
        list.addView(settingsRow(
            "Show App Preview Grid",
            if (style.showAppPreviewGrid) "On · shows up to four contained app icons inside default-style folders" else "Off · shows the folder icon below instead"
        ) {
            updateAndRefresh { it.copy(showAppPreviewGrid = !it.showAppPreviewGrid) }
        })

        addSettingsSection(list, "Folder icon")
        list.addView(TextView(this).apply {
            text = "Used when the app-preview grid is off, and for empty folders."
            setTextColor(C_MUTED)
            textSize = 12f
            setPadding(dp(10), 0, dp(10), dp(8))
        })
        list.addView(studioChipRow(
            listOf(FolderIconSource.BUILT_IN, FolderIconSource.CUSTOM).map { it.key to it.label },
            if (style.iconSource == FolderIconSource.CUSTOM) FolderIconSource.CUSTOM.key else FolderIconSource.BUILT_IN.key
        ) { key ->
            updateAndRefresh { it.copy(iconSource = FolderIconSource.fromKey(key)) }
        })
        if (style.iconSource == FolderIconSource.CUSTOM) {
            list.addView(settingsRow(
                "Custom image",
                if (hasCustomFolderIcon(DEFAULT_FOLDER_STYLE_ID)) "Tap to replace the picked image" else "Pick an image from this device"
            ) { openFolderIconPicker(DEFAULT_FOLDER_STYLE_ID) })
            if (hasCustomFolderIcon(DEFAULT_FOLDER_STYLE_ID)) {
                list.addView(settingsRow("Remove custom image", "Delete the picked image and switch to the built-in default icon") {
                    resetFolderIcon(DEFAULT_FOLDER_STYLE_ID)
                    buildThemeSettingsUi()
                })
            }
        } else {
            list.addView(folderIconStyleTileRow(style.builtInIconKey) { key ->
                updateAndRefresh { it.copy(builtInIconKey = key) }
            })
        }

        addSettingsSection(list, "Surface color")
        list.addView(studioColorSwatchRow(SURFACE_SWATCHES, style.surfaceColor) { color ->
            updateAndRefresh { it.copy(surfaceColor = color) }
        })

        addSettingsSection(list, "Accent color")
        list.addView(studioChipRow(listOf("launcher" to "Follow launcher accent"), if (style.accentColor == null) "launcher" else "custom") {
            updateAndRefresh { it.copy(accentColor = null) }
        })
        list.addView(studioColorSwatchRow(THEME_SWATCHES, style.accentColor ?: -1) { color ->
            updateAndRefresh { it.copy(accentColor = color) }
        })

        addSettingsSection(list, "Text color")
        list.addView(studioChipRow(listOf("light" to "Light text", "dark" to "Dark text"), if (style.textColor == FolderStyleConfig.DEFAULT_TEXT) "light" else "dark") { key ->
            updateAndRefresh { it.copy(textColor = if (key == "light") FolderStyleConfig.DEFAULT_TEXT else 0xFF121212.toInt()) }
        })

        addSettingsSection(list, "Transparency")
        list.addView(studioSliderRow("Surface opacity", style.transparencyPercent, 0, 100, "%") { value ->
            updateLive { it.copy(transparencyPercent = value) }
        })

        addSettingsSection(list, "Border")
        list.addView(settingsRow("Border", if (style.borderEnabled) "On" else "Off") {
            updateAndRefresh { it.copy(borderEnabled = !it.borderEnabled) }
        })
        if (style.borderEnabled) {
            list.addView(studioColorSwatchRow(THEME_SWATCHES + listOf(Color.WHITE, Color.BLACK), style.borderColor) { color ->
                updateAndRefresh { it.copy(borderColor = color) }
            })
            list.addView(studioSliderRow("Border width", style.borderWidthDp, 1, 6, "dp") { value ->
                updateLive { it.copy(borderWidthDp = value) }
            })
        }

        addSettingsSection(list, "Default visual preset")
        folderStudioStore.loadPresets().forEach { preset ->
            list.addView(settingsRow(preset.name, if (preset.isBuiltIn) "Built-in preset · tap to apply" else "Your preset · tap to apply") {
                saveDefaultFolderStyle(preset.style)
                buildThemeSettingsUi()
            })
        }

        list.addView(settingsRow("Reset to Elysium Defaults", "Restore the built-in default folder look · your saved presets stay untouched") {
            resetDefaultFolderStyle()
            buildThemeSettingsUi()
        })
    }


    /**
     * App-styled context menu (replaces the system PopupMenu): a dark [C_PANEL] card of [C_PANEL_SOFT]
     * rows anchored to [anchor], matching the settings pages. Each option is a label + its action.
     * Placement is viewport-aware: opens below the anchor when it fits, flips above when not, and is
     * clamped inside the window on every edge; menus taller than the screen scroll.
     */
    private val heldMenu = HeldMenu()
    private fun showStyledMenu(anchor: View, options: List<Pair<String, () -> Unit>>, preferAbove: Boolean = false): PopupWindow {
        val listColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val container = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            onPalette { background = roundPanel(C_PANEL, 16) }
            setPadding(dp(6), dp(6), dp(6), dp(6))
            addView(listColumn, ViewGroup.LayoutParams(-1, -2))
        }
        val popup = PopupWindow(container, dp(232), ViewGroup.LayoutParams.WRAP_CONTENT, true).also(heldMenu::configure)
        options.forEach { (label, action) ->
            listColumn.addView(TextView(this).apply {
                text = label
                setTextColor(C_TEXT)
                textSize = 15f
                setPadding(dp(14), dp(13), dp(14), dp(13))
                onPalette { background = roundPanel(C_PANEL_SOFT, 12) }
                isClickable = true
                setOnClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                    popup.dismiss()
                    action()
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(2), 0, dp(2)) })
        }
        applyTypefaceRecursively(container, globalTypeface())
        popup.elevation = dp(12).toFloat()
        popup.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        // Establish the entrance pose before PopupWindow mounts the content. Setting it afterward can
        // expose one fully-visible frame and make an otherwise matched animation feel like a snap.
        container.alpha = 0f
        container.translationY = dp(12).toFloat()
        anchor.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
        showPopupClamped(popup, container, anchor, dp(232), dp(8), preferAbove)
        container.post {
            container.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(260L)
                .start()
        }
        return popup
    }

    /**
     * Positions [popup] near [anchor] without ever clipping off-screen: prefers opening below the
     * anchor, flips above when below doesn't fit, and clamps x/y inside the anchor's window with
     * [marginPx] padding — covering status/nav bars, corners, and landscape. [content] is pre-measured
     * against the window height so over-tall menus get an exact, scrollable height instead of clipping.
     */
    private fun showPopupClamped(popup: PopupWindow, content: View, anchor: View, widthPx: Int, marginPx: Int, preferAbove: Boolean = false) {
        val windowW = anchor.rootView?.width?.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val windowH = anchor.rootView?.height?.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        val maxH = (windowH - marginPx * 2).coerceAtLeast(1)
        content.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST)
        )
        val menuH = content.measuredHeight.coerceAtMost(maxH)
        popup.height = menuH
        val loc = IntArray(2)
        anchor.getLocationInWindow(loc)
        val anchorBottom = loc[1] + anchor.height
        val anchorTop = loc[1]
        val y = when {
            preferAbove && anchorTop - menuH >= marginPx -> anchorTop - menuH
            preferAbove && anchorBottom + menuH <= windowH - marginPx -> anchorBottom
            !preferAbove && anchorBottom + menuH <= windowH - marginPx -> anchorBottom
            !preferAbove && anchorTop - menuH >= marginPx -> anchorTop - menuH
            anchorBottom + menuH <= windowH - marginPx -> anchorBottom
            anchorTop - menuH >= marginPx -> anchorTop - menuH
            else -> (windowH - marginPx - menuH).coerceAtLeast(marginPx)
        }
        val x = loc[0].coerceIn(marginPx, (windowW - marginPx - widthPx).coerceAtLeast(marginPx))
        popup.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y)
    }

    /**
     * App-styled centered chooser (replaces AlertDialog.setItems): a titled [C_PANEL] card with a
     * scrollable list of [C_PANEL_SOFT] option rows.
     */
    private fun showStyledChooser(title: String, options: List<Pair<String, () -> Unit>>) {
        val dialog = Dialog(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            onPalette { background = roundPanel(C_PANEL, 22) }
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }
        container.addView(TextView(this).apply {
            text = title
            setTextColor(C_TEXT)
            textSize = DialogVisualContract.TITLE_SIZE_SP
            setPadding(dp(4), 0, dp(4), dp(12))
        }, LinearLayout.LayoutParams(-1, -2))
        val listColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        options.forEach { (label, action) ->
            listColumn.addView(TextView(this).apply {
                text = label
                setTextColor(C_TEXT)
                textSize = 16f
                setPadding(dp(14), dp(13), dp(14), dp(13))
                onPalette { background = roundPanel(C_PANEL_SOFT, 14) }
                isClickable = true
                setOnClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                    dialog.dismiss()
                    action()
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(3), 0, dp(3)) })
        }
        container.addView(ScrollView(this).apply { addView(listColumn) }, LinearLayout.LayoutParams(-1, -2))
        applyTypefaceRecursively(container, globalTypeface())
        dialog.setContentView(container)
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.86f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
        container.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
    }

    private fun showStyledTextInput(
        title: String,
        initial: String,
        confirmLabel: String,
        hint: String = "",
        onConfirm: (String) -> Unit
    ) {
        val input = EditText(this).apply {
            setText(initial)
            this.hint = hint
            setTextColor(C_TEXT)
            setHintTextColor(C_MUTED)
            textSize = DialogVisualContract.BODY_SIZE_SP
            setSingleLine(true)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            onPalette { background = roundPanel(C_PANEL_SOFT, DialogVisualContract.BUTTON_RADIUS_DP) }
            if (initial.isNotEmpty()) selectAll()
        }
        showStyledDialog(
            title = title,
            message = null,
            content = input,
            confirmLabel = confirmLabel,
            onConfirm = { onConfirm(input.text.toString().trim()) }
        )
        input.requestFocus()
    }

    private fun showStyledConfirmation(title: String, message: String, confirmLabel: String, onConfirm: () -> Unit) {
        showStyledDialog(title, message, null, confirmLabel, onConfirm)
    }

    private fun showStyledDialog(
        title: String,
        message: String?,
        content: View?,
        confirmLabel: String,
        onConfirm: () -> Unit
    ) {
        val dialog = Dialog(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            onPalette { background = roundPanel(C_PANEL, DialogVisualContract.CORNER_RADIUS_DP) }
            setPadding(
                dp(DialogVisualContract.HORIZONTAL_PADDING_DP),
                dp(DialogVisualContract.TOP_PADDING_DP),
                dp(DialogVisualContract.HORIZONTAL_PADDING_DP),
                dp(DialogVisualContract.BOTTOM_PADDING_DP)
            )
        }
        container.addView(TextView(this).apply {
            text = title
            setTextColor(C_TEXT)
            textSize = DialogVisualContract.TITLE_SIZE_SP
        }, LinearLayout.LayoutParams(-1, -2))
        if (!message.isNullOrEmpty()) {
            container.addView(TextView(this).apply {
                text = message
                setTextColor(C_MUTED)
                textSize = DialogVisualContract.BODY_SIZE_SP
                setPadding(0, dp(10), 0, if (content == null) dp(18) else dp(12))
            }, LinearLayout.LayoutParams(-1, -2))
        } else if (content != null) {
            container.addView(android.widget.Space(this), LinearLayout.LayoutParams(1, dp(12)))
        }
        if (content != null) {
            container.addView(content, LinearLayout.LayoutParams(-1, -2))
            container.addView(android.widget.Space(this), LinearLayout.LayoutParams(1, dp(18)))
        }
        val buttons = LinearLayout(this).apply { gravity = Gravity.END }
        fun button(label: String, action: () -> Unit) = TextView(this).apply {
            text = label
            setTextColor(C_TEXT)
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(12), dp(18), dp(12))
            onPalette { background = roundPanel(C_PANEL_SOFT, DialogVisualContract.BUTTON_RADIUS_DP) }
            setOnClickListener { dialog.dismiss(); action() }
        }
        buttons.addView(button("Cancel") {})
        buttons.addView(button(confirmLabel, onConfirm), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        container.addView(buttons, LinearLayout.LayoutParams(-1, -2))
        applyTypefaceRecursively(container, globalTypeface())
        dialog.setContentView(container)
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            setDimAmount(DialogVisualContract.DIM_AMOUNT)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setLayout((resources.displayMetrics.widthPixels * DialogVisualContract.WIDTH_FRACTION).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    /** True while Simple mode is active and the user hasn't permanently dismissed the feature warning. */
    private fun simpleModeFeatureWarningNeeded(): Boolean =
        simpleModeEnabled() && !prefs.getBoolean("simple_mode_feature_warned", false)

    /**
     * Gate for features that predate Simple mode (Sideblade, widget sidebar). Enabling one while
     * Simple mode is on asks for acknowledgment first: OK proceeds once, "Don't show again"
     * proceeds and silences future prompts, Cancel leaves the feature off.
     */
    private fun maybeWarnSimpleModeFeature(onProceed: () -> Unit) {
        if (!simpleModeFeatureWarningNeeded()) { onProceed(); return }
        val dialog = Dialog(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            onPalette { background = roundPanel(C_PANEL, DialogVisualContract.CORNER_RADIUS_DP) }
            setPadding(
                dp(DialogVisualContract.HORIZONTAL_PADDING_DP),
                dp(DialogVisualContract.TOP_PADDING_DP),
                dp(DialogVisualContract.HORIZONTAL_PADDING_DP),
                dp(DialogVisualContract.BOTTOM_PADDING_DP)
            )
        }
        container.addView(TextView(this).apply {
            text = "Simple mode is on"
            setTextColor(C_TEXT)
            textSize = DialogVisualContract.TITLE_SIZE_SP
        }, LinearLayout.LayoutParams(-1, -2))
        container.addView(TextView(this).apply {
            text = "Simple mode and this feature will still work together, but styling may differ — and the intent of Simple mode is to stay limited."
            setTextColor(C_MUTED)
            textSize = DialogVisualContract.BODY_SIZE_SP
            setPadding(0, dp(10), 0, dp(18))
        }, LinearLayout.LayoutParams(-1, -2))
        val buttons = LinearLayout(this).apply { gravity = Gravity.END }
        fun button(label: String, action: () -> Unit) = TextView(this).apply {
            text = label
            setTextColor(C_TEXT)
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(12), dp(14), dp(12))
            onPalette { background = roundPanel(C_PANEL_SOFT, DialogVisualContract.BUTTON_RADIUS_DP) }
            setOnClickListener { dialog.dismiss(); action() }
        }
        buttons.addView(button("Don't show again") {
            prefs.edit().putBoolean("simple_mode_feature_warned", true).apply()
            onProceed()
        })
        buttons.addView(button("Cancel") {}, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        buttons.addView(button("OK", onProceed), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        container.addView(buttons, LinearLayout.LayoutParams(-1, -2))
        applyTypefaceRecursively(container, globalTypeface())
        dialog.setContentView(container)
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            setDimAmount(DialogVisualContract.DIM_AMOUNT)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setLayout((resources.displayMetrics.widthPixels * DialogVisualContract.WIDTH_FRACTION).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    /** Row of dark surface-tint swatches; the selected one gets a white ring. Retints all panels. */
    private fun surfaceSwatchRow(): View {
        val selected = surfaceTint()
        val labels = listOf("Neutral", "Blackout", "Midnight", "Teal", "Violet", "Ember", "Forest", "Umber")
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        SURFACE_SWATCHES.forEachIndexed { i, swatchColor ->
            val isSelected = swatchColor == selected
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setOnClickListener {
                    prefs.edit().putInt("theme_surface", swatchColor).apply()
                    buildThemeSettingsUi()
                }
            }
            val swatch = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(swatchColor)
                    if (isSelected) setStroke(dp(3), Color.WHITE)
                    else setStroke(dp(1), Color.argb(110, 255, 255, 255))
                }
            }
            tile.addView(swatch, LinearLayout.LayoutParams(dp(36), dp(36)))
            tile.addView(TextView(this).apply {
                text = labels.getOrElse(i) { "" }
                textSize = 10f
                setTextColor(if (isSelected) Color.WHITE else C_MUTED)
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, 0)
            })
            row.addView(tile, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(6), 0, dp(6), 0)
            })
        }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            onPalette { background = roundPanel(C_PANEL_SOFT, 18) }
            setPadding(dp(4), dp(6), dp(4), dp(6))
            addView(row)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(8)) }
        }
    }

    /** Horizontal row of circular accent swatches; the selected one gets a white ring. */
    private fun themeSwatchRow(): View {
        val selected = accentColor()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        THEME_SWATCHES.forEach { swatchColor ->
            val isSelected = swatchColor == selected
            val swatch = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(swatchColor)
                    if (isSelected) setStroke(dp(3), Color.WHITE)
                    else setStroke(dp(1), Color.argb(70, 255, 255, 255))
                }
                setOnClickListener {
                    prefs.edit()
                        .putInt("theme_accent", swatchColor)
                        .putInt("theme_surface", ThemeAccentPalette.surfaceFor(swatchColor))
                        .apply()
                    buildThemeSettingsUi()
                }
            }
            row.addView(swatch, LinearLayout.LayoutParams(dp(36), dp(36)).apply {
                setMargins(dp(5), 0, dp(5), 0)
            })
        }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            onPalette { background = roundPanel(C_PANEL_SOFT, 18) }
            setPadding(dp(4), dp(4), dp(4), dp(4))
            addView(row)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(8)) }
        }
    }

    /**
     * Row of built-in Theme folder-icon glyph tiles (Square/Rounded/Circle/Folder), each previewing the
     * glyph in the current accent via the shared [FolderIconRenderer]. Shared by the Theme
     * screen's global default-icon picker and Folder Studio's Built-in Icon source picker so both
     * choose from — and render — the exact same definitions.
     */
    private fun folderIconStyleTileRow(current: String, onPick: (String) -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(2), dp(4), dp(2))
        }
        FOLDER_ICON_STYLES.forEach { (key, label) ->
            val isSelected = key == current
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(10), dp(10), dp(10), dp(10))
                background = if (isSelected) {
                    GradientDrawable().apply {
                        cornerRadius = dp(16).toFloat()
                        setColor(Color.argb(36, Color.red(accentColor()), Color.green(accentColor()), Color.blue(accentColor())))
                        setStroke(dp(2), accentColor())
                    }
                } else roundPanel(C_PANEL_SOFT, 16)
                addView(ImageView(this@MainActivity).apply {
                    setImageDrawable(folderIconRenderer.themedGlyphDrawable(key))
                }, LinearLayout.LayoutParams(dp(40), dp(40)))
                addView(TextView(this@MainActivity).apply {
                    text = label
                    setTextColor(if (isSelected) C_TEXT else C_MUTED)
                    textSize = 11f
                    gravity = Gravity.CENTER
                    setPadding(0, dp(5), 0, 0)
                }, LinearLayout.LayoutParams(-2, -2))
                setOnClickListener { onPick(key) }
            }
            row.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply {
                setMargins(dp(4), 0, dp(4), 0)
            })
        }
        return row
    }

    private fun launcherRotationMode(): LauncherRotationMode = LauncherRotationPolicy.fromPersisted(
        prefs.getString("launcher_rotation_mode", null),
        prefs.getBoolean("allow_360_rotation", false)
    )

    /**
     * Makes the navigation bar genuinely transparent (no user setting): transparent color, the
     * API 29+ contrast-enforcement scrim off, and light/dark nav icons chosen from the effective
     * background behind the bar. Called from [enableImmersiveMode] (create/resume/focus/home-UI
     * rebuilds) and from the prefs listener when the wallpaper-driven theme colors move.
     */
    @Suppress("DEPRECATION")
    private fun applyNavigationBarTransparency() {
        val spec = NavigationBarTransparencyPolicy.spec(currentWallpaperColor())
        window.navigationBarColor = spec.color
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Kills the dark-gray scrim that made the old transparent request look opaque.
            window.isNavigationBarContrastEnforced = spec.contrastEnforced
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val flags = window.decorView.systemUiVisibility
            window.decorView.systemUiVisibility = if (spec.lightIcons) {
                flags and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
            } else {
                flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
        }
    }

    /**
     * Best wallpaper-derived color for the navigation bar: the system's WallpaperColors hint when
     * available (API 27+), otherwise the theme surface, which the wallpaper color-match pipeline
     * already derives from the artwork.
     */
    private var wallpaperColorListener: WallpaperManager.OnColorsChangedListener? = null

    private fun syncWallpaperTheme(colors: android.app.WallpaperColors? = null) {
        if (Build.VERSION.SDK_INT < 27 || !prefs.getBoolean("wallpaper_color_match", false)) return
        val palette = colors ?: runCatching {
            WallpaperManager.getInstance(this).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        }.getOrNull() ?: return
        val samples = listOfNotNull(palette.primaryColor, palette.secondaryColor, palette.tertiaryColor)
            .map { it.toArgb() }.toIntArray()
        val match = WallpaperColorMatcher.match(samples)
        if (accentColor() != match.accent || surfaceTint() != match.surface) {
            prefs.edit().putInt("theme_accent", match.accent).putInt("theme_surface", match.surface).apply()
            if (currentSettingsTitle == "Theme") buildThemeSettingsUi()
        }
    }

    private fun currentWallpaperColor(): Int? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            runCatching {
                WallpaperManager.getInstance(this).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
            }.getOrNull()?.primaryColor?.let { return it.toArgb() }
        }
        return surfaceTint()
    }

    private fun applyLauncherRotationPreference() {
        requestedOrientation = LauncherRotationPolicy.orientation(launcherRotationMode())
    }

    private fun selectLauncherRotationMode(mode: LauncherRotationMode) {
        prefs.edit()
            .putString("launcher_rotation_mode", mode.persistedValue)
            .remove("allow_360_rotation")
            .apply()
        applyLauncherRotationPreference()
        buildSystemSettingsUi()
    }

    private fun buildSystemSettingsUi() {
        buildSettingsPage("System") { list ->
            var rotationRow: View? = null
            rotationRow = settingsRow(
                "Screen orientation",
                launcherRotationMode().label
            ) {
                showStyledMenu(rotationRow ?: return@settingsRow, LauncherRotationMode.entries.map { mode ->
                    mode.label to { selectLauncherRotationMode(mode) }
                })
            }
            list.addView(rotationRow)
            list.addView(settingsRow("Immersive mode", immersiveModeSummary()) {
                val enabled = !immersiveModeEnabled()
                prefs.edit().putBoolean("immersive_mode", enabled).apply()
                enableImmersiveMode()
                buildSystemSettingsUi()
                showImmersiveModeGestureDialog(enabled)
            })
            list.addView(settingsRow("Debug", "Gesture test overlays and debug actions") {
                buildDebugSettingsUi()
            })
            list.addView(settingsRow("Backup, restore, and import", "Elysium Home backups and folder import from other launchers") {
                buildBackupRestoreImportUi()
            })
            list.addView(settingsRow("Reset", "Dock, gestures, folders, or the whole launcher") {
                buildResetSettingsUi()
            })
            list.addView(settingsRow("Refresh app list", "Rescan installed apps") {
                loadApps()
                Toast.makeText(this, "Refreshing apps", Toast.LENGTH_SHORT).show()
            })
            list.addView(settingsRow("Android default home", "Open system home-app settings") {
                openHomeSettings()
            })
        }
    }

    private fun buildAboutUi() {
        buildSettingsPage("About", onBack = { buildSettingsUi() }) { list ->
            addSettingsSection(list, "Elysium Home")
            val versionName = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "unknown"
            list.addView(TextView(this).apply {
                text = AboutContent.productDescription(versionName)
                setTextColor(C_MUTED)
                textSize = 13f
                setPadding(dp(10), dp(4), dp(10), dp(12))
            }, LinearLayout.LayoutParams(-1, -2))

            list.addView(settingsRow("Check for updates", "GitHub releases and update notifications") {
                val local = Intent(this, UpdateActivity::class.java).putExtra("project", packageName)
                if (checkSelfPermission(android.Manifest.permission.INTERNET) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    startActivity(local)
                } else {
                    val companion = Intent().setClassName("com.tmwrath.tmw", "com.tmwrath.tmw.UpdateActivity")
                        .putExtra("project", packageName)
                    runCatching { startActivity(companion) }.onFailure { startActivity(local) }
                }
            })
            addSettingsSection(list, "Credits & licenses")
            list.addView(TextView(this).apply {
                text = AboutContent.creditsIntroduction
                setTextColor(C_MUTED)
                textSize = 13f
                setPadding(dp(10), dp(4), dp(10), dp(10))
            }, LinearLayout.LayoutParams(-1, -2))
            list.addView(settingsRow("Android platform APIs", AboutContent.platformCreditSummary) {
                openCreditLink("https://developer.android.com")
            })
            list.addView(settingsRow("AndroidX Core-KTX", "Google · Apache License 2.0 · Kotlin extensions for core Android APIs") {
                openCreditLink("https://developer.android.com/jetpack/androidx/releases/core")
            })
            list.addView(settingsRow("Kotlin, Gradle, Android Gradle Plugin", "JetBrains / Gradle Inc. / Google · Apache License 2.0 · language and build tooling") {
                openCreditLink("https://kotlinlang.org")
            })

            addSettingsSection(list, "Made by T.M. Wrath")
            list.addView(TextView(this).apply {
                text = AboutContent.ownershipStatement
                setTextColor(C_MUTED)
                textSize = 12f
                setPadding(dp(10), dp(4), dp(10), dp(4))
            }, LinearLayout.LayoutParams(-1, -2))
        }
    }

    /** Opens a credit link; never crashes if no browser is available. */
    private fun openCreditLink(url: String) {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            Toast.makeText(this, "Could not open the link", Toast.LENGTH_SHORT).show()
        }
    }

    private fun buildSidebladeSettingsUi() {
        buildSettingsPage("Sideblade overlay", onBack = { buildSettingsUi() }) { list ->
            addSettingsSection(list, "Global overlay")
            list.addView(settingsRow("Enable Sideblade", sidebladeStatusSummary()) {
                if (!sidebladeEnabled() && !canDrawOverlays()) {
                    requestOverlayPermission()
                } else if (!sidebladeEnabled()) {
                    maybeWarnSimpleModeFeature {
                        prefs.edit().putBoolean("sideblade_enabled", true).apply()
                        syncSidebladeService()
                        buildSidebladeSettingsUi()
                    }
                } else {
                    prefs.edit().putBoolean("sideblade_enabled", false).apply()
                    syncSidebladeService()
                    buildSidebladeSettingsUi()
                }
            })
            if (!canDrawOverlays()) {
                list.addView(settingsRow("Grant overlay permission", "Required so Sideblade can appear over other apps") {
                    requestOverlayPermission()
                })
            }
            list.addView(settingsRow("Side", sidebladeSideLabel()) {
                cycleSidebladeSide()
                syncSidebladeService()
                buildSidebladeSettingsUi()
            })
            addNumberSetting(list, "Handle width", "Thickness of the Sideblade swipe bar", "sideblade_handle_width_dp", 24, 8, 200, 2, "dp")
            addNumberSetting(list, "Handle height", "Vertical size of the Sideblade swipe bar", "sideblade_handle_height_dp", 110, 40, 720, 20, "dp")
            addNumberSetting(list, "Distance from top", "How far down the Sideblade starts", "sideblade_top_dp", 220, 0, 900, 20, "dp")
            addNumberSetting(list, "Handle opacity", "How visible the collapsed Sideblade is", "sideblade_opacity", 170, 45, 255, 15, "")
            addSettingsSection(list, "Gestures")
            list.addView(settingsRow("Sideblade gestures", "Slide ${sidebladeInwardDirectionLabel()}, up, down, or tap") {
                buildSidebladeGestureSettingsUi()
            })
        }
    }

    private fun buildResetSettingsUi() {
        buildSettingsPage("Reset", onBack = { buildSystemSettingsUi() }) { list ->
            addSettingsSection(list, "Reset parts")
            list.addView(settingsRow("Reset dock", "Clear dock items and restore 6 items on 1 page") {
                confirmResetDock()
            })
            list.addView(settingsRow("Reset home gestures", "Restore all home gesture actions, zones, sensitivity, and debug overlays") {
                confirmResetHomeGestures()
            })
            list.addView(settingsRow("Reset folders", "Delete Elysium Home folders and remove folder dock links · apps stay installed") {
                confirmResetFolders()
            })
            addSettingsSection(list, "Full reset")
            list.addView(settingsRow("Reset launcher", "Factory reset all Elysium Home settings and layout") {
                confirmResetLauncher()
            })
        }
    }

    private fun confirmResetHomeGestures() {
        showStyledConfirmation(
            "Reset home gestures?",
            "This restores every home gesture, including the Home button action, activation zones, edge distances, tap timing, and debug-zone toggles.",
            "Reset"
        ) {
            resetHomeGestureSettings()
            Toast.makeText(this, "Home gestures reset", Toast.LENGTH_SHORT).show()
            buildResetSettingsUi()
        }
    }

    private fun confirmResetFolders() {
        showStyledConfirmation(
            "Reset folders?",
            "This deletes Elysium Home folders and removes folder shortcuts from the dock. Apps are not uninstalled.",
            "Reset"
        ) {
            resetFolderSettings()
            Toast.makeText(this, "Folders reset", Toast.LENGTH_SHORT).show()
            buildResetSettingsUi()
        }
    }

    private fun confirmResetLauncher() {
        showStyledConfirmation(
            "Reset launcher?",
            "Are you sure? This factory-resets Elysium Home: dock, folders, gestures, debug/system toggles, and imported layout/settings. Apps are not uninstalled.",
            "Reset launcher"
        ) {
            workspaceRepository.factoryReset()
            favoriteKeys.clear()
            allApps.clear()
            shownItems.clear()
            drawerFolderStack.clear()
            debugGestureEvents.clear()
            debugGesturePassed.clear()
            debugGestureSessionStart = 0L
            dockCurrentPage = 0
            homeLastTapTime = 0L
            loadApps()
            enableImmersiveMode()
            Toast.makeText(this, "Launcher reset", Toast.LENGTH_LONG).show()
            buildHomeUi()
        }
    }

    private fun resetHomeGestureSettings() {
        val edit = prefs.edit()
        (listOf(homeButtonGestureSpec()) + homeGestureSpecs()).forEach { spec ->
            edit.putString(homeGesturePref(spec, "location"), spec.defaultLocation)
            edit.putInt(homeGesturePref(spec, "size_dp"), spec.defaultWidth)
            edit.putInt(homeGesturePref(spec, "width_dp"), spec.defaultWidth)
            edit.putInt(homeGesturePref(spec, "height_dp"), spec.defaultHeight)
            edit.putInt(homeGesturePref(spec, "sensitivity_dp"), spec.defaultSensitivity)
            edit.putInt(homeGesturePref(spec, "edge_distance_dp"), 0)
            edit.putString(homeGesturePref(spec, "action"), spec.defaultAction)
            edit.putBoolean(homeGesturePref(spec, "debug_zone"), true)
        }
        edit.apply()
        homeLastTapTime = 0L
    }

    private fun resetFolderSettings() {
        val ids = (prefs.getStringSet("folder_ids", emptySet()) ?: emptySet()).toSet()
        val edit = prefs.edit().putStringSet("folder_ids", emptySet())
        ids.forEach { id ->
            edit.remove("folder_${id}_name")
            edit.remove("folder_${id}_children")
        }
        edit.apply()
        val dockWithoutFolders = loadDockItemKeys().filterNot { it.startsWith("folder:") }
        saveDockItemKeys(dockWithoutFolders)
        drawerFolderStack.clear()
    }

    // The live settings-page ScrollView, so a page rebuilt in place (retainScroll) can restore its
    // offset instead of jumping to the top — the folderStudioScroll pattern, generalized.
    private var settingsScroll: ScrollView? = null

    private fun buildSettingsPage(
        titleText: String,
        backLabel: String = "Back",
        onBack: () -> Unit = { buildSettingsUi() },
        // Optional view pinned between the page header and the scrolling body — Theme's tab bar
        // lives here so it can never scroll off-screen.
        subHeader: View? = null,
        retainScroll: Boolean = false,
        fill: (LinearLayout) -> Unit
    ) {
        // Only a same-page rebuild (control tap re-entering the same title) restores the offset;
        // navigating in from elsewhere always starts at the top.
        val savedScrollY = if (retainScroll && currentSettingsTitle == titleText) settingsScroll?.scrollY ?: 0 else 0
        inDrawer = false
        inSettings = true
        currentSettingsTitle = titleText
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(34), dp(18), dp(18))
            // The page backing is a single edge-to-edge scrim, not a giant card. A roundPanel here
            // adds a stroke around the physical viewport; the list's own panel then ends at its
            // content height, making the lower settings area look uncovered.
            onPalette { setBackgroundColor(surfaceColor(205, 0.05f)) }
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(14))
        }
        val title = TextView(this).apply {
            text = titleText
            onPalette { setTextColor(C_GOLD) }
            textSize = 30f
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        }
        val headerAction = SettingsHeaderPolicy.actionFor(backLabel)
        val back = Button(this).apply {
            text = backLabel
            contentDescription = backLabel
            textSize = 14f
            styleButton(primary = headerAction == SettingsHeaderAction.DONE)
            setOnClickListener { onBack() }
        }
        header.addView(title, LinearLayout.LayoutParams(0, dp(54), 1f))
        header.addView(back, LinearLayout.LayoutParams(dp(112), dp(46)))

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.TRANSPARENT)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        fill(list)

        val scroll = ScrollView(this).apply {
            setFillViewport(false)
            addView(list, ViewGroup.LayoutParams(-1, -2))
        }
        settingsScroll = scroll
        if (savedScrollY > 0) scroll.post { scroll.scrollTo(0, savedScrollY) }

        root.addView(header, LinearLayout.LayoutParams(-1, -2))
        subHeader?.let { root.addView(it, LinearLayout.LayoutParams(-1, -2)) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setLauncherContent(root, debugOverlay = null)
        enableImmersiveMode()
    }

    private fun addSettingsSection(list: LinearLayout, title: String) {
        list.addView(TextView(this).apply {
            text = title
            onPalette { setTextColor(C_GOLD) }
            textSize = 13f
            letterSpacing = 0.08f
            setPadding(dp(8), dp(14), dp(8), dp(6))
        }, LinearLayout.LayoutParams(-1, -2))
    }

    private fun showSettingsPlaceholder(name: String) {
        Toast.makeText(this, "$name coming next", Toast.LENGTH_SHORT).show()
    }

    private fun demoShowcaseEnabled(): Boolean = prefs.getBoolean(DemoShowcaseVisibility.PREF_ENABLED, false)

    private fun visibleWorkspaces() = DemoShowcaseVisibility.visibleWorkspaces(
        workspaceRepository.list(),
        demoShowcaseEnabled()
    )

    private fun debugGesturesEnabled(): Boolean = prefs.getBoolean("debug_gestures", false)

    private fun homeGestureActionValue(spec: HomeGestureSpec): String = prefs.getString(homeGesturePref(spec, "action"), spec.defaultAction) ?: spec.defaultAction
    private fun homeGestureActionLabel(spec: HomeGestureSpec): String = gestureActionDisplayLabel(homeGestureActionValue(spec))

    private fun homeGestureDebugZoneEnabled(spec: HomeGestureSpec): Boolean = prefs.getBoolean(homeGesturePref(spec, "debug_zone"), true)

    private fun sidebladeEnabled(): Boolean = if (workspaceRepository.isDemoActive()) {
        DemoCatalog.current().sidebladeEnabled
    } else {
        prefs.getBoolean("sideblade_enabled", false)
    }

    private fun canDrawOverlays(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)

    private fun sidebladeStatusSummary(): String = when {
        !canDrawOverlays() -> "Permission needed · Display over other apps"
        sidebladeEnabled() -> "On · ${sidebladeSideLabel()} · slide ${sidebladeInwardDirectionLabel()} opens app drawer overlay"
        else -> "Off · global swipe bar over other apps"
    }

    private fun sidebladeSideLabel(): String = if ((prefs.getString("sideblade_side", "right") ?: "right") == "left") "Left side" else "Right side"

    private fun sidebladeInwardDirectionLabel(): String = if ((prefs.getString("sideblade_side", "right") ?: "right") == "left") "right" else "left"

    private fun sidebladeActions(): List<String> = listOf("None", "Open app drawer overlay", "Toggle app drawer overlay", "Close app drawer overlay", "Refresh app list")

    private fun sidebladeGestureActionValue(gesture: String): String {
        val default = if (gesture == "inward" || gesture == "tap") "Open app drawer overlay" else "None"
        return prefs.getString("sideblade_${gesture}_action", default) ?: default
    }

    private fun sidebladeGestureActionLabel(gesture: String): String = gestureActionDisplayLabel(sidebladeGestureActionValue(gesture))

    private fun gestureActionDisplayLabel(value: String): String = GestureActionContract.label(
        value,
        allApps.associate { it.component.flattenToString() to it.label },
        workspaceRepository.list().associate { it.id to it.name }
    )

    private fun cycleSidebladeSide() {
        val current = prefs.getString("sideblade_side", "right") ?: "right"
        prefs.edit().putString("sideblade_side", if (current == "right") "left" else "right").apply()
    }

    private fun resetSidebladeGestureSettings() {
        prefs.edit()
            .putString("sideblade_inward_action", "Open app drawer overlay")
            .putString("sideblade_tap_action", "Open app drawer overlay")
            .putString("sideblade_up_action", "None")
            .putString("sideblade_down_action", "None")
            .putString("sideblade_outward_action", "None")
            .apply()
    }

    private fun syncSidebladeService() {
        val intent = Intent(this, SidebladeService::class.java)
        if (sidebladeEnabled() && canDrawOverlays()) {
            startService(intent)
        } else {
            stopService(intent)
        }
    }

    private fun requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            try {
                startActivity(intent)
                Toast.makeText(this, "Enable Display over other apps for Sideblade", Toast.LENGTH_LONG).show()
            } catch (_: Throwable) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
            }
        }
    }

    private fun availableHomeGestureActions(spec: HomeGestureSpec): List<String> {
        val actions = GestureActionContract.builtIns.toMutableList()
        if (debugGesturesEnabled()) actions.add("Debug beep")
        val current = homeGestureActionLabel(spec)
        if (current.isNotBlank() && current !in actions) actions.add(current)
        return actions
    }

    private fun playDebugBeep() {
        try {
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 110)
        } catch (_: Throwable) {
            Toast.makeText(this, "Debug beep", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startDebugGestureSession() {
        debugGestureEvents.clear()
        debugGesturePassed.clear()
        debugGestureSessionStart = System.currentTimeMillis()
        recordDebugGestureTrigger("Debug session started")
    }

    private fun recordDebugGestureTrigger(name: String, action: String = "") {
        if (!debugGesturesEnabled()) return
        if (debugGestureSessionStart == 0L) debugGestureSessionStart = System.currentTimeMillis()
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        val suffix = if (action.isBlank()) "" else " | action=$action"
        debugGestureEvents.add("$timestamp | $name$suffix")
        if (action == "Debug beep") debugGesturePassed.add(name)
    }

    private fun debugGestureResultRows(): List<Pair<String, String>> {
        val rows = mutableListOf<Pair<String, String>>()
        homeButtonGestureSpec().let { spec ->
            val name = "Home: ${spec.title}"
            val action = homeGestureActionLabel(spec)
            val status = when {
                action != "Debug beep" -> "Not Tested"
                debugGesturePassed.contains(name) -> "Passed"
                else -> "Not Passed"
            }
            rows.add(name to status)
        }
        homeGestureSpecs().forEach { spec ->
            val name = "Home: ${spec.title}"
            val action = homeGestureActionLabel(spec)
            val status = when {
                action != "Debug beep" -> "Not Tested"
                debugGesturePassed.contains(name) -> "Passed"
                else -> "Not Passed"
            }
            rows.add(name to status)
        }
        rows.add("Home: Long press empty screen" to "Not Tested")
        return rows
    }

    private fun finishDebugGestureSession(): String {
        recordDebugGestureTrigger("Debug session ended")
        val started = if (debugGestureSessionStart > 0L) Date(debugGestureSessionStart) else Date()
        val startStamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(started)
        val fileStamp = SimpleDateFormat("yyyy-MM-dd-HHmmss", Locale.US).format(Date())
        val fileName = "debug-test-$fileStamp.txt"
        val body = buildString {
            appendLine("Elysium Home gesture debug test")
            appendLine("started=$startStamp")
            appendLine("ended=${SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date())}")
            appendLine("events=${debugGestureEvents.size}")
            appendLine()
            appendLine("Gesture test results")
            debugGestureResultRows().forEach { (name, status) -> appendLine("$status | $name") }
            appendLine()
            appendLine("Successful trigger log")
            if (debugGestureEvents.isEmpty()) appendLine("No successful gesture triggers recorded.")
            debugGestureEvents.forEachIndexed { index, event -> appendLine("${index + 1}. $event") }
        }
        writeDocumentsAphelionFile(fileName, body)
        debugGestureEvents.clear()
        debugGesturePassed.clear()
        debugGestureSessionStart = 0L
        return fileName
    }

    private fun writeDocumentsAphelionFile(fileName: String, body: String) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "Documents/Aphelion")
                }
                val uri = contentResolver.insert(MediaStore.Files.getContentUri("external"), values)
                if (uri != null) contentResolver.openOutputStream(uri)?.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            } else {
                @Suppress("DEPRECATION")
                val dir = File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOCUMENTS), "Aphelion")
                dir.mkdirs()
                File(dir, fileName).writeText(body)
            }
        } catch (e: Throwable) {
            try {
                File(filesDir, fileName).writeText(body)
                Toast.makeText(this, "Documents write failed; saved internal fallback", Toast.LENGTH_LONG).show()
            } catch (_: Throwable) {
                Toast.makeText(this, "Could not write debug file: ${e.javaClass.simpleName}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun performHomeGestureAction(spec: HomeGestureSpec): Boolean {
        if (!homeGestureEnabled(spec)) return false
        val action = homeGestureActionValue(spec)
        recordDebugGestureTrigger("Home: ${spec.title}", gestureActionDisplayLabel(action))
        when (action) {
            "Open app drawer" -> buildDrawerUi()
            "Open settings" -> buildSettingsUi()
            GestureAction.TOGGLE_DOCK -> { prefs.edit().putBoolean("dock_enabled", !dockEnabled()).apply(); buildHomeUi() }
            GestureAction.TOGGLE_WIDGET_SIDEBAR -> if (widgetSidebarPanel == null) openWidgetSidebar() else closeWidgetSidebar()
            GestureAction.OPEN_SIDEBLADE -> startService(Intent(this, SidebladeService::class.java).setAction(SidebladeService.ACTION_OPEN_DRAWER))
            "Debug beep" -> {
                playDebugBeep()
                Toast.makeText(this, spec.title, Toast.LENGTH_SHORT).show()
            }
            else -> {
                GestureActionContract.appComponent(action)?.let { flat ->
                    val component = ComponentName.unflattenFromString(flat) ?: return false
                    launchApp(allApps.firstOrNull { it.component == component } ?: return false); return true
                }
                GestureActionContract.workspaceId(action)?.let { id ->
                    if (workspaceRepository.list().none { it.id == id }) return false
                    switchWorkspace(id); return true
                }
                return false
            }
        }
        return true
    }

    private fun homeButtonGestureSpec(): HomeGestureSpec = HomeGestureSpec(
        "home_button_again",
        "Home button on home screen",
        "Press Home from anywhere to return to the launcher home screen. Press Home again while already on the launcher home screen to run this action.",
        "system",
        "center",
        0,
        0,
        0,
        "None"
    )

    private fun edgeHomeGestureKeys(): Set<String> = linkedSetOf(
        "swipe_up_bottom_middle",
        "swipe_left_to_center",
        "swipe_right_to_center",
        "swipe_down_top_middle",
        "swipe_down_left_side",
        "swipe_down_right_side",
        "swipe_up_left_side",
        "swipe_up_right_side"
    )

    private fun homeGestureSpecs(): List<HomeGestureSpec> = listOf(
        HomeGestureSpec("double_tap_center", "Double tap center", "Double tap the center of the home screen", "tap", "center", 360, 360, 220),
        HomeGestureSpec("double_tap_top_left", "Double tap top left", "Double tap the top-left corner of the home screen", "tap", "top_left", 260, 260, 220),
        HomeGestureSpec("double_tap_top_right", "Double tap top right", "Double tap the top-right corner of the home screen", "tap", "top_right", 260, 260, 220),
        HomeGestureSpec("double_tap_bottom_left", "Double tap bottom left", "Double tap the bottom-left corner of the home screen", "tap", "bottom_left", 260, 260, 220),
        HomeGestureSpec("double_tap_bottom_right", "Double tap bottom right", "Double tap the bottom-right corner of the home screen", "tap", "bottom_right", 260, 260, 220),
        HomeGestureSpec("double_tap_slide_left", "Double tap + slide left", "Tap once, then tap again and slide left", "double_slide", "center", 420, 520, 120),
        HomeGestureSpec("double_tap_slide_right", "Double tap + slide right", "Tap once, then tap again and slide right", "double_slide", "center", 420, 520, 120),
        HomeGestureSpec("swipe_left_to_center", "Swipe from left to center", "Single-finger swipe inward from the left side", "swipe", "left", 160, 520, 120),
        HomeGestureSpec("swipe_right_to_center", "Swipe from right to center", "Single-finger swipe inward from the right side", "swipe", "right", 160, 520, 120),
        // Height 460 (was 130): the old sliver sat almost entirely behind the dock, so the swipe
        // only registered when started at the very bottom edge. The zone now reaches from the
        // bottom up to roughly mid-screen, so the swipe can start where thumbs actually rest.
        HomeGestureSpec("swipe_up_bottom_middle", "Swipe up from bottom of screen", "Single-finger swipe up starting anywhere between the middle of the screen and the bottom", "swipe", "bottom_center", 360, 460, 90, "Open app drawer"),
        HomeGestureSpec("swipe_down_top_middle", "Swipe down from top middle", "Single-finger swipe down from the top middle. Disabled while immersive mode is on so Android can keep its system shade gesture.", "swipe", "top_center", 360, 130, 90),
        HomeGestureSpec("swipe_down_left_side", "Swipe down left side", "Single-finger swipe down on the left side", "swipe", "left", 120, 520, 90),
        HomeGestureSpec("swipe_down_right_side", "Swipe down right side", "Single-finger swipe down on the right side", "swipe", "right", 120, 520, 90),
        HomeGestureSpec("swipe_up_left_side", "Swipe up left side", "Single-finger swipe up on the left side", "swipe", "left", 120, 520, 90),
        HomeGestureSpec("swipe_up_right_side", "Swipe up right side", "Single-finger swipe up on the right side", "swipe", "right", 120, 520, 90),
        HomeGestureSpec("two_finger_swipe_up_middle", "Two-finger swipe up middle", "Two-finger swipe up in the middle of the screen", "two_swipe", "center", 420, 520, 120),
        HomeGestureSpec("two_finger_swipe_down_middle", "Two-finger swipe down middle", "Two-finger swipe down in the middle of the screen", "two_swipe", "center", 420, 520, 120),
        HomeGestureSpec("two_finger_swipe_left_middle", "Two-finger swipe left middle", "Two-finger swipe left across the middle of the screen", "two_swipe", "center", 420, 520, 120),
        HomeGestureSpec("two_finger_swipe_right_middle", "Two-finger swipe right middle", "Two-finger swipe right across the middle of the screen", "two_swipe", "center", 420, 520, 120),
        HomeGestureSpec("single_swipe_up_middle", "Single-finger swipe up middle", "Single-finger swipe up in the middle of the screen", "swipe", "center", 420, 520, 120),
        HomeGestureSpec("single_swipe_down_middle", "Single-finger swipe down middle", "Single-finger swipe down in the middle of the screen", "swipe", "center", 420, 520, 120),
        HomeGestureSpec("single_swipe_left_middle", "Single-finger swipe left middle", "Single-finger swipe left across the middle of the screen", "swipe", "center", 420, 520, 120),
        HomeGestureSpec("single_swipe_right_middle", "Single-finger swipe right middle", "Single-finger swipe right across the middle of the screen", "swipe", "center", 420, 520, 120),
        HomeGestureSpec("pinch_in_tr_bl", "Pinch in top-right/bottom-left", "Two-finger pinch inward with one finger top-right and one bottom-left", "pinch", "diag_tr_bl", 260, 260, 80),
        HomeGestureSpec("pinch_out_tr_bl", "Pinch out top-right/bottom-left", "Two-finger pinch outward with one finger top-right and one bottom-left", "pinch", "diag_tr_bl", 260, 260, 80),
        HomeGestureSpec("pinch_in_tl_br", "Pinch in top-left/bottom-right", "Two-finger pinch inward with one finger top-left and one bottom-right", "pinch", "diag_tl_br", 260, 260, 80),
        HomeGestureSpec("pinch_out_tl_br", "Pinch out top-left/bottom-right", "Two-finger pinch outward with one finger top-left and one bottom-right", "pinch", "diag_tl_br", 260, 260, 80),
        HomeGestureSpec("rotate_clockwise", "Two-finger rotate clockwise", "Two fingers rotate clockwise on the home screen", "rotate", "center", 620, 620, 35),
        HomeGestureSpec("rotate_counter_clockwise", "Two-finger rotate counter-clockwise", "Two fingers rotate counter-clockwise on the home screen", "rotate", "center", 620, 620, 35)
    )

    private fun homeGestureRow(spec: HomeGestureSpec): View = settingsRow(
        spec.title,
        if (homeGestureEnabled(spec)) homeGestureSummary(spec)
        else "Disabled while immersive mode is on · turn immersive mode off to use it"
    ) { buildHomeGestureEditorUi(spec) }

    private fun homeGesturePref(spec: HomeGestureSpec, suffix: String): String = "gesture_home_${spec.key}_$suffix"

    private fun homeGestureSummary(spec: HomeGestureSpec): String {
        val sensitivitySuffix = when (spec.kind) { "tap" -> "ms"; "rotate" -> "°"; else -> "dp" }
        val edgePart = if (spec.key in edgeHomeGestureKeys()) " · ${homeGestureEdgeDistanceDp(spec)}dp from ${homeGestureEdgeLabel(spec)} edge" else ""
        val action = prefs.getString(homeGesturePref(spec, "action"), spec.defaultAction) ?: spec.defaultAction
        return "${homeGestureLocationLabel(spec)} · ${homeGestureWidthDp(spec)}dp × ${homeGestureHeightDp(spec)}dp$edgePart · ${homeGestureSensitivityDp(spec)}$sensitivitySuffix · $action"
    }

    private fun homeGestureEnabled(spec: HomeGestureSpec): Boolean = spec.key != "swipe_down_top_middle" || !immersiveModeEnabled()

    private fun activeHomeGestureSpecs(): List<HomeGestureSpec> = homeGestureSpecs().filter { homeGestureEnabled(it) }

    private fun homeGestureLocation(spec: HomeGestureSpec): String = prefs.getString(homeGesturePref(spec, "location"), spec.defaultLocation) ?: spec.defaultLocation
    private fun homeGestureTapSizeDp(spec: HomeGestureSpec): Int = prefs.getInt(homeGesturePref(spec, "size_dp"), spec.defaultWidth).coerceIn(80, 900)
    private fun homeGestureWidthDp(spec: HomeGestureSpec): Int = if (spec.kind == "tap") homeGestureTapSizeDp(spec) else prefs.getInt(homeGesturePref(spec, "width_dp"), spec.defaultWidth).coerceIn(20, 1200)
    private fun homeGestureHeightDp(spec: HomeGestureSpec): Int = if (spec.kind == "tap") homeGestureTapSizeDp(spec) else prefs.getInt(homeGesturePref(spec, "height_dp"), spec.defaultHeight).coerceIn(20, 1200)
    private fun homeGestureSensitivityDp(spec: HomeGestureSpec): Int = prefs.getInt(homeGesturePref(spec, "sensitivity_dp"), spec.defaultSensitivity).coerceIn(if (spec.kind == "tap") 160 else 10, if (spec.kind == "tap") 520 else 500)
    private fun homeGestureEdgeDistanceDp(spec: HomeGestureSpec): Int = prefs.getInt(homeGesturePref(spec, "edge_distance_dp"), 0).coerceIn(0, 500)

    private fun homeGestureEdge(spec: HomeGestureSpec): String? = when (spec.key) {
        "swipe_up_bottom_middle" -> "bottom"
        "swipe_down_top_middle" -> "top"
        "swipe_left_to_center", "swipe_down_left_side", "swipe_up_left_side" -> "left"
        "swipe_right_to_center", "swipe_down_right_side", "swipe_up_right_side" -> "right"
        else -> null
    }

    private fun homeGestureEdgeLabel(spec: HomeGestureSpec): String = when (homeGestureEdge(spec)) {
        "top" -> "top"
        "bottom" -> "bottom"
        "left" -> "left"
        "right" -> "right"
        else -> "nearest"
    }

    private fun homeGestureLocationLabel(spec: HomeGestureSpec): String = when (homeGestureLocation(spec)) {
        "top" -> "Top"
        "bottom" -> "Bottom"
        "left" -> "Left side"
        "right" -> "Right side"
        "top_center" -> "Top middle"
        "bottom_center" -> "Bottom middle"
        "top_left" -> "Top left"
        "top_right" -> "Top right"
        "bottom_left" -> "Bottom left"
        "bottom_right" -> "Bottom right"
        "diag_tr_bl" -> "Top right + bottom left"
        "diag_tl_br" -> "Top left + bottom right"
        else -> "Center"
    }

    private fun cycleHomeGestureLocation(spec: HomeGestureSpec) {
        val order = if (spec.kind == "pinch") listOf("diag_tr_bl", "diag_tl_br") else listOf("center", "top_center", "bottom_center", "left", "right", "top", "bottom", "top_left", "top_right", "bottom_left", "bottom_right")
        val current = homeGestureLocation(spec)
        val currentIndex = order.indexOf(current).takeIf { it >= 0 } ?: 0
        val next = order[(currentIndex + 1) % order.size]
        prefs.edit().putString(homeGesturePref(spec, "location"), next).apply()
    }

    private fun addNumberSetting(
        list: LinearLayout,
        title: String,
        subtitle: String,
        key: String,
        defaultValue: Int,
        min: Int,
        max: Int,
        step: Int,
        suffix: String,
        onChange: ((Int) -> Unit)? = null,
        onCommit: ((Int) -> Unit)? = null
    ) {
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            onPalette { background = roundPanel(C_PANEL_SOFT, 18) }
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(8)) }
        }
        val valueText = TextView(this).apply {
            setTextColor(C_TEXT)
            textSize = 16f
        }
        val sub = TextView(this).apply {
            text = subtitle
            setTextColor(C_MUTED)
            textSize = 12f
            setPadding(0, dp(3), 0, dp(8))
        }
        val seek = SeekBar(this).apply {
            this.max = (max - min) / step
            val current = prefs.getInt(key, defaultValue).coerceIn(min, max)
            progress = (current - min) / step
            onPalette {
                val accentTint = android.content.res.ColorStateList.valueOf(accentColor())
                progressTintList = accentTint
                thumbTintList = accentTint
            }
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.argb(60, 255, 255, 255))
        }
        fun updateLabel(value: Int) {
            valueText.text = "$title: $value$suffix"
        }
        updateLabel(min + seek.progress * step)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val value = min + progress * step
                updateLabel(value)
                if (fromUser) {
                    prefs.edit().putInt(key, value).apply()
                    if (key.startsWith("sideblade_")) syncSidebladeService()
                    onChange?.invoke(value)
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                seekBar ?: return
                onCommit?.invoke(min + seekBar.progress * step)
            }
        })
        wrapper.addView(valueText, LinearLayout.LayoutParams(-1, -2))
        wrapper.addView(sub, LinearLayout.LayoutParams(-1, -2))
        wrapper.addView(seek, LinearLayout.LayoutParams(-1, -2))
        list.addView(wrapper)
    }

    private fun wallpaperProviderRow(
        title: String,
        subtitle: String,
        previewAction: () -> Unit,
        settingsAction: (() -> Unit)?,
    ): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        onPalette { background = roundPanel(C_PANEL_SOFT, 18) }
        setPadding(dp(14), dp(10), dp(6), dp(10))
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@MainActivity).apply {
                text = title
                setTextColor(C_TEXT)
                textSize = 16f
            }, LinearLayout.LayoutParams(-1, -2))
            addView(TextView(this@MainActivity).apply {
                text = subtitle
                setTextColor(C_MUTED)
                textSize = 12f
                setPadding(0, dp(3), 0, 0)
            }, LinearLayout.LayoutParams(-1, -2))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        settingsAction?.let { action ->
            addView(ImageButton(this@MainActivity).apply {
                setImageResource(android.R.drawable.ic_menu_manage)
                onPalette { setColorFilter(C_GOLD, PorterDuff.Mode.SRC_IN) }
                contentDescription = "Open $title settings"
                background = null
                setPadding(dp(12), dp(12), dp(12), dp(12))
                setOnClickListener { action() }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        setOnClickListener { previewAction() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(8)) }
    }

    private fun settingsRow(title: String, subtitle: String, action: () -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        onPalette { background = roundPanel(C_PANEL_SOFT, 18) }
        setPadding(dp(14), dp(12), dp(14), dp(12))
        addView(TextView(this@MainActivity).apply {
            text = title
            setTextColor(C_TEXT)
            textSize = 16f
        }, LinearLayout.LayoutParams(-1, -2))
        addView(TextView(this@MainActivity).apply {
            text = subtitle
            setTextColor(C_MUTED)
            textSize = 12f
            setPadding(0, dp(3), 0, 0)
        }, LinearLayout.LayoutParams(-1, -2))
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(8)) }
    }

    private fun homeOpenBottomSizeDp(): Int = prefs.getInt("gesture_home_open_bottom_dp", 64).coerceIn(24, 160)
    private fun homeOpenSwipeDistanceDp(): Int = prefs.getInt("gesture_home_open_swipe_dp", 90).coerceIn(40, 220)
    private fun homeOpenDriftDp(): Int = prefs.getInt("gesture_home_open_drift_dp", 150).coerceIn(40, 260)

    private fun installHomeGestureDetector(view: View) {
        fun cancelHomeLongPress() {
            homeLongPressRunnable?.let { mainHandler.removeCallbacks(it) }
            homeLongPressRunnable = null
        }

        view.setOnTouchListener { touched, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    homeTouchStartX = event.x
                    homeTouchStartY = event.y
                    homeTouchEndX = event.x
                    homeTouchEndY = event.y
                    homePinchStarted = false
                    homeTouchMaxPointers = 1
                    homeLongPressTriggered = false
                    cancelHomeLongPress()
                    homeLongPressRunnable = Runnable {
                        homeLongPressTriggered = true
                        homeLastTapTime = 0L
                        recordDebugGestureTrigger("Home: Long press empty screen", "Quick menu")
                        touched.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                        showHomeQuickMenu()
                    }.also { mainHandler.postDelayed(it, 650L) }
                    true
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    homeTouchMaxPointers = kotlin.math.max(homeTouchMaxPointers, event.pointerCount)
                    if (event.pointerCount >= 2 && !homePinchStarted) {
                        homeTouchStartX = event.getX(0)
                        homeTouchStartY = event.getY(0)
                        homeSecondStartX = event.getX(1)
                        homeSecondStartY = event.getY(1)
                        homeTouchEndX = homeTouchStartX
                        homeTouchEndY = homeTouchStartY
                        homeSecondEndX = homeSecondStartX
                        homeSecondEndY = homeSecondStartY
                        homePinchStarted = true
                    }
                    cancelHomeLongPress()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (event.pointerCount >= 2) {
                        homeTouchMaxPointers = kotlin.math.max(homeTouchMaxPointers, event.pointerCount)
                        homeTouchEndX = event.getX(0)
                        homeTouchEndY = event.getY(0)
                        homeSecondEndX = event.getX(1)
                        homeSecondEndY = event.getY(1)
                    }
                    val moved = kotlin.math.abs(event.x - homeTouchStartX) > dp(24) || kotlin.math.abs(event.y - homeTouchStartY) > dp(24)
                    if (moved) cancelHomeLongPress()
                    true
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    if (event.pointerCount >= 2) {
                        homeTouchEndX = event.getX(0)
                        homeTouchEndY = event.getY(0)
                        homeSecondEndX = event.getX(1)
                        homeSecondEndY = event.getY(1)
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    cancelHomeLongPress()
                    true
                }
                MotionEvent.ACTION_UP -> {
                    cancelHomeLongPress()
                    if (homeLongPressTriggered) return@setOnTouchListener true
                    val width = if (touched.width > 0) touched.width.toFloat() else resources.displayMetrics.widthPixels.toFloat()
                    val height = if (touched.height > 0) touched.height.toFloat() else resources.displayMetrics.heightPixels.toFloat()
                    val endX = event.x
                    val endY = event.y
                    val dx = endX - homeTouchStartX
                    val dy = endY - homeTouchStartY
                    val absDx = kotlin.math.abs(dx)
                    val absDy = kotlin.math.abs(dy)
                    val now = System.currentTimeMillis()
                    val tapDistance = dp(32)
                    if (homeTouchMaxPointers == 1 && absDx < tapDistance && absDy < tapDistance) {
                        val tapSpec = activeHomeGestureSpecs().firstOrNull { spec ->
                            spec.kind == "tap" &&
                                homeGestureRect(spec, width, height).contains(endX, endY) &&
                                now - homeLastTapTime <= homeGestureSensitivityDp(spec) &&
                                kotlin.math.abs(homeLastTapX - endX) < dp(80) &&
                                kotlin.math.abs(homeLastTapY - endY) < dp(80)
                        }
                        homeLastTapTime = now
                        homeLastTapX = endX
                        homeLastTapY = endY
                        if (tapSpec != null) {
                            homeLastTapTime = 0L
                            if (performHomeGestureAction(tapSpec)) return@setOnTouchListener true
                        }
                    }
                    if (homeTouchMaxPointers == 1 && (absDx >= tapDistance || absDy >= tapDistance)) {
                        val isSecondTapSlide = now - homeLastTapTime <= 520 && kotlin.math.abs(homeLastTapX - homeTouchStartX) < dp(110) && kotlin.math.abs(homeLastTapY - homeTouchStartY) < dp(110)
                        if (isSecondTapSlide) {
                            val slideSpec = activeHomeGestureSpecs().firstOrNull { spec ->
                                spec.kind == "double_slide" && homeGestureRect(spec, width, height).contains(homeTouchStartX, homeTouchStartY) && swipeMatchesSpec(spec, dx, dy)
                            }
                            if (slideSpec != null && performHomeGestureAction(slideSpec)) {
                                homeLastTapTime = 0L
                                return@setOnTouchListener true
                            }
                        }
                    }
                    val matched = activeHomeGestureSpecs().firstOrNull { spec ->
                        when (spec.kind) {
                            "tap" -> false
                            "pinch" -> homeTouchMaxPointers >= 2 && homePinchStarted && pinchMatchesSpec(spec, width, height)
                            "rotate" -> homeTouchMaxPointers >= 2 && homePinchStarted && rotateMatchesSpec(spec, width, height)
                            "two_swipe" -> homeTouchMaxPointers >= 2 && homeGestureRect(spec, width, height).contains(homeTouchStartX, homeTouchStartY) && swipeMatchesSpec(spec, dx, dy)
                            "double_slide" -> false
                            else -> homeTouchMaxPointers == 1 && homeGestureRect(spec, width, height).contains(homeTouchStartX, homeTouchStartY) && swipeMatchesSpec(spec, dx, dy)
                        }
                    }
                    if (matched != null && performHomeGestureAction(matched)) true else true
                }
                else -> true
            }
        }
    }

    /**
     * Long-pressing empty home screen space opens this instead of jumping straight to Settings: an
     * elegant stationary vertical side menu docked to the right edge with Settings, Spaces, Widgets,
     * Wallpaper, Simple, and Drawer shortcuts. Rows are fixed in place (no scrolling carousel) but
     * carry a graded scale/inset for carousel-like depth. They enter staggered top to bottom and
     * exit staggered bottom to top; the selected action runs only after the exit finishes.
     */
    private fun showHomeQuickMenu() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            background = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            setPadding(0, dp(8), dp(6), dp(8))
        }
        val popup = AnimatedDismissPopupWindow(
            panel,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        val rows = mutableListOf<View>()
        var quickMenuClosing = false

        fun closeQuickMenu(afterClose: (() -> Unit)? = null) {
            if (quickMenuClosing) return
            if (!popup.isShowing) {
                afterClose?.invoke()
                return
            }
            quickMenuClosing = true
            val count = rows.size
            rows.forEachIndexed { index, row ->
                row.animate().cancel()
                val exitX = dp(HomeSideMenuStaggerPolicy.SLIDE_OFFSET_DP).toFloat()
                val animator = row.animate()
                    .translationX(exitX)
                    .alpha(0f)
                    .setDuration(HomeSideMenuStaggerPolicy.ROW_DURATION_MS)
                    .setStartDelay(HomeSideMenuStaggerPolicy.exitDelayMs(index, count))
                // Row 0 exits last (bottom to top), so its end action tears the popup down and
                // only then runs the deferred action.
                if (index == 0) {
                    animator.withEndAction {
                        popup.dismissAfterAnimation()
                        afterClose?.invoke()
                    }
                }
                animator.start()
            }
        }
        popup.animatedDismiss = { closeQuickMenu() }
        // A focusable PopupWindow becomes a second focused window and can temporarily restore
        // Android's system bars. When Drawer then replaces the Activity content, that transient
        // bar geometry makes an otherwise-correct drawer animation pause and jump. The side menu
        // only needs touch handling, not keyboard or window focus, so keep Activity focus stable.
        popup.isFocusable = false
        popup.isOutsideTouchable = true
        popup.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        popup.elevation = dp(16).toFloat()

        // Use the same layout for both passes so custom fonts and wrapped lines stay aligned.
        class QuickMenuText(context: android.content.Context) : TextView(context) {
            private val original = android.text.TextPaint()

            override fun onDraw(canvas: Canvas) {
                val lines = layout
                if (lines != null && lines.lineCount > 0) {
                    val checkpoint = canvas.save()
                    original.set(paint)
                    try {
                        canvas.translate(compoundPaddingLeft.toFloat(), (baseline - lines.getLineBaseline(0)).toFloat())
                        paint.clearShadowLayer()
                        paint.color = Color.BLACK
                        paint.style = Paint.Style.STROKE
                        paint.strokeJoin = Paint.Join.ROUND
                        // The normal fill covers half of this stroke, leaving a 0.75dp edge.
                        paint.strokeWidth = 1.5f * resources.displayMetrics.density
                        lines.draw(canvas)
                    } finally {
                        paint.set(original)
                        canvas.restoreToCount(checkpoint)
                    }
                }
                super.onDraw(canvas)
            }
        }

        fun quickMenuRow(
            symbol: String,
            label: String,
            animateMenuClose: Boolean = true,
            action: () -> Unit,
        ): View = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            minimumHeight = dp(64)
            setPadding(dp(10), dp(8), dp(8), dp(8))
            addView(QuickMenuText(this@MainActivity).apply {
                text = symbol
                textSize = 26f
                gravity = Gravity.CENTER
                onPalette { setTextColor(C_GOLD) }
                setShadowLayer(2.2f, 0f, 1.5f, Color.BLACK)
            }, LinearLayout.LayoutParams(dp(40), dp(40)))
            addView(QuickMenuText(this@MainActivity).apply {
                text = label
                textSize = 19f
                typeface = globalTypeface()
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setTextColor(C_TEXT)
                setShadowLayer(2.2f, 0f, 1.5f, Color.BLACK)
                setPadding(dp(14), 0, 0, 0)
            }, LinearLayout.LayoutParams(dp(142), -1))
            setOnClickListener {
                performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                if (animateMenuClose) {
                    closeQuickMenu(action)
                } else if (!quickMenuClosing) {
                    // Drawer already owns a full-page entrance animation. Sliding this compact menu
                    // out first creates a false two-stage motion: the menu stops at the screen edge,
                    // disappears, and only then does the drawer mount. Detach the popup immediately
                    // so the drawer itself is the one continuous visible transition.
                    quickMenuClosing = true
                    panel.animate().cancel()
                    rows.forEach { it.animate().cancel() }
                    popup.dismissAfterAnimation()
                    action()
                }
            }
        }

        rows.add(quickMenuRow("⚙", "Settings") { buildSettingsUi() })
        // Infrastructure escape hatch: workspace access cannot be removed by gesture bindings.
        rows.add(quickMenuRow("◫", "Spaces") { buildWorkspacesSettingsUi() })
        rows.add(quickMenuRow("▦", "Widgets") { buildWidgetPickerUi() })
        // A plain rectangle glyph, not the picture-frame emoji: emoji codepoints always render via the
        // system's full-color emoji font regardless of setTextColor, so they can't pick up the accent tint
        // the way ⚙/▦ do.
        rows.add(quickMenuRow("▭", "Wallpaper") { activateElysiumLiveWallpaper() })
        rows.add(quickMenuRow("≡", "Simple") {
            prefs.edit().putString("launcher_mode", "simple").apply()
            buildHomeUi()
        })
        rows.add(quickMenuRow("⊞", "Drawer", animateMenuClose = false) { buildDrawerUi() })
        rows.forEach { panel.addView(it, LinearLayout.LayoutParams(dp(210), dp(66))) }

        // Carousel-like depth: full size flush at the vertical middle, subtly smaller and pulled
        // toward the screen center toward both edges. Rows start hidden, slid in from the right.
        val count = rows.size
        rows.forEachIndexed { index, row ->
            val scale = HomeSideMenuStaggerPolicy.rowScale(index, count)
            row.scaleX = scale
            row.scaleY = scale
            // Keep the right edge stationary while scale supplies the carousel-like depth.
            row.pivotX = dp(210).toFloat()
            row.translationX = dp(HomeSideMenuStaggerPolicy.SLIDE_OFFSET_DP).toFloat()
            row.alpha = 0f
        }
        panel.alpha = 0f
        popup.showAtLocation(root, Gravity.END or Gravity.CENTER_VERTICAL, 0, 0)
        panel.animate().alpha(1f).setDuration(160L).start()
        rows.forEachIndexed { index, row ->
            row.animate()
                .translationX(0f)
                .alpha(1f)
                .setDuration(HomeSideMenuStaggerPolicy.ROW_DURATION_MS)
                .setStartDelay(HomeSideMenuStaggerPolicy.enterDelayMs(index, count))
                .start()
        }
    }

    private fun pinchMatchesSpec(spec: HomeGestureSpec, width: Float, height: Float): Boolean {
        val (firstRect, secondRect) = homeGestureDiagonalRects(spec, width, height)
        val startsMatch = (firstRect.contains(homeTouchStartX, homeTouchStartY) && secondRect.contains(homeSecondStartX, homeSecondStartY)) ||
            (firstRect.contains(homeSecondStartX, homeSecondStartY) && secondRect.contains(homeTouchStartX, homeTouchStartY))
        if (!startsMatch) return false
        val startDistance = distance(homeTouchStartX, homeTouchStartY, homeSecondStartX, homeSecondStartY)
        val endDistance = distance(homeTouchEndX, homeTouchEndY, homeSecondEndX, homeSecondEndY)
        val delta = endDistance - startDistance
        val needed = dp(homeGestureSensitivityDp(spec)).toFloat()
        val title = spec.title.lowercase(Locale.US)
        return if (title.contains("pinch in")) -delta > needed else delta > needed
    }

    private fun distance(ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = ax - bx
        val dy = ay - by
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    private fun rotateMatchesSpec(spec: HomeGestureSpec, width: Float, height: Float): Boolean {
        val rect = homeGestureRect(spec, width, height)
        val startsMatch = rect.contains(homeTouchStartX, homeTouchStartY) && rect.contains(homeSecondStartX, homeSecondStartY)
        if (!startsMatch) return false
        val startAngle = kotlin.math.atan2(homeSecondStartY - homeTouchStartY, homeSecondStartX - homeTouchStartX)
        val endAngle = kotlin.math.atan2(homeSecondEndY - homeTouchEndY, homeSecondEndX - homeTouchEndX)
        var delta = Math.toDegrees((endAngle - startAngle).toDouble()).toFloat()
        while (delta > 180f) delta -= 360f
        while (delta < -180f) delta += 360f
        val needed = homeGestureSensitivityDp(spec).toFloat()
        val title = spec.title.lowercase(Locale.US)
        return if (title.contains("counter")) delta < -needed else delta > needed
    }

    private fun swipeMatchesSpec(spec: HomeGestureSpec, dx: Float, dy: Float): Boolean {
        val needed = dp(homeGestureSensitivityDp(spec))
        val drift = dp(160)
        val title = spec.title.lowercase(Locale.US)
        return when {
            title.contains("left to center") -> dx > needed && kotlin.math.abs(dy) < drift
            title.contains("right to center") -> -dx > needed && kotlin.math.abs(dy) < drift
            title.contains("swipe left") -> -dx > needed && kotlin.math.abs(dy) < drift
            title.contains("swipe right") -> dx > needed && kotlin.math.abs(dy) < drift
            title.contains("swipe down") -> dy > needed && kotlin.math.abs(dx) < drift
            else -> -dy > needed && kotlin.math.abs(dx) < drift
        }
    }

    private lateinit var contentFrame: FrameLayout

    // ---- Wallpaper (system wallpaper via WallpaperManager, like Lawnchair) ----

    private fun accentColor(): Int = prefs.getInt("theme_accent", THEME_SWATCHES.first())

    private fun surfaceTint(): Int = prefs.getInt("theme_surface", SURFACE_SWATCHES.first())

    private fun isBlackoutSurface(): Boolean = surfaceTint() == 0xFF000000.toInt()

    private fun surfaceColor(alpha: Int, lightness: Float): Int = tintedSurfaceColor(surfaceTint(), alpha, lightness)

    /**
     * Builds a panel/card color from the chosen tint hue at the given [alpha] and
     * [lightness] (0..1). Keeps the surface dark and low-saturation so it reads as "near-black with
     * a hint of color" rather than a flat bright panel. Blackout (pure black) yields pure black.
     */
    private fun tintedSurfaceColor(tint: Int, alpha: Int, lightness: Float): Int {
        if (tint == 0xFF000000.toInt()) return Color.argb(alpha, 0, 0, 0)
        val hsv = FloatArray(3)
        Color.colorToHSV(tint, hsv)
        // Cap saturation so tints stay subtle; scale value by the requested lightness step.
        val sat = minOf(hsv[1], 0.60f)
        val value = lightness.coerceIn(0f, 1f)
        val rgb = Color.HSVToColor(floatArrayOf(hsv[0], sat, value))
        return Color.argb(alpha, Color.red(rgb), Color.green(rgb), Color.blue(rgb))
    }

    private fun mediaWidgetTintSource(): String =
        MediaWidgetTintPolicy.sourceFromPref(prefs.getString(MediaWidgetTintPolicy.PREF_KEY, null))

    // Art may override the panel, never the transport controls or scrubber. A single snapshot
    // feeds every mounted player (Simple, placed widget and sidebar), even with playback paused.
    private fun applySimpleMediaTint() {
        val source = mediaWidgetTintSource()
        val tint = MediaWidgetTintPolicy.resolveTint(source, simpleMediaAlbumArtTint, surfaceTint())
        val panel = tintedSurfaceColor(tint, 190, MediaWidgetTintPolicy.panelLightness(source, simpleMediaAlbumArtTint))
        mediaBindings.publish(MediaPaint(panel, source, simpleMediaAlbumArtBitmap, C_STROKE))
    }

    private fun folderIconStyle(): String = prefs.getString("folder_icon_style", "square") ?: "square"


    private fun buildNativeWallpaperSettingsUi() {
        buildSettingsPage("Wallpaper", onBack = { buildSettingsUi() }) { list ->
            addSettingsSection(list, "System wallpaper")
            list.addView(settingsRow("Choose image", "Select a photo and apply it with Android") {
                try {
                    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        type = "image/*"
                        addCategory(Intent.CATEGORY_OPENABLE)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }, 7722)
                } catch (_: Exception) { Toast.makeText(this, "Image picker unavailable", Toast.LENGTH_LONG).show() }
            })
            list.addView(settingsRow("Android wallpaper picker", "Choose your home or lock-screen wallpaper") {
                try { startActivity(Intent(Intent.ACTION_SET_WALLPAPER)) }
                catch (_: Exception) { Toast.makeText(this, "Wallpaper picker unavailable", Toast.LENGTH_LONG).show() }
            })
            val current = WallpaperManager.getInstance(this).wallpaperInfo
            addSettingsSection(list, "Installed live wallpapers")
            // WallpaperInfo needs the service's android.service.wallpaper XML metadata.
            // Without GET_META_DATA valid providers are silently discarded during parsing.
            val wallpapers = packageManager.queryIntentServices(Intent(android.service.wallpaper.WallpaperService.SERVICE_INTERFACE), PackageManager.GET_META_DATA)
                .mapNotNull { runCatching { android.app.WallpaperInfo(this, it) }.getOrNull() }
                .sortedBy { it.loadLabel(packageManager).toString().lowercase() }
            if (wallpapers.isEmpty()) addSettingsSection(list, "No live wallpapers installed")
            wallpapers.forEach { info ->
                val name = info.loadLabel(packageManager).toString()
                list.addView(wallpaperProviderRow(
                    title = name,
                    subtitle = if (info.component == current?.component) "Active · tap to preview" else "Preview and apply with Android",
                    previewAction = {
                        try { startActivity(Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, info.component)) }
                        catch (_: Exception) { Toast.makeText(this, "Live wallpaper preview unavailable", Toast.LENGTH_LONG).show() }
                    },
                    settingsAction = info.settingsActivity?.let { activity ->
                        {
                            try { startActivity(Intent().setComponent(ComponentName(info.packageName, activity))) }
                            catch (_: Exception) { Toast.makeText(this, "Wallpaper settings unavailable", Toast.LENGTH_LONG).show() }
                        }
                    },
                ))
            }
        }
    }

    private fun applyNativeWallpaperImage(data: Intent?) {
        val uri = data?.data ?: return
        val manager = WallpaperManager.getInstance(this)
        val crop = runCatching { manager.getCropAndSetWallpaperIntent(uri) }.getOrNull()
        if (crop != null && crop.resolveActivity(packageManager) != null) {
            try { startActivity(crop); return } catch (_: Exception) { /* use explicit target fallback */ }
        }
        android.app.AlertDialog.Builder(this).setTitle("Apply image to")
            .setItems(arrayOf("Home screen", "Lock screen", "Home and lock")) { _, index ->
                val flags = intArrayOf(WallpaperManager.FLAG_SYSTEM, WallpaperManager.FLAG_LOCK, WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK)[index]
                Thread {
                    val ok = runCatching { contentResolver.openInputStream(uri)?.use { manager.setStream(it, null, true, flags) } ?: error("Image unavailable") }.isSuccess
                    runOnUiThread { Toast.makeText(this, if (ok) "Wallpaper applied" else "Could not apply image", Toast.LENGTH_LONG).show() }
                }.start()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun activateElysiumLiveWallpaper() {
        buildNativeWallpaperSettingsUi()
    }

    private fun globalTypeface(): Typeface {
        val library = fontLibraryStore.load()
        if (library.forceSystemFont) return Typeface.DEFAULT
        val resolved = FontResolution.resolve(null, null, library) { typefaceForFont(it) != null }
        return if (resolved.kind == ResolvedFontKind.IMPORTED) {
            typefaceForFont(resolved.fontId.orEmpty()) ?: Typeface.DEFAULT
        } else Typeface.DEFAULT
    }

    private fun setLauncherContent(content: View, debugOverlay: String? = null) {
        // Every launcher page is programmatic, so applying the resolved global typeface at the single
        // content mount point covers existing and newly rebuilt TextViews without scattering hooks.
        applyTypefaceRecursively(content, globalTypeface())
        val frame = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
        }
        frame.addView(content, FrameLayout.LayoutParams(-1, -1))

        // Keep controls inside the live status/navigation/cutout area while allowing each page's
        // background/scrim to continue edge-to-edge beneath the system bars. Android draws a view's
        // background through its padding, so insetting the content (not the outer host) preserves
        // full-bleed visuals. Capture the page's design padding once so dispatches cannot stack.
        val basePaddingLeft = content.paddingLeft
        val basePaddingTop = content.paddingTop
        val basePaddingRight = content.paddingRight
        val basePaddingBottom = content.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(content) { page, insets ->
            val safe = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val padding = LauncherContentInsetsPolicy.resolve(
                isHomeSurface = debugOverlay == "home",
                baseLeft = basePaddingLeft,
                baseTop = basePaddingTop,
                baseRight = basePaddingRight,
                baseBottom = basePaddingBottom,
                safeLeft = safe.left,
                safeTop = safe.top,
                safeRight = safe.right,
                safeBottom = safe.bottom,
            )
            page.setPadding(padding.left, padding.top, padding.right, padding.bottom)
            insets
        }

        if (debugGesturesEnabled() && debugOverlay != null) {
            val overlay: View = HomeDebugOverlayView(this)
            overlay.isClickable = false
            overlay.isFocusable = false
            frame.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        }

        contentFrame = frame
        setContentView(frame)
        installLiveGlobalTypeface(frame)
        ViewCompat.requestApplyInsets(frame)
    }

    /**
     * (Re)creates the background layer — Eden Aura or the image wallpaper — inside the current content
     * frame in place. Split out from [setLauncherContent] so toggling Eden Aura or picking/removing a
     * wallpaper from the floating wallpaper panel can swap the live background immediately, without
     * navigating away (which would also dismiss that panel).
     */
    private fun refreshBackgroundLayer() {
        // System wallpaper shows through via FLAG_SHOW_WALLPAPER — no custom background layer.
    }

    private fun homeGestureRect(spec: HomeGestureSpec, width: Float, height: Float): RectF {
        val rw = dp(homeGestureWidthDp(spec)).toFloat().coerceAtMost(width)
        val rh = dp(homeGestureHeightDp(spec)).toFloat().coerceAtMost(height)
        if (spec.kind == "tap") return centeredTapGestureRect(spec, width, height, rw, rh)
        var (left, top) = when (homeGestureLocation(spec)) {
            "top" -> Pair((width - rw) / 2f, 0f)
            "bottom" -> Pair((width - rw) / 2f, height - rh)
            "left" -> Pair(0f, (height - rh) / 2f)
            "right" -> Pair(width - rw, (height - rh) / 2f)
            "top_center" -> Pair((width - rw) / 2f, 0f)
            "bottom_center" -> Pair((width - rw) / 2f, height - rh)
            "top_left" -> Pair(0f, 0f)
            "top_right" -> Pair(width - rw, 0f)
            "bottom_left" -> Pair(0f, height - rh)
            "bottom_right" -> Pair(width - rw, height - rh)
            else -> Pair((width - rw) / 2f, (height - rh) / 2f)
        }
        if (spec.key in edgeHomeGestureKeys()) {
            val distance = dp(homeGestureEdgeDistanceDp(spec)).toFloat()
            when (homeGestureEdge(spec)) {
                "left" -> left = distance
                "right" -> left = width - rw - distance
                "top" -> top = distance
                "bottom" -> top = height - rh - distance
            }
        }
        return RectF(left.coerceAtLeast(0f), top.coerceAtLeast(0f), (left + rw).coerceAtMost(width), (top + rh).coerceAtMost(height))
    }

    private fun centeredTapGestureRect(spec: HomeGestureSpec, width: Float, height: Float, rw: Float, rh: Float): RectF {
        val defaultW = dp(spec.defaultWidth).toFloat().coerceAtMost(width)
        val defaultH = dp(spec.defaultHeight).toFloat().coerceAtMost(height)
        val (cx, cy) = when (homeGestureLocation(spec)) {
            "top", "top_center" -> Pair(width / 2f, defaultH / 2f)
            "bottom", "bottom_center" -> Pair(width / 2f, height - defaultH / 2f)
            "left" -> Pair(defaultW / 2f, height / 2f)
            "right" -> Pair(width - defaultW / 2f, height / 2f)
            "top_left" -> Pair(defaultW / 2f, defaultH / 2f)
            "top_right" -> Pair(width - defaultW / 2f, defaultH / 2f)
            "bottom_left" -> Pair(defaultW / 2f, height - defaultH / 2f)
            "bottom_right" -> Pair(width - defaultW / 2f, height - defaultH / 2f)
            else -> Pair(width / 2f, height / 2f)
        }
        return RectF(cx - rw / 2f, cy - rh / 2f, cx + rw / 2f, cy + rh / 2f)
    }

    private fun homeGestureDiagonalRects(spec: HomeGestureSpec, width: Float, height: Float): Pair<RectF, RectF> {
        val loc = homeGestureLocation(spec)
        return if (loc == "diag_tl_br") {
            Pair(homeGestureRectForLocation(spec, width, height, "top_left"), homeGestureRectForLocation(spec, width, height, "bottom_right"))
        } else {
            Pair(homeGestureRectForLocation(spec, width, height, "top_right"), homeGestureRectForLocation(spec, width, height, "bottom_left"))
        }
    }

    private fun homeGestureRectForLocation(spec: HomeGestureSpec, width: Float, height: Float, location: String): RectF {
        val rw = dp(homeGestureWidthDp(spec)).toFloat().coerceAtMost(width)
        val rh = dp(homeGestureHeightDp(spec)).toFloat().coerceAtMost(height)
        val (left, top) = when (location) {
            "top" -> Pair((width - rw) / 2f, 0f)
            "bottom" -> Pair((width - rw) / 2f, height - rh)
            "left" -> Pair(0f, (height - rh) / 2f)
            "right" -> Pair(width - rw, (height - rh) / 2f)
            "top_center" -> Pair((width - rw) / 2f, 0f)
            "bottom_center" -> Pair((width - rw) / 2f, height - rh)
            "top_left" -> Pair(0f, 0f)
            "top_right" -> Pair(width - rw, 0f)
            "bottom_left" -> Pair(0f, height - rh)
            "bottom_right" -> Pair(width - rw, height - rh)
            else -> Pair((width - rw) / 2f, (height - rh) / 2f)
        }
        return RectF(left.coerceAtLeast(0f), top.coerceAtLeast(0f), (left + rw).coerceAtMost(width), (top + rh).coerceAtMost(height))
    }

    private fun loadApps() {
        if (workspaceRepository.isDemoActive()) {
            setDemoApps()
            return
        }
        if (!appReloadCoordinator.requestReload()) return
        startAppReload()
    }

    private fun startAppReload() {
        // Snapshot the Icon Forge inputs on the main thread: the iconPackResolver* fields are
        // main-thread state (see ensureIconPackResolver), so the worker below must never read them.
        // If the selected pack's appfilter isn't parsed yet, kick the parse and resolve without it
        // for now — the parse completion re-invokes loadApps() and this snapshot then succeeds.
        // effective(): a persisted Icon Forge selection resolves as System while the forge
        // kill-switch is off, matching what the Theme > Icons tab shows.
        val settings = iconForgeSettingsStore.load().effective()
        val colors = ThemedAppIcons.colors(prefs)
        val selectedPack = if (colors == null && settings.renderMode == IconRenderMode.ICON_PACK) settings.selectedIconPackPackage else null
        if (selectedPack != null && iconPackResolverFor != selectedPack) ensureIconPackResolver(selectedPack)
        val resolver = if (selectedPack != null && iconPackResolverFor == selectedPack) iconPackResolver else null
        thread {
            drainPendingIconInvalidations()
            val pm = packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val entries = pm.queryIntentActivities(intent, 0)
                .mapNotNull { info ->
                    val activity = info.activityInfo ?: return@mapNotNull null
                    val component = ComponentName(activity.packageName, activity.name)
                    val stockIcon = info.loadIcon(pm)
                    val base = AppEntry(
                        label = info.loadLabel(pm).toString().trim().ifEmpty { activity.packageName },
                        packageName = activity.packageName,
                        component = component,
                        icon = stockIcon,
                        category = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) activity.applicationInfo.category else ApplicationInfo.CATEGORY_UNDEFINED,
                        sourceIcon = stockIcon,
                        // APK mtime as the update stamp: cheap (no binder call), changes on every
                        // app update, and gates the memoized source fingerprint (plan §5).
                        sourceStamp = runCatching { File(activity.applicationInfo.sourceDir).lastModified() }.getOrDefault(0L)
                    )
                    // THE single production icon-resolution point (plan §6): every surface reads
                    // AppEntry.icon, and only this pass writes it. Never resolve icons anywhere else.
                    base.copy(icon = resolveAppIcon(base, resolver, settings, colors))
                }
                .distinctBy { it.component.flattenToString() }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
            mainHandler.post {
                if (!isDestroyed && !isFinishing) {
                    // A wallpaper change may have landed while this scan was rendering.
                    ThemedAppIcons.colors(prefs)?.takeIf { it != colors }?.let { latest ->
                        entries.forEach { ThemedAppIcons.retint(it.icon, latest) }
                    }
                    folderDrawableCache.clear()
                    allApps.clear()
                    allApps.addAll(entries)
                    rebuildAppIndex()
                    drawerSearchIndex = buildDrawerSearchIndex()
                    shownItems.clear()
                    shownItems.addAll(rootDrawerItems())
                    if (inDrawer) {
                        filterApps(search.text?.toString().orEmpty())
                    } else if (simpleModeEnabled() && !inSettings) {
                        // Simple home built before this async scan landed; refresh every app-backed
                        // surface now that allApps is populated. Without the favorites refresh, its
                        // initial empty resolution left the saved row GONE until the whole home rebuilt.
                        filterSimpleApps(search?.text?.toString().orEmpty())
                        refreshSimpleFavoritesRow()
                    } else {
                        if (::status.isInitialized) status.text = "${allApps.size} apps tucked away"
                        rebuildFavorites()
                        if (!inSettings) rebuildHomeItemLayer()
                        // The widget layer builds before this async app scan lands; a placed
                        // favorites-bar widget rendered empty until now, so rebuild just for it.
                        if (!inSettings && loadPlacedWidgets().any { it.appWidgetId == FAVBAR_WIDGET_ID }) rebuildWidgetLayer()
                    }
                }
                if (appReloadCoordinator.completeReload() && !isDestroyed && !isFinishing) startAppReload()
            }
        }
    }

    private fun setDemoApps() {
        val entries = DemoCatalog.current().apps.map { app ->
            val component = ComponentName("demo.elysium", app.id)
            val icon = demoAppIcon(app.glyph, app.color.toInt(), app.iconResource)
            AppEntry(app.label, "demo.elysium", component, icon, ApplicationInfo.CATEGORY_UNDEFINED, icon, DemoCatalog.current().version.toLong())
        }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
        allApps.clear()
        allApps.addAll(entries)
        rebuildAppIndex()
        drawerSearchIndex = buildDrawerSearchIndex()
        shownItems.clear()
        shownItems.addAll(rootDrawerItems())
    }

    /** Uses public T.M. Wrath product art where available, otherwise a clearly fictional glyph tile. */
    private fun demoAppIcon(glyph: String, color: Int, iconResource: String? = null): Drawable {
        iconResource?.let { resourceName ->
            val resourceId = resources.getIdentifier(resourceName, "drawable", packageName)
            if (resourceId != 0) return requireNotNull(ContextCompat.getDrawable(this, resourceId))
        }
        return object : Drawable() {
            private val tile = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
            private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = Color.WHITE
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
            override fun draw(canvas: Canvas) {
                val r = RectF(bounds)
                canvas.drawRoundRect(r, r.width() * 0.26f, r.height() * 0.26f, tile)
                textPaint.textSize = r.height() * 0.46f
                canvas.drawText(glyph, r.centerX(), r.centerY() - (textPaint.ascent() + textPaint.descent()) / 2f, textPaint)
            }
            override fun setAlpha(alpha: Int) { tile.alpha = alpha; textPaint.alpha = alpha }
            override fun setColorFilter(filter: android.graphics.ColorFilter?) { tile.colorFilter = filter; textPaint.colorFilter = filter }
            @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
            override fun getIntrinsicWidth(): Int = dp(64)
            override fun getIntrinsicHeight(): Int = dp(64)
        }
    }

    private fun filterApps(query: String) {
        val q = query.trim().lowercase(Locale.getDefault())
        shownItems.clear()
        shownItems.addAll(if (q.isBlank()) currentDrawerItems() else drawerSearchIndex.asSequence()
            .filter { (_, searchableText) -> searchableText.contains(q) }
            .map { (item, _) -> item }
            .toList())
        if (drawerRailAlphabetical) {
            val locale = Locale.getDefault()
            shownItems.sortBy { item ->
                when (item) {
                    is DrawerItem.App -> item.entry.label.lowercase(locale)
                    is DrawerItem.Folder -> item.folder.name.lowercase(locale)
                }
            }
        }
        if (::adapter.isInitialized) adapter.notifyDataSetChanged()
        if (::status.isInitialized) {
            val location = drawerFolderStack.lastOrNull()?.let { id -> loadFolders().firstOrNull { it.id == id }?.name } ?: "Apps"
            status.text = if (q.isBlank()) "${shownItems.size} items · $location" else "${shownItems.size} matches · all folders"
        }
    }

    private fun scheduleDrawerDefaultOrdering() {
        if (!::grid.isInitialized) return
        drawerRailResetRunnable?.let(grid::removeCallbacks)
        drawerRailResetRunnable = Runnable {
            if (!drawerRailAlphabetical) return@Runnable
            val visibleLabel = shownItems.getOrNull(grid.firstVisiblePosition)?.let { item ->
                when (item) {
                    is DrawerItem.App -> item.entry.label
                    is DrawerItem.Folder -> item.folder.name
                }
            }
            grid.animate().alpha(0.35f).setDuration(350L).withEndAction {
                drawerRailAlphabetical = false
                filterApps(search.text?.toString().orEmpty())
                visibleLabel?.let { label ->
                    val restoredIndex = shownItems.indexOfFirst { item ->
                        when (item) {
                            is DrawerItem.App -> item.entry.label == label
                            is DrawerItem.Folder -> item.folder.name == label
                        }
                    }
                    if (restoredIndex >= 0) grid.setSelection(restoredIndex)
                }
                grid.animate().alpha(1f).setDuration(550L).start()
            }.start()
        }.also { grid.postDelayed(it, 3000L) }
    }

    private fun buildDrawerSearchIndex(): List<Pair<DrawerItem, String>> {
        val locale = Locale.getDefault()
        val folders = loadFolders()
        return folders.map { folder ->
            DrawerItem.Folder(folder) to "${folder.name} ${folderPreview(folder)}".lowercase(locale)
        } + drawerVisibleApps().map { app ->
            DrawerItem.App(app) to "${app.label} ${app.packageName}".lowercase(locale)
        }
    }

    private fun searchableDrawerItems(): List<DrawerItem> {
        return loadFolders().map { DrawerItem.Folder(it) } + drawerVisibleApps().map { DrawerItem.App(it) }
    }

    private fun drawerVisibleApps(): List<AppEntry> {
        val hiddenApps = prefs.getStringSet(AppVisibilityPolicy.PREF_HIDDEN_APPS, emptySet()) ?: emptySet()
        return allApps.filter { AppVisibilityPolicy.isVisible(it.component.flattenToString(), hiddenApps) }
    }

    private fun effectiveFolderChildKeys(folder: FolderEntry): List<String> =
        (folder.childKeys + folderStudioStore.loadState(folder.id, folder.childKeys).pinnedKeys).distinct()

    private fun rootDrawerItems(): List<DrawerItem> {
        val folders = loadFolders()
        val memberships = folders.map(::effectiveFolderChildKeys)
        val childKeys = memberships.flatten().toSet()
        val rootFolderIds = FolderRootVisibilityPolicy.rootFolderIds(folders.map { it.id }, memberships).toSet()
        val visibleFolders = folders.filter { it.id in rootFolderIds }
        val visibleApps = drawerVisibleApps().filterNot { childKeys.contains("app:${it.component.flattenToString()}") }
        return visibleFolders.map { DrawerItem.Folder(it) } + visibleApps.map { DrawerItem.App(it) }
    }

    private fun currentDrawerItems(): List<DrawerItem> {
        val folderId = drawerFolderStack.lastOrNull() ?: return rootDrawerItems()
        val folder = loadFolders().firstOrNull { it.id == folderId } ?: return rootDrawerItems()
        val folders = loadFolders().associateBy { it.id }
        val childItems = effectiveFolderChildKeys(folder).mapNotNull { key ->
            when {
                key.startsWith("app:") -> appIndex[key.removePrefix("app:")]?.let { DrawerItem.App(it) }
                key.startsWith("folder:") -> folders[key.removePrefix("folder:")]?.let { DrawerItem.Folder(it) }
                else -> null
            }
        }
        val hiddenApps = prefs.getStringSet(AppVisibilityPolicy.PREF_HIDDEN_APPS, emptySet()) ?: emptySet()
        return childItems.filterIsInstance<DrawerItem.Folder>() + childItems.filterIsInstance<DrawerItem.App>()
            .filter { AppVisibilityPolicy.isVisible(it.entry.component.flattenToString(), hiddenApps) }
    }

    private fun openDrawerItem(item: DrawerItem) {
        when (item) {
            is DrawerItem.App -> launchApp(item.entry)
            is DrawerItem.Folder -> {
                if (drawerFolderStack.isEmpty()) folderEntryOrigin = FolderEntryOrigin.DRAWER
                drawerFolderStack.add(item.folder.id)
                drawerScopeTransition = -1
                buildDrawerUi(item.folder.id)
            }
        }
    }

    /** A folder is a navigation scope. Horizontal back never skips a level, and leaving the first
     * scope returns to the surface that originally opened it. */
    private fun navigateBackFromFolder() {
        if (drawerFolderStack.isEmpty()) return
        drawerFolderStack.removeAt(drawerFolderStack.lastIndex)
        if (drawerFolderStack.isNotEmpty()) {
            drawerScopeTransition = 1
            buildDrawerUi(drawerFolderStack.last())
        } else if (folderEntryOrigin == FolderEntryOrigin.DRAWER) {
            drawerScopeTransition = 1
            buildDrawerUi()
        } else {
            buildHomeUi()
        }
    }

    private fun handleDrawerItemLongPress(item: DrawerItem, anchor: View) {
        if (workspaceRepository.isDemoActive()) {
            showStyledMenu(anchor, listOf("Protected demo item" to { showDemoLockedFeedback() }))
            return
        }
        when (item) {
            is DrawerItem.App -> showAppLongPressMenu(
                item.entry,
                anchor,
                currentFolderId = drawerFolderStack.lastOrNull(),
                extraOptions = listOf(
                    "Add to home screen" to { addToHomeScreen("app:${item.entry.component.flattenToString()}", item.entry.label) }
                )
            )
            is DrawerItem.Folder -> {
                val dockKey = "folder:${item.folder.id}"
                val pinnedToDock = loadDockItemKeys().contains(dockKey)
                val actions = FolderActionsPolicy.actions(pinnedToDock).map { action ->
                    when (action) {
                        FolderAction.ADD_TO_DOCK, FolderAction.REMOVE_FROM_DOCK ->
                            (if (pinnedToDock) "Remove from dock" else "Add to dock") to { toggleFolderDock(item.folder) }
                        FolderAction.ADD_TO_HOME -> "Add to home screen" to { addToHomeScreen(dockKey, item.folder.name) }
                        FolderAction.EDIT -> "Edit folder" to { openFolderStudio(item.folder.id) }
                        FolderAction.DELETE -> "Delete folder" to { confirmDeleteFolder(item.folder) }
                    }
                }
                showStyledMenu(anchor, actions)
            }
        }
    }

    /** Long-press an app in the drawer: pin to dock, file into a folder, app info, or uninstall.
     *  [extraOptions] lets a host surface (e.g. the favorites bar) append its own actions. */
    private fun showAppLongPressMenu(
        app: AppEntry,
        anchor: View,
        currentFolderId: String? = null,
        extraOptions: List<Pair<String, () -> Unit>> = emptyList()
    ) {
        if (workspaceRepository.isDemoActive()) {
            showStyledMenu(anchor, listOf("Protected demo item" to { showDemoLockedFeedback() }))
            return
        }
        val key = "app:${app.component.flattenToString()}"
        val pinned = loadDockItemKeys().contains(key)
        val favorited = loadFavoritesBarKeys().contains(key)
        val systemApp = isSystemPackage(app.packageName)
        val options = mutableListOf<Pair<String, () -> Unit>>(
            (if (pinned) "Remove from dock" else "Add to dock") to { toggleFavorite(app) },
            (if (favorited) "Remove from favorites" else "Add to favorites") to { toggleFavoriteBarApp(app) },
            "Add to folder" to { showAddToFolderChooser(app) }
        )
        if (currentFolderId != null) {
            options += "Remove from folder" to { removeAppFromFolder(currentFolderId, app) }
        }
        options += listOf(
            "App info" to { openAppInfo(app) },
            (if (systemApp) "Disable" else "Uninstall") to {
                if (systemApp) disableApp(app) else uninstallApp(app)
            }
        )
        showStyledMenu(anchor, options + extraOptions)
    }

    private fun showAddToFolderChooser(app: AppEntry) {
        val folders = loadFolders()
        val key = "app:${app.component.flattenToString()}"
        if (folders.isEmpty()) {
            Toast.makeText(this, "No folders yet · create one in Settings > Folders", Toast.LENGTH_LONG).show()
            return
        }
        showStyledChooser("Add ${app.label} to…", folders.map { folder ->
            folder.name to {
                if (folder.childKeys.contains(key)) {
                    Toast.makeText(this, "${app.label} is already in ${folder.name}", Toast.LENGTH_SHORT).show()
                } else {
                    val updatedChildren = folder.childKeys + key
                    saveFolder(folder.copy(childKeys = updatedChildren))
                    folderStudioStore.addPinnedKey(folder.id, key, updatedChildren)
                    Toast.makeText(this, "Added ${app.label} to ${folder.name}", Toast.LENGTH_SHORT).show()
                    refreshDrawerItems()
                }
            }
        })
    }

    private fun removeAppFromFolder(folderId: String, app: AppEntry) {
        val folder = loadFolders().firstOrNull { it.id == folderId } ?: return
        val key = "app:${app.component.flattenToString()}"
        if (key !in folder.childKeys) return
        val updatedChildren = folder.childKeys.filterNot { it == key }
        saveFolder(folder.copy(childKeys = updatedChildren))
        folderStudioStore.removePinnedKey(folderId, key)
        Toast.makeText(this, "Removed ${app.label} from ${folder.name}", Toast.LENGTH_SHORT).show()
        refreshDrawerItems()
    }

    private fun openAppInfo(app: AppEntry) {
        try {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", app.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            Toast.makeText(this, "Could not open app info", Toast.LENGTH_SHORT).show()
        }
    }

    /** Launches the system uninstall confirmation flow. User apps only — pre-installed apps can't
     *  be uninstalled and go through [disableApp] instead. Uses ACTION_UNINSTALL_PACKAGE (the old
     *  ACTION_DELETE intent is no longer reliably handled by the system package installer). */
    private fun uninstallApp(app: AppEntry) {
        try {
            startActivity(
                Intent(Intent.ACTION_UNINSTALL_PACKAGE, Uri.fromParts("package", app.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            Toast.makeText(this, "Could not uninstall ${app.label}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun isSystemPackage(packageName: String): Boolean = runCatching {
        @Suppress("DEPRECATION")
        val flags = packageManager.getApplicationInfo(packageName, 0).flags
        flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    }.getOrDefault(false)

    /** Disables a pre-installed app via PackageManager. Without the signature-level
     *  CHANGE_COMPONENT_ENABLED_STATE grant this throws SecurityException, so on failure we fall
     *  back to the system app-details screen where the user can flip the Disable toggle manually. */
    private fun disableApp(app: AppEntry) {
        val disabled = runCatching {
            packageManager.setApplicationEnabledSetting(
                app.packageName,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
                0
            )
        }.isSuccess
        if (disabled) {
            Toast.makeText(this, "Disabled ${app.label}", Toast.LENGTH_SHORT).show()
            refreshDrawerItems()
        } else {
            Toast.makeText(this, "Can't disable ${app.label} directly · use the system toggle", Toast.LENGTH_LONG).show()
            openAppInfo(app)
        }
    }

    private fun refreshDrawerItems() {
        filterApps(if (::search.isInitialized) search.text?.toString().orEmpty() else "")
    }

    private fun rebuildFavorites() {
        val startedAt = android.os.SystemClock.elapsedRealtime()
        if (!::favoritesRow.isInitialized) return
        favoritesRow.removeAllViews()
        if (!dockEnabled()) {
            // Dock hidden by the user: nothing to render; the home screen reclaims the space.
            dockMoveKey = null
            return
        }
        syncFavoriteKeysFromDock()
        if (dockMoveKey != null && !loadDockItemKeys().contains(dockMoveKey)) dockMoveKey = null
        val allDockItems = loadDockItems().take(dockCapacity())
        val perPage = dockItemsPerPage()
        val pages = dockPageCount()
        dockCurrentPage = dockCurrentPage.coerceIn(0, pages - 1)
        updateDockPageIndicator(pages)
        val pageItems = allDockItems.drop(dockCurrentPage * perPage).take(perPage)
        pageItems.forEach { item ->
            val itemStartedAt = android.os.SystemClock.elapsedRealtime()
            val view = item?.let { dockItemView(it) } ?: Space(this)
            favoritesRow.addView(view, LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
            Log.i("ElysiumPerf", "dock item=${item?.javaClass?.simpleName ?: "empty"} ${android.os.SystemClock.elapsedRealtime() - itemStartedAt}ms")
        }
        Log.i("ElysiumPerf", "rebuildFavorites items=${pageItems.size} total=${android.os.SystemClock.elapsedRealtime() - startedAt}ms")
    }

    /** Dot row under the dock: one dot per configured page, accent dot for the current page.
     *  Hidden when the dock has a single page. */
    private fun updateDockPageIndicator(pages: Int) {
        val row = dockIndicatorRow ?: return
        row.removeAllViews()
        if (pages <= 1) {
            row.visibility = View.GONE
            return
        }
        row.visibility = View.VISIBLE
        repeat(pages) { page ->
            val current = page == dockCurrentPage
            row.addView(TextView(this).apply {
                text = "●"
                textSize = if (current) 8.5f else 6.5f
                onPalette { setTextColor(if (current) C_GOLD else C_DIM) }
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(dp(16), -1))
        }
    }

    private fun loadDockItems(): List<DrawerItem?> {
        val slotKeys = loadDockSlotKeys()
        val requiredFolderIds = slotKeys.asSequence()
            .filterNotNull()
            .filter { it.startsWith("folder:") }
            .map { it.removePrefix("folder:") }
            .toSet()
        val folders = loadFolders(requiredFolderIds).associateBy { it.id }
        return slotKeys.map { key ->
            when {
                key == null -> null
                key.startsWith("app:") -> appIndex[key.removePrefix("app:")]?.let { DrawerItem.App(it) }
                key.startsWith("folder:") -> folders[key.removePrefix("folder:")]?.let { DrawerItem.Folder(it) }
                else -> null
            }
        }
    }

    // Key of the dock item currently in move mode (long-press → Move, or extended hold + drag),
    // or null when the dock is idle.
    private var dockMoveKey: String? = null

    // The dock item menu currently showing (short long-press) and which item it belongs to. While
    // it is up, continuing to hold AND dragging converts the gesture into a direct reorder drag.
    private var activeDockMenu: PopupWindow? = null
    private var dockMenuKey: String? = null

    private fun dockItemKey(item: DrawerItem): String = when (item) {
        is DrawerItem.App -> "app:${item.entry.component.flattenToString()}"
        is DrawerItem.Folder -> "folder:${item.folder.id}"
    }

    private fun dockItemView(item: DrawerItem): View = LinearLayout(this).apply {
        val key = dockItemKey(item)
        val moving = dockMoveKey == key
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(3), dp(3), dp(3), dp(3))
        if (moving) {
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.argb(36, Color.red(accentColor()), Color.green(accentColor()), Color.blue(accentColor())))
                setStroke(dp(2), accentColor())
            }
        } else if (dockMoveKey != null) {
            alpha = 0.55f
        }
        if (dockMoveKey == null) installDockItemTouch(this, key)
        val (label, icon) = when (item) {
            is DrawerItem.App -> item.entry.label to item.entry.icon
            is DrawerItem.Folder -> item.folder.name to folderIconDrawable(item.folder)
        }
        addView(ImageView(this@MainActivity).apply {
            setImageDrawable(icon)
            bindWhileAttached(paletteBindings) {
                if (item is DrawerItem.Folder) setImageDrawable(folderIconDrawable(item.folder))
                invalidate()
            }
        }, LinearLayout.LayoutParams(dp(40), dp(40)))
        addView(TextView(this@MainActivity).apply {
            text = label
            setTextColor(C_TEXT)
            textSize = 10f
            gravity = Gravity.CENTER
            maxLines = 1
        }, LinearLayout.LayoutParams(-1, -2))
        if (moving) {
            installDockItemDrag(this, key)
        } else {
            setOnClickListener {
                // While another item is being moved, taps only cancel move mode — never launch.
                if (dockMoveKey != null) {
                    dockMoveKey = null
                    rebuildFavorites()
                    return@setOnClickListener
                }
                when (item) {
                    is DrawerItem.App -> launchApp(item.entry)
                    is DrawerItem.Folder -> {
                        drawerFolderStack.clear()
                        drawerFolderStack.add(item.folder.id)
                        buildDrawerUi(item.folder.id)
                    }
                }
            }
            setOnLongClickListener {
                if (dockMoveKey == null) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    activeDockMenu = heldMenu.open { showDockItemMenu(item, this) }
                    dockMenuKey = key
                    activeDockMenu?.setOnDismissListener {
                        if (dockMenuKey == key) dockMenuKey = null
                        activeDockMenu = null
                    }
                }
                true
            }
        }
    }

    /** Long-press menu for a dock item: move it along the dock, remove it, or open app info.
     *  Returns the popup so the caller can dismiss it when a hold turns into a reorder drag. */
    private fun showDockItemMenu(item: DrawerItem, anchor: View): PopupWindow {
        if (workspaceRepository.isDemoActive()) return showStyledMenu(anchor, listOf(
            "Protected dock layout" to { showDemoLockedFeedback() }
        ))
        val key = dockItemKey(item)
        val options = mutableListOf<Pair<String, () -> Unit>>(
            "Remove from dock" to {
                when (item) {
                    is DrawerItem.App -> removeDockItem(key, item.entry.label)
                    is DrawerItem.Folder -> removeDockItem(key, item.folder.name)
                }
            }
        )
        if (item is DrawerItem.App) options.add("App info" to { openAppInfo(item.entry) })
        return showStyledMenu(anchor, options)
    }

    /**
     * Touch handling for an idle dock item. Three gestures share the surface:
     *  - tap / short long-press: untouched here (returns false) so the click and long-click
     *    listeners launch the item or show its menu;
     *  - extended hold + drag: once the long-press menu is up ([dockMenuKey]), keeping the finger
     *    down and moving past the touch slop dismisses the menu and drags the item directly to a
     *    new dock position (persisted on release via [finishDockItemMove]);
     *  - horizontal flick: pages the dock when more than one page is configured.
     * The view is never rebuilt mid-touch — [dockMoveKey] is set silently during the drag and the
     * persist + rebuild is posted on release.
     */
    private fun installDockItemTouch(view: View, key: String) {
        var startX = 0f
        var startY = 0f
        var downRawX = 0f
        var dragging = false
        var drag: FloatingItemDrag? = null
        var downRawY = 0f
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.x
                    startY = event.y
                    downRawX = event.rawX; downRawY = event.rawY
                    dragging = false
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!workspaceRepository.isDemoActive() && !dragging && dockMoveKey == null && dockMenuKey == key && activeDockMenu?.isShowing == true) {
                        if (kotlin.math.abs(event.rawX - downRawX) > dp(12) || kotlin.math.abs(event.y - startY) > dp(12)) {
                            // Extended hold + drag: the menu loses to the reorder gesture.
                            dragging = true
                            activeDockMenu?.dismiss()
                            dockMoveKey = key
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                            drag = FloatingItemDrag.row(v,accentColor()) { true }
                        }
                    }
                    if (dragging) {
                        drag?.move(event.rawX-downRawX,event.rawY-downRawY,event.rawX)
                        true
                    } else false
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        dragging = false
                        // Posted: rebuilding the dock synchronously from inside onTouch tears down
                        // the view mid-touch-dispatch and corrupts the ViewGroup child array.
                        drag?.end(true) { pt -> v.translationX=pt.x.toFloat(); finishDockItemMove(v,key) }; drag=null
                        true
                    } else {
                        activeDockMenu?.let { it.isFocusable=true; it.update() }; v.parent?.requestDisallowInterceptTouchEvent(false)
                        val dx = event.x - startX
                        val dy = event.y - startY
                        if (kotlin.math.abs(dx) > dp(70) && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.5f && dockPageCount() > 1) {
                            dockCurrentPage = if (dx < 0) (dockCurrentPage + 1).coerceAtMost(dockPageCount() - 1) else (dockCurrentPage - 1).coerceAtLeast(0)
                            // Posted: never rebuild the dock from inside its own touch dispatch.
                            mainHandler.post { rebuildFavorites() }
                            true
                        } else false
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        dragging = false
                        drag?.end(false) {}; drag=null
                        dockMoveKey = null
                        mainHandler.post { rebuildFavorites() }
                        true
                    } else false
                }
                else -> false
            }
        }
    }

    /**
     * Drag handler for the dock item in move mode: the item follows the finger horizontally and, on
     * release, swaps with the exact slot under it on the current dock page. Empty slots participate
     * in the swap, so moving into a gap leaves a gap behind instead of compacting the dock.
     */
    private fun installDockItemDrag(view: View, key: String) {
        var drag: FloatingItemDrag? = null
        var x = 0f; var y = 0f
        view.setOnTouchListener { v, event ->
            when(event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x=event.rawX; y=event.rawY; drag=FloatingItemDrag.row(v,accentColor()) { true } }
                MotionEvent.ACTION_MOVE -> drag?.move(event.rawX-x,event.rawY-y,event.rawX)
                MotionEvent.ACTION_UP -> { drag?.move(event.rawX-x,event.rawY-y,event.rawX); drag?.end(true) { pt -> v.translationX=pt.x.toFloat(); v.translationY=pt.y.toFloat(); finishDockItemMove(v, key) }; drag=null }
                MotionEvent.ACTION_CANCEL -> { drag?.end(false) {}; drag=null; dockMoveKey = null
                    mainHandler.post { rebuildFavorites() } }
            }; true
        }
    }

    private fun finishDockItemMove(view: View, key: String) {
        val perPage = dockItemsPerPage()
        val slots = loadDockSlotKeys().toMutableList()
        val from = slots.indexOf(key)
        if (from < 0) {
            dockMoveKey = null
            rebuildFavorites()
            return
        }
        // Every page always renders exactly [perPage] equal-width slots, including gaps. Resolve the
        // dragged item's center against that full width rather than against the occupied-item count.
        val pageStart = dockCurrentPage * perPage
        val slotSpan = (view.width + dp(6)).coerceAtLeast(1)
        val relativeCenter = view.left - favoritesRow.paddingLeft + view.translationX + view.width / 2f
        val targetSlot = (relativeCenter / slotSpan).toInt().coerceIn(0, perPage - 1)
        val to = pageStart + targetSlot
        if (to in slots.indices && to != from) {
            val displaced = slots[to]
            slots[to] = key
            slots[from] = displaced
            saveDockSlotKeys(slots)
            syncFavoriteKeysFromDock()
        }
        dockMoveKey = null
        rebuildFavorites()
        Toast.makeText(this, "Dock position saved", Toast.LENGTH_SHORT).show()
    }

    /** Bar of favorited apps shown at the top of the drawer/folder view, when enabled and non-empty. */
    /**
     * The favorites bar as a launcher-internal widget (FAVBAR_WIDGET_ID, placed on the home
     * screen or widget sidebar like any system widget). Identical behavior to the drawer/Sideblade
     * bar — same favorites_bar_items order, tap to launch, long-press menu with Move-item reorder —
     * because every surface reads and writes the same pref. Rendered regardless of the
     * folders/Sideblade bar toggle: placing the widget IS the opt-in for this surface.
     */
    private fun favoritesBarWidgetView(): View {
        val favApps = favoritesBarDisplayKeys().mapNotNull(::resolveFavoriteBarApp)
        if (favoritesBarMoveKey != null && favApps.none { "app:${it.component.flattenToString()}" == favoritesBarMoveKey }) {
            favoritesBarMoveKey = null
        }
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            onPalette { background = roundPanel(C_PANEL_SOFT, 20) }
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        if (favApps.isEmpty()) {
            shell.addView(TextView(this).apply {
                text = "No favorites yet · long-press an app in the drawer to add it to the favorites bar"
                setTextColor(C_MUTED)
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(dp(10), 0, dp(10), 0)
            }, LinearLayout.LayoutParams(-1, -1))
            return shell
        }
        val widgetRowLayout = FavoritesWidgetRowLayoutPolicy.forWidget()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = when (widgetRowLayout.alignment) {
                FavoritesRowAlignment.CENTER -> Gravity.CENTER
                FavoritesRowAlignment.START -> Gravity.START
            }
            clipChildren = false // an item mid-drag may poke past its slot
        }
        favApps.forEach { app ->
            val key = "app:${app.component.flattenToString()}"
            val item = favoritesBarItemView(app)
            // The item owns hold arbitration, including cancellation of the widget timer.
            row.addView(item, LinearLayout.LayoutParams(dp(60), -1).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        val scroll = HorizontalScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = widgetRowLayout.fillViewport
            addView(row, ViewGroup.LayoutParams(-1, -1))
        }
        shell.addView(scroll, LinearLayout.LayoutParams(-1, -1))
        return shell
    }

    /** Stops the enclosing WidgetCellContainer (if any) from stealing this hold as a widget move. */
    private fun cancelWidgetContainerHold(view: View) {
        var p: android.view.ViewParent? = view.parent
        while (p != null && p !is WidgetCellContainer) p = p.parent
        (p as? WidgetCellContainer)?.cancelPendingLongPress()
    }

    /** Rebuilds whichever surface currently hosts the favorites bar (drawer bar, or the internal
     *  favorites-bar widget on the home screen / widget sidebar) after move-mode or order changes. */
    private fun refreshFavoritesBarSurfaces() {
        if (inDrawer) {
            buildDrawerUi(drawerFolderStack.lastOrNull())
        } else if (simpleModeEnabled() && currentSettingsTitle.isEmpty()) {
            refreshSimpleFavoritesRow()
        } else if (!inSettings) {
            rebuildWidgetLayer()
            sidebarWidgetLayer?.let { rebuildWidgetSurface(it, "widgets_sidebar_placed", ::sidebarWidgetCols, ::sidebarWidgetRows, ::sidebarWidgetCellWidthPx, ::sidebarWidgetRowHeightPx) }
        }
    }

    private fun buildFavoritesBarRow(): View? {
        if (!favoritesBarEnabled()) return null
        val favApps = favoritesBarDisplayKeys().mapNotNull(::resolveFavoriteBarApp)
        if (favApps.isEmpty()) return null
        if (favoritesBarMoveKey != null && favApps.none { "app:${it.component.flattenToString()}" == favoritesBarMoveKey }) {
            favoritesBarMoveKey = null
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false // an item mid-drag may poke past its slot
        }
        favApps.forEach { app ->
            row.addView(favoritesBarItemView(app), LinearLayout.LayoutParams(dp(60), -1).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        val scroll = HorizontalScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(row, ViewGroup.LayoutParams(-2, -1))
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            onPalette { background = roundPanel(C_PANEL_SOFT, 20) }
            setPadding(dp(4), dp(4), dp(4), dp(4))
            addView(scroll, LinearLayout.LayoutParams(-1, -1))
        }
    }

    /**
     * Simple mode's pinned favorites row: same membership (favorites_bar_items), same
     * usage-adaptive order, and the same item interactions (tap to launch, long-press menu with
     * Move-item drag reorder) as the drawer's Favorites bar — but rendered label-only (Aphelion's
     * segmented quick-launch row, approved by Tyler) in Simple's wallpaper-first styling. Every
     * slot expands to its full label width without changing the type size or weight; spare viewport
     * width is shared between slots, while longer rows remain horizontally scrollable.
     */
    private fun buildSimpleFavoritesRow(): View? {
        if (!favoritesBarEnabled()) return null
        val favApps = favoritesBarDisplayKeys().mapNotNull(::resolveFavoriteBarApp)
        if (favApps.isEmpty()) return null
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false // an item mid-drag may poke past its slot
        }
        val itemViews = mutableListOf<View>()
        favApps.forEachIndexed { index, app ->
            if (SimpleFavoritesRowPolicy.showSeparatorBefore(index, favApps.size)) {
                row.addView(View(this).apply {
                    onPalette { setBackgroundColor(SimpleFavoritesRowPolicy.dividerColor(accentColor())) }
                }, LinearLayout.LayoutParams(dp(1), -1).apply { setMargins(0, dp(9), 0, dp(9)) })
            }
            val item = simpleFavoritesItemView(app)
            itemViews += item
            item.minimumWidth = dp(SimpleFavoritesRowPolicy.MIN_SLOT_WIDTH_DP)
            row.addView(item, LinearLayout.LayoutParams(-2, -1))
        }
        return HorizontalScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            isHorizontalScrollBarEnabled = false
            onPalette { background = roundPanel(surfaceColor(190, 0.04f), 18) }
            // Mirror the app list's vertical treatment on this horizontal viewport: favorites are
            // cropped to the panel's rounded left/right outline and fade as they scroll beneath it.
            clipToOutline = true
            clipChildren = true
            clipToPadding = true
            isHorizontalFadingEdgeEnabled = true
            setFadingEdgeLength(dp(18))
            setPadding(dp(6), dp(2), dp(10), dp(2))
            addView(row, ViewGroup.LayoutParams(-2, -1))
            // Measure every complete label first. If the content fits, share only the spare width
            // between slots; never force a long label into an equal-width segment and truncate it.
            doOnPreDraw { scrollView ->
                val availableWidth = scrollView.width - scrollView.paddingLeft - scrollView.paddingRight
                val spareWidth = availableWidth - row.measuredWidth
                if (spareWidth > 0 && itemViews.isNotEmpty()) {
                    val perItem = spareWidth / itemViews.size
                    var remainder = spareWidth % itemViews.size
                    row.layoutParams.width = -1
                    itemViews.forEach { item ->
                        val extraPixel = if (remainder-- > 0) 1 else 0
                        item.layoutParams = LinearLayout.LayoutParams(item.measuredWidth + perItem + extraPixel, -1)
                    }
                    row.requestLayout()
                }
            }
        }
    }

    /**
     * Simple mode's label-only favorites item: no icon, one centered full label in Simple's
     * list typography. Shares [favoritesBarItemView]'s interactions (tap to launch, long-press
     * menu, Move-item highlight/dim, drag reorder) but never its icon layout, so the normal-mode
     * bar and drawer stay icon-based.
     */
    private fun simpleFavoritesItemView(app: AppEntry): View = TextView(this).apply {
        val key = "app:${app.component.flattenToString()}"
        tag = key
        val moving = favoritesBarMoveKey == key
        text = app.label
        typeface = globalTypeface()
        textSize = 15f
        setTextColor(C_TEXT)
        setShadowLayer(1.6f, 0f, 1f, Color.BLACK)
        gravity = Gravity.CENTER
        isSingleLine = true
        setPadding(dp(6), 0, dp(6), 0)
        if (moving) {
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.argb(36, Color.red(accentColor()), Color.green(accentColor()), Color.blue(accentColor())))
                setStroke(dp(2), accentColor())
            }
        } else if (favoritesBarMoveKey != null) {
            alpha = 0.55f
        }
        setOnClickListener { launchApp(app) }
        installHeldItem(this, onDown={cancelWidgetContainerHold(this)}, menu={heldMenu.open { if(simpleModeEnabled() && !inDrawer) showSimpleAppMenu(this,app) else showAppLongPressMenu(app,this) }},
            begin={ if(workspaceRepository.isDemoActive()) null else FloatingItemDrag.row(this,accentColor()) { it.tag is String } },
            drop={ pt -> finishFavoritesBarItemMove(this,key,pt.x) })
    }

    /**
     * Resolves a persisted favorite across launcher-activity alias changes made by app updates.
     * Exact component identity remains authoritative; package fallback is only used when that old
     * component no longer appears in the current launcher inventory.
     */
    private fun resolveFavoriteBarApp(key: String): AppEntry? {
        val component = ComponentName.unflattenFromString(key.removePrefix("app:")) ?: return null
        return appIndex[component.flattenToString()]
            ?: allApps.firstOrNull { it.packageName == component.packageName }
    }

    /**
     * Rebuilds only the pinned favorites row in place — never the whole Simple home — so adding or
     * removing a favorite (from the list's long-press menu, the row itself, or a usage-order drift
     * picked up on resume) never resets the list scroll, search text, or folder stack.
     */
    private fun refreshSimpleFavoritesRow() {
        val host = simpleFavoritesHost ?: return
        host.removeAllViews()
        val row = buildSimpleFavoritesRow()
        host.visibility = if (row == null) View.GONE else View.VISIBLE
        row?.let { host.addView(it, LinearLayout.LayoutParams(-1, -1)) }
    }

    private fun favoritesBarItemView(app: AppEntry): View = LinearLayout(this).apply {
        val key = "app:${app.component.flattenToString()}"
        tag = key
        val moving = favoritesBarMoveKey == key
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(3), dp(3), dp(3), dp(3))
        if (moving) {
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.argb(36, Color.red(accentColor()), Color.green(accentColor()), Color.blue(accentColor())))
                setStroke(dp(2), accentColor())
            }
        } else if (favoritesBarMoveKey != null) {
            alpha = 0.55f
        }
        addView(ImageView(this@MainActivity).apply { setImageDrawable(app.icon); bindWhileAttached(paletteBindings) { invalidate() } }, LinearLayout.LayoutParams(dp(38), dp(38)))
        addView(TextView(this@MainActivity).apply {
            text = app.label
            setTextColor(C_TEXT)
            textSize = 10f
            gravity = Gravity.CENTER
            maxLines = 1
        }, LinearLayout.LayoutParams(-1, -2))
        setOnClickListener { launchApp(app) }
        installHeldItem(this, onDown={cancelWidgetContainerHold(this)}, menu={heldMenu.open { if(simpleModeEnabled() && !inDrawer) showSimpleAppMenu(this,app) else showAppLongPressMenu(app,this) }},
            begin={ if(workspaceRepository.isDemoActive()) null else FloatingItemDrag.row(this,accentColor()) { it.tag is String } },
            drop={ pt -> finishFavoritesBarItemMove(this,key,pt.x) })
    }

    /**
     * Drag handler for the favorites-bar item in move mode: the item follows the finger along the bar
     * and, on release, snaps into the nearest slot; the new order persists in favorites_bar_items (the
     * Sideblade bar shares it). The rebuild is posted to the main looper — never run synchronously
     * from inside onTouch — because tearing views down mid-touch-dispatch corrupts the ViewGroup
     * child array (null children, framework NPEs).
     */


    private fun finishFavoritesBarItemMove(view: View, key: String, offset: Int) {
        favoritesBarMoveKey = null
        val row = view.parent as? ViewGroup ?: return
        val visible = (0 until row.childCount).map(row::getChildAt).filter { it.tag is String }
        val target = visible.minByOrNull { kotlin.math.abs(it.left - (view.left + offset)) }?.tag as? String ?: return
        val stored = loadFavoritesBarKeys()
        // The displayed activity can be a replacement for a retired launcher alias.
        // Reorder the original preference keys, not the resolved activity names.
        val identities = stored.mapNotNull { saved -> resolveFavoriteBarApp(saved)?.let { "app:${it.component.flattenToString()}" to saved } }.toMap()
        val displayed = visible.map { identities[it.tag as String] ?: return }
        val ordered = FavoriteDropOrder.move(stored,displayed,identities[key] ?: return,identities[target] ?: return) ?: return
        prefs.edit().putString("favorites_bar_items",ordered.joinToString("\n")).putBoolean("favorites_bar_manual_order",true).apply()
        mainHandler.post { refreshFavoritesBarSurfaces() }
    }

    private fun installDockPageSwipe(view: View) {
        var startX = 0f
        var startY = 0f
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.x
                    startY = event.y
                    // Claim the touch stream: the dock's empty areas aren't clickable, so returning
                    // false here hands the whole gesture to the home gesture detector below and
                    // ACTION_UP would never arrive — which is exactly what killed dock page swipes.
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = event.x - startX
                    val dy = event.y - startY
                    if (kotlin.math.abs(dx) > dp(70) && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.5f && dockPageCount() > 1) {
                        dockCurrentPage = if (dx < 0) (dockCurrentPage + 1).coerceAtMost(dockPageCount() - 1) else (dockCurrentPage - 1).coerceAtLeast(0)
                        // Posted: never rebuild the dock from inside its own touch dispatch.
                        mainHandler.post { rebuildFavorites() }
                        true
                    } else if (-dy > dp(90) && kotlin.math.abs(dy) > kotlin.math.abs(dx) * 1.5f) {
                        // Swiping up from the dock's empty space runs the same action as the
                        // bottom-of-screen swipe (open app drawer by default) — the dock sits on
                        // top of that gesture's zone, so it should behave as part of it.
                        homeGestureSpecs().firstOrNull { it.key == "swipe_up_bottom_middle" }
                            ?.let { performHomeGestureAction(it) } ?: false
                    } else false
                }
                else -> false
            }
        }
    }

    private fun removeDockItem(key: String, label: String) {
        val items = loadDockItemKeys().toMutableList()
        items.remove(key)
        saveDockItemKeys(items)
        syncFavoriteKeysFromDock()
        rebuildFavorites()
        Toast.makeText(this, "Removed $label from dock", Toast.LENGTH_SHORT).show()
    }

    private fun toggleFavorite(app: AppEntry) {
        val flat = app.component.flattenToString()
        val key = "app:$flat"
        val items = loadDockItemKeys().toMutableList()
        val pinned = if (items.contains(key)) {
            items.remove(key)
            false
        } else {
            if (items.size >= dockCapacity()) {
                Toast.makeText(this, "Dock is full · increase items/pages in Dock settings", Toast.LENGTH_SHORT).show()
                return
            }
            items.add(key)
            true
        }
        saveDockItemKeys(items)
        syncFavoriteKeysFromDock()
        rebuildFavorites()
        Toast.makeText(this, if (pinned) "Pinned ${app.label}" else "Unpinned ${app.label}", Toast.LENGTH_SHORT).show()
    }

    private fun toggleFolderDock(folder: FolderEntry) {
        val key = "folder:${folder.id}"
        val items = loadDockItemKeys().toMutableList()
        val pinned = if (items.contains(key)) {
            items.remove(key)
            false
        } else {
            if (items.size >= dockCapacity()) {
                Toast.makeText(this, "Dock is full · increase items/pages in Dock settings", Toast.LENGTH_SHORT).show()
                return
            }
            items.add(key)
            true
        }
        saveDockItemKeys(items)
        syncFavoriteKeysFromDock()
        rebuildFavorites()
        Toast.makeText(this, if (pinned) "Pinned ${folder.name}" else "Unpinned ${folder.name}", Toast.LENGTH_SHORT).show()
    }

    private fun launchApp(app: AppEntry) {
        if (workspaceRepository.isDemoActive()) {
            Toast.makeText(this, "${app.label} is a fictional showcase app · no device app was opened", Toast.LENGTH_LONG).show()
            return
        }
        try {
            if (::search.isInitialized) {
                search.clearFocus()
                (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(search.windowToken, 0)
            }
            val intent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                component = app.component
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
            }
            startActivity(intent)
            // Reset the hidden Simple-mode list immediately after a successful launch so either
            // Back or Home returns from the app to the top-level list rather than the old folder.
            if (simpleModeEnabled()) returnSimpleListToTop()
            recordFavoriteLaunch(app)
        } catch (e: Exception) {
            Toast.makeText(this, "Could not open ${app.label}: ${e.javaClass.simpleName}", Toast.LENGTH_LONG).show()
        }
    }

    /**
     * Counts a *successful* launch (called only after [startActivity] returns) for the Favorites-bar
     * usage model, but only when the app is actually a current favorite — non-favorites carry no
     * ordering influence, so tracking them would just bloat the learned data. Failed or
     * resolution-missing launches never reach here because they throw before this call. The new order
     * is applied at the next safe rebuild (onResume via [applyPendingFavoritesReorder]), never mid-touch.
     */
    private fun recordFavoriteLaunch(app: AppEntry) {
        val key = "app:${app.component.flattenToString()}"
        if (!loadFavoritesBarKeys().contains(key)) return
        favoritesUsageStore.recordLaunch(key)
    }

    private fun openHomeSettings() {
        try {
            startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun isElysiumDefaultHome(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = getSystemService(RoleManager::class.java) ?: return false
            return roleManager.isRoleHeld(RoleManager.ROLE_HOME)
        }
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolved = packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
        return resolved?.activityInfo?.packageName == packageName
    }

    /**
     * One-shot default-Home ask at the onboarding completion boundary. API 29+ goes through the
     * proper RoleManager HOME request; older releases and OEM builds without the role fall back to
     * the system home settings. Never fires when Elysium already holds the role. The result needs
     * no handling: onResume's [refreshDefaultHomeBanner] observes whatever the user decided.
     */
    private fun requestDefaultHomeAfterOnboarding() {
        val roleManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            getSystemService(RoleManager::class.java)
        } else null
        when (
            DefaultHomeRequestPolicy.choose(
                sdkInt = Build.VERSION.SDK_INT,
                elysiumIsDefault = isElysiumDefaultHome(),
                roleAvailable = roleManager?.isRoleAvailable(RoleManager.ROLE_HOME) == true,
            )
        ) {
            DefaultHomeRequest.NONE -> Unit
            DefaultHomeRequest.ROLE_MANAGER -> try {
                @Suppress("DEPRECATION")
                startActivityForResult(roleManager!!.createRequestRoleIntent(RoleManager.ROLE_HOME), REQUEST_HOME_ROLE)
            } catch (_: Exception) {
                // OEM RoleManager implementations can throw despite reporting the role available.
                openHomeSettings()
            }
            DefaultHomeRequest.HOME_SETTINGS -> openHomeSettings()
        }
    }

    /**
     * Passive default-home notice on the main Settings page; hidden once Elysium holds the HOME
     * role. The active ask happens once at onboarding completion ([requestDefaultHomeAfterOnboarding]);
     * this banner is the non-interrupting reminder everywhere else. Returning from the system home
     * settings refreshes it so a completed switch hides the card.
     */
    private fun refreshDefaultHomeBanner() {
        val banner = defaultHomeBanner ?: return
        banner.visibility = if (isElysiumDefaultHome()) View.GONE else View.VISIBLE
    }

    private fun EditText.singleLine() {
        setSingleLine(true)
        imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
    }

    private fun Button.styleButton(primary: Boolean = false) {
        setTextColor(C_TEXT)
        textSize = 13f
        onPalette { background = roundPanel(if (primary) surfaceColor(255, 0.14f) else C_PANEL, 16) }
        setAllCaps(false)
    }

    private fun roundPanel(color: Int, radiusDp: Int): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        setStroke(dp(1), C_STROKE)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private inner class HomeDebugOverlayView(context: Context) : View(context) {
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.argb(38, 238, 238, 238) }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2).toFloat(); color = Color.argb(185, 238, 238, 238) }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C_TEXT; textSize = dp(10).toFloat() }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val seen = linkedSetOf<String>()
            activeHomeGestureSpecs().filter { homeGestureDebugZoneEnabled(it) }.forEach { spec ->
                val rects = if (spec.kind == "pinch") {
                    val pair = homeGestureDiagonalRects(spec, width.toFloat(), height.toFloat())
                    listOf(pair.first, pair.second)
                } else listOf(homeGestureRect(spec, width.toFloat(), height.toFloat()))
                rects.forEach { rect ->
                    val key = "${rect.left.toInt()},${rect.top.toInt()},${rect.right.toInt()},${rect.bottom.toInt()}"
                    if (seen.add(key)) {
                        canvas.drawRoundRect(rect, dp(8).toFloat(), dp(8).toFloat(), fillPaint)
                        canvas.drawRoundRect(rect, dp(8).toFloat(), dp(8).toFloat(), strokePaint)
                        canvas.drawText(homeGestureLocationLabel(spec), rect.left + dp(6), rect.top + dp(16), textPaint)
                    }
                }
            }
        }
    }

    private inner class HomeGesturePreviewView(context: Context, private val spec: HomeGestureSpec) : View(context) {
        private val phonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
            color = Color.argb(180, 255, 226, 142)
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.argb(82, 255, 226, 142)
        }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
            color = C_GOLD
        }
        private val swipePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(3).toFloat()
            strokeCap = Paint.Cap.ROUND
            color = Color.argb(150, 238, 238, 238)
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = C_TEXT
            textSize = dp(11).toFloat()
        }
        private val dimTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = C_MUTED
            textSize = dp(10).toFloat()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val pad = dp(10).toFloat()
            val phone = RectF(pad, pad, width - pad, height - pad)
            canvas.drawRoundRect(phone, dp(18).toFloat(), dp(18).toFloat(), phonePaint)
            canvas.drawText(spec.title, phone.left + dp(12), phone.top + dp(22), textPaint)
            canvas.drawText("${homeGestureLocationLabel(spec)} · ${homeGestureWidthDp(spec)}dp × ${homeGestureHeightDp(spec)}dp", phone.left + dp(12), phone.bottom - dp(26), dimTextPaint)
            canvas.drawText(when (spec.kind) { "tap" -> "pulse = double tap timing"; "double_slide" -> "pulse + line = second tap slide"; "pinch" -> "two lines = pinch sensitivity"; "rotate" -> "arc = rotation sensitivity"; else -> "line = sensitivity / swipe length" }, phone.left + dp(12), phone.bottom - dp(10), dimTextPaint)
            if (spec.kind == "rotate") {
                val rect = homeGesturePreviewRect(spec, phone)
                drawPreviewRect(canvas, rect)
                drawHomeRotate(canvas, rect, spec)
            } else if (spec.kind == "pinch") {
                val (a, b) = homeGesturePreviewDiagonalRects(spec, phone)
                drawPreviewRect(canvas, a)
                drawPreviewRect(canvas, b)
                drawHomePinch(canvas, a, b, spec)
            } else {
                val rect = homeGesturePreviewRect(spec, phone)
                drawPreviewRect(canvas, rect)
                when (spec.kind) {
                    "tap" -> drawTapPulse(canvas, rect)
                    "double_slide" -> {
                        drawTapPulse(canvas, rect)
                        drawHomeSwipe(canvas, rect, spec)
                    }
                    else -> drawHomeSwipe(canvas, rect, spec)
                }
            }
            postInvalidateDelayed(33)
        }

        private fun drawPreviewRect(canvas: Canvas, rect: RectF) {
            canvas.drawRoundRect(rect, dp(8).toFloat(), dp(8).toFloat(), fillPaint)
            canvas.drawRoundRect(rect, dp(8).toFloat(), dp(8).toFloat(), strokePaint)
        }

        private fun drawHomeRotate(canvas: Canvas, rect: RectF, spec: HomeGestureSpec) {
            val progress = ((System.currentTimeMillis() % 1400L).toFloat() / 1400f).coerceAtLeast(0.15f)
            val clockwise = !spec.title.lowercase(Locale.US).contains("counter")
            val radius = kotlin.math.min(rect.width(), rect.height()) * 0.28f
            val cx = rect.centerX()
            val cy = rect.centerY()
            val baseAngle = if (clockwise) -135f else 135f
            val sweep = homeGestureSensitivityDp(spec).coerceIn(10, 180).toFloat() * progress * if (clockwise) 1f else -1f
            val oval = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
            canvas.drawArc(oval, baseAngle, sweep, false, swipePaint)
            val endAngle = Math.toRadians((baseAngle + sweep).toDouble())
            val ex = cx + kotlin.math.cos(endAngle).toFloat() * radius
            val ey = cy + kotlin.math.sin(endAngle).toFloat() * radius
            canvas.drawCircle(cx - radius * 0.72f, cy, dp(4).toFloat(), swipePaint)
            canvas.drawCircle(cx + radius * 0.72f, cy, dp(4).toFloat(), swipePaint)
            canvas.drawCircle(ex, ey, dp(3).toFloat(), swipePaint)
        }

        private fun drawHomePinch(canvas: Canvas, first: RectF, second: RectF, spec: HomeGestureSpec) {
            val progress = ((System.currentTimeMillis() % 1200L).toFloat() / 1200f).coerceAtLeast(0.15f)
            val amount = dp(homeGestureSensitivityDp(spec)).toFloat().coerceAtLeast(dp(20).toFloat()) * progress
            val inward = spec.title.lowercase(Locale.US).contains("pinch in")
            fun drawFinger(rect: RectF, towardX: Float, towardY: Float) {
                val sx = rect.centerX()
                val sy = rect.centerY()
                val vx = towardX - sx
                val vy = towardY - sy
                val dist = kotlin.math.sqrt(vx * vx + vy * vy).coerceAtLeast(1f)
                val dir = if (inward) 1f else -1f
                val ex = (sx + dir * amount * vx / dist).coerceIn(rect.left, rect.right)
                val ey = (sy + dir * amount * vy / dist).coerceIn(rect.top, rect.bottom)
                canvas.drawLine(sx, sy, ex, ey, swipePaint)
                canvas.drawCircle(ex, ey, dp(3).toFloat(), swipePaint)
            }
            drawFinger(first, second.centerX(), second.centerY())
            drawFinger(second, first.centerX(), first.centerY())
        }

        private fun drawTapPulse(canvas: Canvas, rect: RectF) {
            val progress = ((System.currentTimeMillis() % 900L).toFloat() / 900f)
            val radius = dp(10) + progress * (kotlin.math.min(rect.width(), rect.height()) / 3f)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = dp(2).toFloat()
                color = Color.argb((180 * (1f - progress)).toInt().coerceIn(30, 180), 238, 238, 238)
            }
            canvas.drawCircle(rect.centerX(), rect.centerY(), radius, paint)
            canvas.drawCircle(rect.centerX(), rect.centerY(), dp(4).toFloat(), swipePaint)
        }

        private fun drawHomeSwipe(canvas: Canvas, rect: RectF, spec: HomeGestureSpec) {
            val progress = ((System.currentTimeMillis() % 1200L).toFloat() / 1200f).coerceAtLeast(0.15f)
            val length = (kotlin.math.min(rect.width(), rect.height()) * (homeGestureSensitivityDp(spec) / 300f).coerceIn(0.16f, 0.9f)) * progress
            val cx = rect.centerX()
            val cy = rect.centerY()
            val title = spec.title.lowercase(Locale.US)
            val (sx, sy, ex, ey) = when {
                title.contains("left to center") -> floatArrayOf(rect.left + dp(8), cy, (rect.left + dp(8) + length).coerceAtMost(rect.right - dp(8)), cy)
                title.contains("right to center") -> floatArrayOf(rect.right - dp(8), cy, (rect.right - dp(8) - length).coerceAtLeast(rect.left + dp(8)), cy)
                title.contains("swipe left") -> floatArrayOf(cx + length / 2f, cy, cx - length / 2f, cy)
                title.contains("swipe right") -> floatArrayOf(cx - length / 2f, cy, cx + length / 2f, cy)
                title.contains("swipe down") -> floatArrayOf(cx, (cy - length / 2f).coerceAtLeast(rect.top + dp(8)), cx, (cy + length / 2f).coerceAtMost(rect.bottom - dp(8)))
                else -> floatArrayOf(cx, (cy + length / 2f).coerceAtMost(rect.bottom - dp(8)), cx, (cy - length / 2f).coerceAtLeast(rect.top + dp(8)))
            }
            canvas.drawLine(sx, sy, ex, ey, swipePaint)
            canvas.drawCircle(ex, ey, dp(3).toFloat(), swipePaint)
            if (spec.kind == "two_swipe") {
                canvas.drawLine(sx + dp(12), sy, ex + dp(12), ey, swipePaint)
                canvas.drawCircle(ex + dp(12), ey, dp(3).toFloat(), swipePaint)
            }
        }

        private fun homeGesturePreviewDiagonalRects(spec: HomeGestureSpec, phone: RectF): Pair<RectF, RectF> {
            return if (homeGestureLocation(spec) == "diag_tl_br") {
                Pair(homeGesturePreviewRectAt(spec, phone, "top_left"), homeGesturePreviewRectAt(spec, phone, "bottom_right"))
            } else {
                Pair(homeGesturePreviewRectAt(spec, phone, "top_right"), homeGesturePreviewRectAt(spec, phone, "bottom_left"))
            }
        }

        private fun homeGesturePreviewRectAt(spec: HomeGestureSpec, phone: RectF, location: String): RectF {
            val rw = (homeGestureWidthDp(spec) / 900f).coerceIn(0.06f, 1f) * phone.width()
            val rh = (homeGestureHeightDp(spec) / 900f).coerceIn(0.06f, 1f) * phone.height()
            val (left, top) = when (location) {
                "top_left" -> Pair(phone.left, phone.top)
                "top_right" -> Pair(phone.right - rw, phone.top)
                "bottom_left" -> Pair(phone.left, phone.bottom - rh)
                "bottom_right" -> Pair(phone.right - rw, phone.bottom - rh)
                else -> Pair(phone.left + (phone.width() - rw) / 2f, phone.top + (phone.height() - rh) / 2f)
            }
            return RectF(left, top, left + rw, top + rh)
        }

        private fun homeGesturePreviewRect(spec: HomeGestureSpec, phone: RectF): RectF {
            val rw = (homeGestureWidthDp(spec) / 900f).coerceIn(0.06f, 1f) * phone.width()
            val rh = (homeGestureHeightDp(spec) / 900f).coerceIn(0.06f, 1f) * phone.height()
            val (left, top) = when (homeGestureLocation(spec)) {
                "top" -> Pair(phone.left + (phone.width() - rw) / 2f, phone.top)
                "bottom" -> Pair(phone.left + (phone.width() - rw) / 2f, phone.bottom - rh)
                "left" -> Pair(phone.left, phone.top + (phone.height() - rh) / 2f)
                "right" -> Pair(phone.right - rw, phone.top + (phone.height() - rh) / 2f)
                "top_center" -> Pair(phone.left + (phone.width() - rw) / 2f, phone.top)
                "bottom_center" -> Pair(phone.left + (phone.width() - rw) / 2f, phone.bottom - rh)
                "top_left" -> Pair(phone.left, phone.top)
                "top_right" -> Pair(phone.right - rw, phone.top)
                "bottom_left" -> Pair(phone.left, phone.bottom - rh)
                "bottom_right" -> Pair(phone.right - rw, phone.bottom - rh)
                else -> Pair(phone.left + (phone.width() - rw) / 2f, phone.top + (phone.height() - rh) / 2f)
            }
            return RectF(left, top, left + rw, top + rh)
        }
    }

    private inner class DrawerAdapter(private val items: List<DrawerItem>) : BaseAdapter() {
        override fun getCount(): Int = items.size
        override fun getItem(position: Int): Any = items[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val view = (convertView as? LinearLayout) ?: LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                onPalette { background = roundPanel(C_PANEL_SOFT, 18) }
                setPadding(dp(6), dp(8), dp(6), dp(6))
                addView(ImageView(this@MainActivity).apply { id = generatedIconViewId }, LinearLayout.LayoutParams(dp(42), dp(42)))
                addView(TextView(this@MainActivity).apply {
                    id = generatedLabelViewId
                    setTextColor(C_TEXT)
                    textSize = 11f
                    gravity = Gravity.CENTER
                    maxLines = 2
                }, LinearLayout.LayoutParams(-1, dp(36)))
            }
            when (val item = items[position]) {
                is DrawerItem.App -> {
                    view.findViewById<ImageView>(generatedIconViewId).setImageDrawable(item.entry.icon)
                    view.findViewById<TextView>(generatedLabelViewId).text = item.entry.label
                    view.alpha = if (favoriteKeys.contains(item.entry.component.flattenToString())) 1f else 0.92f
                }
                is DrawerItem.Folder -> {
                    view.findViewById<ImageView>(generatedIconViewId).setImageDrawable(folderIconDrawable(item.folder))
                    view.findViewById<TextView>(generatedLabelViewId).text = item.folder.name
                    view.alpha = 1f
                }
            }
            return view
        }
    }

    // computeEdgeColors removed — no longer rendering custom wallpaper layers

    // ---- Custom folder icons ----

    private var pendingFolderIconId: String? = null
    // Decoded custom folder icon bitmaps by folder id; a null value means "checked, no custom icon"
    // so missing files aren't re-stat'd on every UI rebuild. Bitmaps are pre-downscaled at pick time.
    private val folderIconBitmapCache = mutableMapOf<String, Bitmap?>()

    private fun folderIconFile(folderId: String): File = File(File(filesDir, "folder_icons"), "$folderId.png")

    private fun hasCustomFolderIcon(folderId: String): Boolean = folderCustomIconBitmap(folderId) != null

    private fun folderCustomIconBitmap(folderId: String): Bitmap? {
        if (folderIconBitmapCache.containsKey(folderId)) return folderIconBitmapCache[folderId]
        val file = folderIconFile(folderId)
        val bmp = if (file.exists()) runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull() else null
        folderIconBitmapCache[folderId] = bmp
        return bmp
    }

    private fun openFolderIconPicker(folderId: String) {
        pendingFolderIconId = folderId
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivityForResult(intent, REQUEST_PICK_FOLDER_ICON)
        } catch (e: Exception) {
            pendingFolderIconId = null
            Toast.makeText(this, "Could not open image picker: ${e.javaClass.simpleName}", Toast.LENGTH_LONG).show()
        }
    }

    /**
     * Copies the picked image into app-private storage as this folder's icon, downscaled to ≤256px
     * so a full-size camera photo never sits in memory once per folder row. The original stays on the
     * user's device untouched; deleting/moving it later can't break the icon.
     */
    private fun onFolderIconPicked(folderId: String, uri: Uri) {
        thread {
            val saved = runCatching {
                val target = 256
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= target && sample < 16) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                val decoded = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                    ?: throw IOException("Could not read image")
                val scale = (target.toFloat() / maxOf(decoded.width, decoded.height)).coerceAtMost(1f)
                val bmp = if (scale < 1f) {
                    Bitmap.createScaledBitmap(
                        decoded,
                        (decoded.width * scale).toInt().coerceAtLeast(1),
                        (decoded.height * scale).toInt().coerceAtLeast(1),
                        true
                    )
                } else decoded
                val file = folderIconFile(folderId)
                file.parentFile?.mkdirs()
                file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                true
            }.getOrDefault(false)
            mainHandler.post {
                folderIconBitmapCache.remove(folderId)
                if (saved) {
                    if (folderId == DEFAULT_FOLDER_STYLE_ID) {
                        saveDefaultFolderStyle(defaultFolderStyle().copy(iconSource = FolderIconSource.CUSTOM))
                    } else {
                        // Picking an image is meant to act on this folder right away, the same way the file
                        // write itself isn't rolled back by Cancel — flip the active source to Custom so the
                        // newly picked image is actually what renders, without waiting for Save.
                        folderStudioDrafts[folderId]?.let { draft ->
                            draft.state = draft.state.copy(style = draft.state.style.copy(iconSource = FolderIconSource.CUSTOM))
                        }
                        if (activeFolderStudioId != folderId) {
                            val folder = loadFolders().firstOrNull { it.id == folderId }
                            val persisted = folderStudioStore.loadState(folderId, folder?.childKeys ?: emptyList(), true)
                            folderStudioStore.saveState(persisted.copy(style = persisted.style.copy(iconSource = FolderIconSource.CUSTOM)))
                        }
                    }
                }
                Toast.makeText(
                    this,
                    if (saved) "Folder icon updated" else "Could not use that image",
                    Toast.LENGTH_SHORT
                ).show()
                when {
                    folderId == DEFAULT_FOLDER_STYLE_ID -> buildThemeSettingsUi()
                    activeFolderStudioId == folderId -> buildFolderStudioUi(folderId)
                    inSettings -> buildFolderSettingsUi()
                    inDrawer -> refreshDrawerItems()
                    else -> rebuildFavorites()
                }
            }
        }
    }

    private fun resetFolderIcon(folderId: String) {
        folderIconFile(folderId).delete()
        folderIconBitmapCache.remove(folderId)
        if (folderId == DEFAULT_FOLDER_STYLE_ID) {
            if (defaultFolderStyle().iconSource == FolderIconSource.CUSTOM) {
                saveDefaultFolderStyle(defaultFolderStyle().copy(iconSource = FolderIconSource.BUILT_IN))
            }
        } else {
            folderStudioDrafts[folderId]?.let { draft ->
                if (draft.state.style.iconSource == FolderIconSource.CUSTOM) {
                    draft.state = draft.state.copy(style = draft.state.style.copy(iconSource = FolderIconSource.DEFAULT))
                }
            }
            if (activeFolderStudioId != folderId) {
                val folder = loadFolders().firstOrNull { it.id == folderId }
                val persisted = folderStudioStore.loadState(folderId, folder?.childKeys ?: emptyList(), false)
                if (persisted.style.iconSource == FolderIconSource.CUSTOM) {
                    folderStudioStore.saveState(persisted.copy(style = persisted.style.copy(iconSource = FolderIconSource.DEFAULT)))
                }
            }
        }
        Toast.makeText(this, "Folder icon reset to the themed style", Toast.LENGTH_SHORT).show()
    }

    /**
     * The actual per-folder icon used everywhere (home grid, dock, drawer rows): loads this folder's
     * persisted [FolderStudioState] — falling back to the global default style for folders that follow
     * it or predate Folder Studio — and renders through the shared [FolderIconRenderer], the exact
     * same renderer the Folder Studio live preview and Sideblade use, with this folder's real
     * (materialized) child icons. This is what keeps every surface from ever drifting apart.
     */
    private fun folderIconDrawable(folder: FolderEntry): Drawable {
        folderDrawableCache[folder.id]?.let { cached ->
            return cached.constantState?.newDrawable(resources)?.mutate() ?: cached
        }
        val state = folderStudioStore.loadState(folder.id, folder.childKeys, hasCustomFolderIcon(folder.id))
        val style = effectiveFolderStyle(state.followDefaultStyle, state.style)
        val childIcons = if (FolderIconMaterializationPolicy.needsChildIcons(style.showAppPreviewGrid)) {
            folderChildPreviewIcons(folder.childKeys)
        } else {
            emptyList()
        }
        val customIcon = if (FolderIconMaterializationPolicy.needsCustomBitmap(style.iconSource)) {
            folderCustomIconBitmap(folder.id)
        } else {
            null
        }
        return folderIconRenderer.folderDrawable(style, childIcons, customIcon).also {
            folderDrawableCache[folder.id] = it
        }
    }

    /**
     * Folder Studio's live top preview. Just forwards to the shared [FolderIconRenderer] — the exact
     * same renderer the actual launcher folder icon (and Sideblade) renders with — so nothing here
     * can visually diverge from it.
     * Properties are re-assigned (not mutated in place) so setting them invalidates and repaints
     * immediately, which is what makes every Style-tab control feel live.
     */
    private inner class FolderStudioPreviewView(context: Context) : View(context) {
        var style: FolderStyleConfig = FolderStyleConfig.DEFAULT
            set(value) { field = value; invalidate() }
        var childIcons: List<Drawable> = emptyList()
            set(value) { field = value; invalidate() }
        var customIcon: Bitmap? = null
            set(value) { field = value; invalidate() }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (width <= 0 || height <= 0) return
            folderIconRenderer.folderDrawable(style, childIcons, customIcon).apply {
                setBounds(0, 0, width, height)
                draw(canvas)
            }
        }
    }

    // ---- Home screen icon grid (apps and folders) ----

    private lateinit var homeItemLayer: FrameLayout
    // Id of the home item currently in move mode (long-press → Move), or null when idle.
    private var homeMoveItemId: String? = null

    /** The grid overlays read move/edit state lazily at draw time, so every state flip must poke
     *  all three surfaces to redraw — otherwise a grid would linger or stay hidden one frame on. */
    private fun invalidateMoveModeGrids() {
        if (::homeItemLayer.isInitialized) homeItemLayer.invalidate()
        if (::widgetLayer.isInitialized) widgetLayer.invalidate()
        sidebarWidgetLayer?.invalidate()
    }

    private data class HomeItem(val id: String, val key: String, val col: Int, val row: Int)

    private fun homeGridCols(): Int = prefs.getInt("home_grid_cols", 4).coerceIn(3, 8)

    private fun homeGridHorizontalMetrics(): HomeGridHorizontalMetrics =
        HomeGridHorizontalGeometry.calculate(
            availableWidthPx = if (::homeItemLayer.isInitialized && homeItemLayer.width > 0) {
                homeItemLayer.width
            } else {
                resources.displayMetrics.widthPixels
            },
            columns = homeGridCols(),
            desiredHorizontalPaddingPx = dp(24),
        )

    /** Icon cells always fit inside the measured home layer, including at eight columns. */
    private fun homeGridCellPx(): Int = homeGridHorizontalMetrics().cellWidthPx

    /** Cell height — just enough for icon (46dp) + label + padding. Independent of width
     *  so wide layouts don't waste vertical space. */
    private fun homeGridCellHPx(): Int = dp(68)

    /** Centers the integer-width grid, sharing any division remainder across both sides. */
    private fun homeGridLeftPx(): Int = homeGridHorizontalMetrics().leftPx

    private fun homeGridTopPx(): Int = dp(16)

    /** Bottom padding below the grid — reserves space for the dock when visible, minimal otherwise.
     *  Includes the root's bottom design padding (18dp) because items are positioned inside a
     *  FrameLayout that sits above the root's LinearLayout in z-order. */
    private fun homeGridBottomPadPx(): Int =
        if (dockEnabled()) dp(92) + dp(12) + dp(18) else dp(12)

    /** The actual home-item viewport after live insets have been applied. During the pre-layout
     *  bootstrap only, derive a conservative fallback from display/system-bar dimensions. */
    private fun homeContentAreaHeightPx(): Int {
        if (::homeItemLayer.isInitialized && homeItemLayer.height > 0) return homeItemLayer.height
        val screenH = resources.displayMetrics.heightPixels
        val rootInsets = ViewCompat.getRootWindowInsets(window.decorView)
        if (rootInsets != null) {
            val bars = rootInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            return screenH - bars.top - bars.bottom
        }
        // WindowInsets not dispatched yet (early in first onCreate) — fall back to the raw
        // display height. The next rebuildHomeItemLayer after insets arrive will correct this.
        return screenH
    }

    /** Rows fit between the top edge and the dock, so icons never draw over the dock.
     *  Caps at the user's explicit row preference when set, otherwise uses the full auto-fit result. */
    private fun homeGridRows(): Int {
        val auto = homeGridMaxRows()
        val explicit = prefs.getInt("home_grid_rows", -1)
        return if (explicit in 1..auto) explicit else auto
    }

    /** Maximum rows that can physically fit — ignores user's explicit preference. */
    private fun homeGridMaxRows(): Int {
        val usable = homeContentAreaHeightPx() - homeGridTopPx() - homeGridBottomPadPx()
        return (usable / homeGridCellHPx()).coerceAtLeast(1)
    }

    /** Vertical step between rows. When there are fewer rows than the max, distributes
     *  them evenly across the available space so the grid fills the screen. */
    private fun homeGridRowStepPx(): Int {
        val rows = homeGridRows()
        val maxRows = homeGridMaxRows()
        if (rows >= maxRows) return homeGridCellHPx()
        val usable = homeContentAreaHeightPx() - homeGridTopPx() - homeGridBottomPadPx()
        return (usable / rows).coerceAtLeast(homeGridCellHPx())
    }

    /** Grid preview of [cols] × [rows] cells with icon-like rectangular proportions, for use at
     *  the top of grid settings pages. Cells are wider than tall like real home-screen icon slots. */
    private fun gridPreview(cols: Int, rows: Int, dotColor: Int = accentColor()): View {
        val cellW = dp(16)
        val cellH = dp(11)
        val gapPx = dp(3)
        val totalW = cols * cellW + (cols - 1) * gapPx
        val totalH = rows * cellH + (rows - 1) * gapPx
        return FrameLayout(this).apply {
            clipChildren = false
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    addView(View(this@MainActivity).apply {
                        background = GradientDrawable().apply {
                            setColor(dotColor)
                            cornerRadius = dp(2).toFloat()
                        }
                    }, FrameLayout.LayoutParams(cellW, cellH).apply {
                        leftMargin = c * (cellW + gapPx)
                        topMargin = r * (cellH + gapPx)
                    })
                }
            }
            layoutParams = FrameLayout.LayoutParams(totalW, totalH).apply {
                gravity = Gravity.CENTER
            }
        }
    }

    private fun loadHomeItems(): List<HomeItem> {
        if (workspaceRepository.isDemoActive()) return DemoCatalog.current().homeItems.map { HomeItem(it.id, it.key, it.col, it.row) }
        val raw = prefs.getString("home_items", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                HomeItem(o.getString("id"), o.getString("key"), o.getInt("col"), o.getInt("row"))
            }
        }.getOrDefault(emptyList())
    }

    private fun saveHomeItems(items: List<HomeItem>) {
        if (workspaceRepository.isDemoActive()) { showDemoLockedFeedback(); return }
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(JSONObject().apply {
                put("id", item.id)
                put("key", item.key)
                put("col", item.col)
                put("row", item.row)
            })
        }
        prefs.edit().putString("home_items", arr.toString()).apply()
    }

    /** Adds an app/folder to the first free home cell (drawer long-press → Add to home screen). */
    private fun addToHomeScreen(key: String, label: String) {
        val items = loadHomeItems()
        if (items.any { it.key == key }) {
            Toast.makeText(this, "$label is already on the home screen", Toast.LENGTH_SHORT).show()
            return
        }
        val cols = homeGridCols()
        val rows = homeGridRows()
        val occupied = items.map { it.col to it.row }.toSet()
        var free: Pair<Int, Int>? = null
        outer@ for (r in 0 until rows) {
            for (c in 0 until cols) {
                if ((c to r) !in occupied) {
                    free = c to r
                    break@outer
                }
            }
        }
        if (free == null) {
            Toast.makeText(this, "Home screen is full · move or remove something first", Toast.LENGTH_LONG).show()
            return
        }
        saveHomeItems(items + HomeItem(UUID.randomUUID().toString(), key, free.first, free.second))
        if (!inDrawer && !inSettings) rebuildHomeItemLayer()
        Toast.makeText(this, "Added $label to the home screen", Toast.LENGTH_SHORT).show()
    }

    /**
     * (Re)places every stored home item on the icon grid. Items whose app/folder can't currently be
     * resolved (uninstalled app, mid-load app list) are skipped for this pass but kept in storage, so
     * a reinstall or the async app load brings them back. Positions from a larger grid (e.g. saved in
     * portrait, shown in landscape) are clamped for display only — storage keeps the original cell.
     */
    private fun rebuildHomeItemLayer() {
        val startedAt = android.os.SystemClock.elapsedRealtime()
        if (!::homeItemLayer.isInitialized) return
        homeItemLayer.removeAllViews()
        val items = loadHomeItems()
        if (homeMoveItemId != null && items.none { it.id == homeMoveItemId }) homeMoveItemId = null
        invalidateMoveModeGrids()
        if (items.isEmpty()) {
            Log.i("ElysiumPerf", "rebuildHomeItemLayer stored=0 rendered=0 total=${android.os.SystemClock.elapsedRealtime() - startedAt}ms")
            return
        }
        val cell = homeGridCellPx()
        val cellH = homeGridCellHPx()
        val rowStep = homeGridRowStepPx()
        val cols = homeGridCols()
        val rows = homeGridRows()
        val requiredFolderIds = items.asSequence()
            .map { it.key }
            .filter { it.startsWith("folder:") }
            .map { it.removePrefix("folder:") }
            .toSet()
        val folders = loadFolders(requiredFolderIds).associateBy { it.id }
        items.forEach { item ->
            val resolved: DrawerItem = when {
                item.key.startsWith("app:") -> appIndex[item.key.removePrefix("app:")]?.let { DrawerItem.App(it) }
                item.key.startsWith("folder:") -> folders[item.key.removePrefix("folder:")]?.let { DrawerItem.Folder(it) }
                else -> null
            } ?: return@forEach
            val itemStartedAt = android.os.SystemClock.elapsedRealtime()
            val col = item.col.coerceIn(0, cols - 1)
            val row = item.row.coerceIn(0, rows - 1)
            homeItemLayer.addView(homeItemView(item, resolved), FrameLayout.LayoutParams(cell, cellH).apply {
                gravity = Gravity.TOP or Gravity.START
                leftMargin = homeGridLeftPx() + col * cell
                topMargin = HomeGridGeometry.itemTopMarginPx(
                    homeGridTopPx(), row, rowStep, cellH
                )
            })
            Log.i("ElysiumPerf", "home item=${resolved.javaClass.simpleName} key=${item.key.take(48)} ${android.os.SystemClock.elapsedRealtime() - itemStartedAt}ms")
        }
        Log.i("ElysiumPerf", "rebuildHomeItemLayer stored=${items.size} rendered=${homeItemLayer.childCount} total=${android.os.SystemClock.elapsedRealtime() - startedAt}ms")
    }

    private fun homeItemView(item: HomeItem, resolved: DrawerItem): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(2), dp(2), dp(2), dp(2))
        val moving = homeMoveItemId == item.id
        if (moving) {
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.argb(36, Color.red(accentColor()), Color.green(accentColor()), Color.blue(accentColor())))
                setStroke(dp(2), accentColor())
            }
        }
        val (label, icon) = when (resolved) {
            is DrawerItem.App -> resolved.entry.label to resolved.entry.icon
            is DrawerItem.Folder -> resolved.folder.name to folderIconDrawable(resolved.folder)
        }
        addView(ImageView(this@MainActivity).apply {
            setImageDrawable(icon)
            bindWhileAttached(paletteBindings) {
                if (resolved is DrawerItem.Folder) setImageDrawable(folderIconDrawable(resolved.folder))
                invalidate()
            }
        }, LinearLayout.LayoutParams(dp(46), dp(46)))
        addView(TextView(this@MainActivity).apply {
            text = label
            setTextColor(C_TEXT)
            textSize = 10.5f
            gravity = Gravity.CENTER
            maxLines = 1
            setShadowLayer(dp(2).toFloat(), 0f, dp(1).toFloat(), Color.argb(160, 0, 0, 0))
        }, LinearLayout.LayoutParams(-1, -2))
        if (moving) {
            installHomeItemDrag(this, item)
        } else {
            tag = item.id
            setOnClickListener {
                when(resolved){ is DrawerItem.App -> launchApp(resolved.entry)
                    is DrawerItem.Folder -> { drawerFolderStack.clear();folderEntryOrigin=FolderEntryOrigin.HOME;drawerFolderStack.add(resolved.folder.id);drawerScopeTransition=-1;buildDrawerUi(resolved.folder.id) } }
            }
            installHeldItem(this,menu={heldMenu.open { showHomeItemMenu(item,resolved,this,true) }},
                begin={ if(workspaceRepository.isDemoActive()) null else { homeMoveItemId=item.id;invalidateMoveModeGrids();homeFloat(this) } },
                drop={ pt -> translationX=pt.x.toFloat();translationY=pt.y.toFloat();finishHomeItemMove(this,item) },
                cancelled={if(homeMoveItemId==item.id){homeMoveItemId=null;invalidateMoveModeGrids()} })
        }
    }

    /** Post-drop menu for a home screen item: remove it, open details, or open the drawer. */
    private fun showHomeItemMenu(item: HomeItem, resolved: DrawerItem, anchor: View, preferAbove: Boolean = false) {
        if (workspaceRepository.isDemoActive()) {
            showStyledMenu(anchor, listOf(
                "Protected showcase layout" to { showDemoLockedFeedback() },
                "Open app drawer" to { buildDrawerUi() }
            ), preferAbove)
            return
        }
        val options = mutableListOf<Pair<String, () -> Unit>>(
            "Remove from home screen" to {
                saveHomeItems(loadHomeItems().filterNot { it.id == item.id })
                rebuildHomeItemLayer()
                Toast.makeText(this, "Removed from home screen", Toast.LENGTH_SHORT).show()
            }
        )
        when (resolved) {
            is DrawerItem.App -> options.add("App info" to { openAppInfo(resolved.entry) })
            is DrawerItem.Folder -> options.add("Edit folder" to { openFolderStudio(resolved.folder.id) })
        }
        // Launcher-level escape hatch, kept last so the item-specific actions stay grouped above
        // it. The popup dismisses before this runs (showStyledMenu), so the drawer simply replaces
        // the home content underneath — same path as the home gestures use.
        options.add("Open app drawer" to { buildDrawerUi() })
        showStyledMenu(anchor, options, preferAbove)
    }

    /**
     * Shows the item's action menu anchored to its NEW snapped position after a drop.
     * finishHomeItemMove rebuilds the layer, so the dragged view is stale and its replacement has no
     * layout yet during the drop frame — resolving it immediately yields (0,0) coordinates and the
     * menu pins to one fixed corner. Wait for the rebuild's layout pass (one-shot pre-draw), then
     * re-resolve the view by stable item id and anchor the popup to that current view.
     */
    private fun showHomeItemMenuAfterLayout(item: HomeItem, resolved: DrawerItem) {
        if (!::homeItemLayer.isInitialized) return
        homeItemLayer.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                homeItemLayer.viewTreeObserver.removeOnPreDrawListener(this)
                val anchor = homeItemLayer.findViewWithTag<View>(item.id)
                val itemExists = loadHomeItems().any { it.id == item.id }
                if (MoveModeGridPolicy.shouldShowPostDropMenu(itemStillExists = itemExists, freshAnchorResolved = anchor != null)) {
                    showHomeItemMenu(item, resolved, anchor!!, preferAbove = true)
                }
                return true
            }
        })
    }

    /**
     * Drag handler for the home item in move mode: the item follows the finger and, on release, snaps
     * to the nearest grid cell. Dropping onto an occupied cell swaps the two items (the occupant takes
     * the dragged item's old cell) — predictable and never lossy. The layout persists immediately.
     */
    private fun homeFloat(v: View) = FloatingItemDrag(v, accentColor()) { dx, dy ->
        val w=homeGridCellPx(); val h=homeGridCellHPx(); val step=homeGridRowStepPx()
        val col=((v.left+dx+w/2f-homeGridLeftPx())/w).toInt().coerceIn(0,homeGridCols()-1)
        val row=HomeGridGeometry.rowForCenterPx(v.top+dy+h/2f,homeGridTopPx(),step,homeGridRows())
        android.graphics.Point(homeGridLeftPx()+col*w-v.left, homeGridTopPx()+row*step-v.top)
    }

    private fun installHomeItemDrag(view: View, item: HomeItem) {
        var drag: FloatingItemDrag? = null
        var x = 0f; var y = 0f
        view.setOnTouchListener { v, event ->
            when(event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x=event.rawX; y=event.rawY; drag=homeFloat(v) }
                MotionEvent.ACTION_MOVE -> drag?.move(event.rawX-x,event.rawY-y,event.rawX)
                MotionEvent.ACTION_UP -> { drag?.move(event.rawX-x,event.rawY-y,event.rawX); drag?.end(true) { pt -> v.translationX=pt.x.toFloat(); v.translationY=pt.y.toFloat(); finishHomeItemMove(v, item) }; drag=null }
                MotionEvent.ACTION_CANCEL -> { drag?.end(false) {}; drag=null; homeMoveItemId = null
                    mainHandler.post { rebuildHomeItemLayer() } }
            }; true
        }
    }

    private fun finishHomeItemMove(view: View, item: HomeItem) {
        val cell = homeGridCellPx()
        val cellH = homeGridCellHPx()
        val rowStep = homeGridRowStepPx()
        val lp = view.layoutParams as FrameLayout.LayoutParams
        val centerX = lp.leftMargin + view.translationX + cell / 2f
        val centerY = lp.topMargin + view.translationY + cellH / 2f
        val newCol = ((centerX - homeGridLeftPx()) / cell).toInt().coerceIn(0, homeGridCols() - 1)
        val newRow = HomeGridGeometry.rowForCenterPx(
            centerY, homeGridTopPx(), rowStep, homeGridRows()
        )
        val items = loadHomeItems().toMutableList()
        val idx = items.indexOfFirst { it.id == item.id }
        if (idx < 0) {
            homeMoveItemId = null
            rebuildHomeItemLayer()
            return
        }
        val moved = items[idx]
        val occupantIdx = items.indexOfFirst { it.id != item.id && it.col == newCol && it.row == newRow }
        if (occupantIdx >= 0) {
            items[occupantIdx] = items[occupantIdx].copy(col = moved.col, row = moved.row)
        }
        items[idx] = moved.copy(col = newCol, row = newRow)
        saveHomeItems(items)
        homeMoveItemId = null
        rebuildHomeItemLayer()
        Toast.makeText(this, "Home layout saved", Toast.LENGTH_SHORT).show()
    }

    // ---- Home screen widgets ----

    // Sentinel appWidgetId for launcher-internal widgets (no system AppWidget behind them).
    // Real ids from AppWidgetHost.allocateAppWidgetId are always positive, so negatives are safe.
    private val FAVBAR_WIDGET_ID = -1000
    private val DISC_CLOCK_WIDGET_ID = -1001
    private val DISC_CLOCK_READOUT_WIDGET_ID = -1004
    private val GAUGE_CLOCK_WIDGET_ID = -1002
    private val SPHERE_CLOCK_WIDGET_ID = -1003
    private val SIMPLE_CLOCK_WIDGET_ID = -1005
    private val SIMPLE_MEDIA_WIDGET_ID = -1006

    private fun demoWidgetId(kind: DemoWidgetKind): Int = -1100 - kind.ordinal
    private fun demoWidgetKind(id: Int): DemoWidgetKind? = DemoWidgetKind.entries.getOrNull(-1100 - id)

    /** Polished, self-owned widgets for the protected showcase — never binds or leaks real providers. */
    private fun demoWidgetView(kind: DemoWidgetKind): View {
        val (eyebrow, title, detail, mark, accent) = when (kind) {
            DemoWidgetKind.AGENDA -> DemoWidgetVisual("T.M. WRATH · TODAY", "Build the beautiful things", "Raven polish  ·  Elysium showcase  ·  Sound Boost", "7", 0xFFB69CFF.toInt())
            DemoWidgetKind.WEATHER -> DemoWidgetVisual("EDEN · CLEAR", "72°", "High 76°  ·  Low 58°", "☀", 0xFF8DDAFF.toInt())
            DemoWidgetKind.NOW_PLAYING -> DemoWidgetVisual("EDENAUDIO · NOW PLAYING", "Neon Afterglow", "The Satellites  ·  2:18 remaining", "♫", 0xFFFF8FBB.toInt())
            DemoWidgetKind.FOCUS -> DemoWidgetVisual("EVOKB · FOCUS", "43 minute streak", "Deep work  ·  Notifications softened", "K", 0xFF83B8FF.toInt())
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(13), dp(16), dp(13))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(
                Color.argb(238, 22, 22, 31), Color.argb(238, Color.red(accent) / 4 + 18, Color.green(accent) / 4 + 18, Color.blue(accent) / 4 + 26)
            )).apply {
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), Color.argb(110, Color.red(accent), Color.green(accent), Color.blue(accent)))
            }
            val header = LinearLayout(this@MainActivity).apply { gravity = Gravity.CENTER_VERTICAL }
            header.addView(TextView(this@MainActivity).apply {
                text = mark
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                textSize = 14f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(accent) }
            }, LinearLayout.LayoutParams(dp(28), dp(28)))
            header.addView(TextView(this@MainActivity).apply {
                text = eyebrow
                setTextColor(accent)
                textSize = 10f
                letterSpacing = 0.10f
                setPadding(dp(9), 0, 0, 0)
                maxLines = 1
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(header, LinearLayout.LayoutParams(-1, -2))
            addView(TextView(this@MainActivity).apply {
                text = title
                setTextColor(C_TEXT)
                textSize = 19f
                typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                maxLines = 1
                setPadding(0, dp(7), 0, dp(2))
            })
            addView(TextView(this@MainActivity).apply {
                text = detail
                setTextColor(C_MUTED)
                textSize = 11f
                maxLines = 2
            })
            setOnClickListener { Toast.makeText(this@MainActivity, "Interactive demo widget · fictional data only", Toast.LENGTH_SHORT).show() }
        }
    }

    private data class DemoWidgetVisual(
        val eyebrow: String,
        val title: String,
        val detail: String,
        val mark: String,
        val accent: Int
    )

    private fun homeWidgetGridMetrics(): HomeWidgetGridMetrics =
        HomeWidgetGridGeometry.calculate(
            availableWidthPx = if (::widgetLayer.isInitialized && widgetLayer.width > 0) {
                widgetLayer.width
            } else {
                resources.displayMetrics.widthPixels
            },
            desiredCellWidthPx = dp(48),
            minimumColumns = 4,
        )

    private fun widgetCellPx(): Int = homeWidgetGridMetrics().cellWidthPx

    private fun widgetCols(): Int = homeWidgetGridMetrics().columns

    private fun widgetRows(): Int = (resources.displayMetrics.heightPixels / widgetCellPx()).coerceAtLeast(4)

    private fun loadPlacedWidgets(storageKey: String = "widgets_placed"): List<PlacedWidget> {
        if (workspaceRepository.isDemoActive()) {
            val source = if (storageKey == "widgets_sidebar_placed") DemoCatalog.current().sidebarWidgets else DemoCatalog.current().homeWidgets
            return source.map { PlacedWidget(it.id, demoWidgetId(it.kind), it.col, it.row, it.spanCols, it.spanRows) }
        }
        val raw = prefs.getString(storageKey, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                PlacedWidget(
                    internalId = o.getString("id"),
                    appWidgetId = o.getInt("appWidgetId"),
                    col = o.getInt("col"),
                    row = o.getInt("row"),
                    spanCols = o.getInt("spanCols"),
                    spanRows = o.getInt("spanRows")
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun savePlacedWidgets(widgets: List<PlacedWidget>, storageKey: String = "widgets_placed") {
        if (workspaceRepository.isDemoActive()) { showDemoLockedFeedback(); return }
        val arr = JSONArray()
        widgets.forEach { w ->
            arr.put(JSONObject().apply {
                put("id", w.internalId)
                put("appWidgetId", w.appWidgetId)
                put("col", w.col)
                put("row", w.row)
                put("spanCols", w.spanCols)
                put("spanRows", w.spanRows)
            })
        }
        prefs.edit().putString(storageKey, arr.toString()).apply()
    }

    /** Proportionally re-scales widget column positions and spans from [oldCols] to [newCols],
     *  so the sidebar immediately reflects a column-count change instead of showing stale
     *  positions sized for the previous grid. Internal widgets (favorites bar) always span
     *  the full new width. */
    private fun resnapPlacedWidgets(storageKey: String, oldCols: Int, newCols: Int) {
        if (oldCols == newCols || oldCols <= 0 || newCols <= 0) return
        val widgets = loadPlacedWidgets(storageKey)
        if (widgets.isEmpty()) return
        val resnapped = widgets.map { w ->
            if (w.appWidgetId == FAVBAR_WIDGET_ID) {
                w.copy(col = 0, spanCols = newCols)
            } else {
                val newCol = ((w.col.toFloat() / oldCols) * newCols).toInt().coerceIn(0, newCols - 1)
                val newSpan = ((w.spanCols.toFloat() / oldCols) * newCols).toInt().coerceIn(1, newCols)
                val clampedCol = newCol.coerceAtMost(newCols - newSpan)
                w.copy(col = clampedCol, spanCols = newSpan)
            }
        }
        savePlacedWidgets(resnapped, storageKey)
    }

    private fun spanForProvider(info: AppWidgetProviderInfo, cols: Int = widgetCols(), rows: Int = widgetRows()): Pair<Int, Int> {
        val cell = widgetCellPx()
        val spanCols = kotlin.math.ceil(info.minWidth.toFloat() / cell).toInt().coerceIn(1, cols)
        val spanRows = kotlin.math.ceil(info.minHeight.toFloat() / cell).toInt().coerceIn(1, rows)
        return spanCols to spanRows
    }

    private fun findFreeCell(spanCols: Int, spanRows: Int, existing: List<PlacedWidget>, cols: Int = widgetCols(), rows: Int = widgetRows()): Pair<Int, Int> {
        val occupied = HashSet<Long>()
        existing.forEach { w ->
            for (c in w.col until w.col + w.spanCols) for (r in w.row until w.row + w.spanRows) occupied.add(c.toLong() * 10000 + r)
        }
        for (r in 0..(rows - spanRows).coerceAtLeast(0)) {
            for (c in 0..(cols - spanCols).coerceAtLeast(0)) {
                var fits = true
                outer@ for (cc in c until c + spanCols) for (rr in r until r + spanRows) {
                    if (occupied.contains(cc.toLong() * 10000 + rr)) { fits = false; break@outer }
                }
                if (fits) return c to r
            }
        }
        return 0 to (existing.maxOfOrNull { it.row + it.spanRows } ?: 0)
    }

    // ---- Widget sidebar (side blade-style widget space) ----

    // The open sidebar overlay (scrim + panel) and its widget grid, alive only while it's on screen.
    private var widgetSidebarPanel: View? = null
    private var sidebarWidgetLayer: FrameLayout? = null
    // Which surface the widget picker/bind/configure flow is adding to: "home" or "sidebar".
    private var widgetPickTarget = "home"

    private fun widgetSidebarEnabled(): Boolean = workspaceRepository.isDemoActive() || prefs.getBoolean("widget_sidebar_enabled", false)

    private fun widgetSidebarSide(): String = prefs.getString("widget_sidebar_side", "left") ?: "left"

    private fun widgetSidebarSideLabel(): String = if (widgetSidebarSide() == "left") "Left edge" else "Right edge"

    private fun widgetSidebarSummary(): String = if (widgetSidebarEnabled()) {
        val count = loadPlacedWidgets("widgets_sidebar_placed").size
        "On · ${widgetSidebarSideLabel().lowercase(Locale.US)} · $count widget${if (count == 1) "" else "s"}"
    } else {
        "Off · a side blade-style space for widgets"
    }

    private fun widgetSidebarPanelWidthPx(): Int = (resources.displayMetrics.widthPixels * 0.88f).toInt()

    /**
     * Number of widget columns in the sidebar panel. Respects the user's explicit preference
     * (widget_sidebar_cols, 2–6), falling back to a panel-width-based default otherwise.
     * The auto value changes with display size so the default stays sensible on fold/unfold.
     */
    private fun sidebarWidgetCols(): Int {
        val auto = ((widgetSidebarPanelWidthPx() - dp(28)) / widgetCellPx()).coerceIn(2, 6)
        return prefs.getInt("widget_sidebar_cols", -1).takeIf { it in 2..6 } ?: auto
    }

    /**
     * Scrollable widget rows inside the sidebar panel. Respects the user's explicit
     * preference (widget_sidebar_rows, 2–30) when set, otherwise uses a two-screen default.
     */
    private fun sidebarWidgetRows(): Int {
        val auto = ((resources.displayMetrics.heightPixels * 2) / widgetCellPx()).coerceIn(2, 30)
        return prefs.getInt("widget_sidebar_rows", -1).takeIf { it in 2..30 } ?: auto
    }

    /** Horizontal widget cell width: sidebar columns evenly fill the panel's usable width
     *  (panel width minus its horizontal padding), like the home grid fills the screen width. */
    private fun sidebarWidgetCellWidthPx(): Int =
        SidebarGridGeometry.cellWidthPx(widgetSidebarPanelWidthPx() - dp(28), sidebarWidgetCols())

    /** Condensed vertical row step — independent of the cell width, so more columns never
     *  inflate row height and the sidebar keeps scrolling vertically. */
    private fun sidebarWidgetRowHeightPx(): Int = SidebarGridGeometry.rowStepPx(widgetCellPx())

    /**
     * Opens the sliding widget sidebar over the home screen: a dim scrim (tap to close) plus a
     * side-docked panel holding its own scrollable widget grid. Widgets inside use the exact same
     * long-press move/resize/remove editing as home screen widgets, just against sidebar storage.
     */
    private fun openWidgetSidebar() {
        if (widgetSidebarPanel != null) return
        if (!::contentFrame.isInitialized || inDrawer || inSettings) return
        exitActiveWidgetEdit?.invoke()
        val side = widgetSidebarSide()

        val scrim = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(110, 0, 0, 0))
            isClickable = true
            setOnClickListener { closeWidgetSidebar() }
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            onPalette { background = roundPanel(surfaceColor(246, 0.05f), 26) }
            setPadding(dp(14), dp(20), dp(14), dp(14))
            isClickable = true // eat taps so they don't fall through to the scrim and close the panel
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = "Widgets"
            onPalette { setTextColor(C_GOLD) }
            textSize = 24f
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(TextView(this).apply {
            text = "+ Add"
            setTextColor(C_TEXT)
            textSize = 14f
            setPadding(dp(12), dp(7), dp(12), dp(7))
            onPalette { background = roundPanel(C_PANEL_SOFT, 14) }
            setOnClickListener {
                closeWidgetSidebar()
                buildWidgetPickerUi("sidebar")
            }
        }, LinearLayout.LayoutParams(-2, -2).apply { setMargins(0, 0, dp(8), 0) })
        header.addView(TextView(this).apply {
            text = "Done"
            setTextColor(C_TEXT)
            textSize = 14f
            setPadding(dp(12), dp(7), dp(12), dp(7))
            onPalette { background = roundPanel(C_PANEL_SOFT, 14) }
            setOnClickListener { closeWidgetSidebar() }
        }, LinearLayout.LayoutParams(-2, -2))
        panel.addView(header, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(10)) })

        // Hold-dragging the header across the screen switches the anchored edge. The panel remains
        // top-anchored and full-height so its slide-out section always matches Sideblade's height.
        run {
            var downRawX = 0f
            var downRawY = 0f
            var dragging = false
            var armed = false
            var currentSide = side
            val armDrag = Runnable {
                dragging = true
                armed = false
                panel.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                Toast.makeText(this, "Drag the sidebar across to switch edges", Toast.LENGTH_SHORT).show()
            }
            header.setOnTouchListener { _, event ->
                val lp = panel.layoutParams as FrameLayout.LayoutParams
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = event.rawX
                        downRawY = event.rawY
                        dragging = false
                        armed = true
                        mainHandler.postDelayed(armDrag, 420)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val moved = kotlin.math.abs(event.rawY - downRawY) > dp(8) || kotlin.math.abs(event.rawX - downRawX) > dp(8)
                        if (moved && !dragging && armed) {
                            mainHandler.removeCallbacks(armDrag)
                            armed = false
                        }
                        if (dragging) {
                            val screenWidth = resources.displayMetrics.widthPixels
                            val newSide = when {
                                event.rawX < screenWidth * 0.35f -> "left"
                                event.rawX > screenWidth * 0.65f -> "right"
                                else -> currentSide
                            }
                            if (newSide != currentSide) {
                                currentSide = newSide
                                lp.gravity = (if (currentSide == "left") Gravity.START else Gravity.END) or Gravity.TOP
                            }
                            panel.layoutParams = lp
                        }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        mainHandler.removeCallbacks(armDrag)
                        armed = false
                        if (dragging) {
                            dragging = false
                            prefs.edit()
                                .putString("widget_sidebar_side", currentSide)
                                .apply()
                            if (event.actionMasked == MotionEvent.ACTION_UP) {
                                Toast.makeText(this, "Sidebar edge saved", Toast.LENGTH_SHORT).show()
                            }
                        }
                        true
                    }
                    else -> true
                }
            }
        }

        if (loadPlacedWidgets("widgets_sidebar_placed").isEmpty()) {
            panel.addView(TextView(this).apply {
                text = "No widgets here yet · tap + Add to place one"
                setTextColor(C_MUTED)
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(14), dp(10), dp(14))
            }, LinearLayout.LayoutParams(-1, -2))
        }

        val layerView = FrameLayout(this).apply {
            background = GridDrawable(
                ::sidebarWidgetCols, ::sidebarWidgetRows, ::sidebarWidgetCellWidthPx, ::sidebarWidgetRowHeightPx,
                visible = { MoveModeGridPolicy.sidebarGridVisible(activeWidgetEditId) }
            )
            setOnClickListener { exitActiveWidgetEdit?.invoke() }
            isClickable = false
        }
        sidebarWidgetLayer = layerView
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(layerView, ViewGroup.LayoutParams(-1, SidebarGridGeometry.contentHeightPx(sidebarWidgetRows(), sidebarWidgetRowHeightPx())))
        }
        panel.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        rebuildWidgetSurface(layerView, "widgets_sidebar_placed", ::sidebarWidgetCols, ::sidebarWidgetRows, ::sidebarWidgetCellWidthPx, ::sidebarWidgetRowHeightPx)

        val panelLayoutParams = FrameLayout.LayoutParams(
            widgetSidebarPanelWidthPx(),
            FrameLayout.LayoutParams.MATCH_PARENT,
            (if (side == "left") Gravity.START else Gravity.END) or Gravity.TOP
        )
        scrim.addView(panel, panelLayoutParams)
        // Sideblade is the canonical rail. Its TYPE_APPLICATION_OVERLAY window is constrained to the
        // display's safe top/bottom bounds, while this Activity overlay is edge-to-edge. Mirror those
        // exact root-window bounds here. Apply them immediately from the already attached Activity
        // root (the previous scrim-only listener never received a fresh dispatch), then keep a listener
        // for fold/navigation-mode changes.
        fun matchCanonicalSidebladeBounds(insets: WindowInsetsCompat) {
            val safe = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val lp = panel.layoutParams as FrameLayout.LayoutParams
            if (lp.topMargin != safe.top || lp.bottomMargin != safe.bottom) {
                lp.topMargin = safe.top
                lp.bottomMargin = safe.bottom
                panel.layoutParams = lp
            }
        }
        contentFrame.addView(scrim, FrameLayout.LayoutParams(-1, -1))
        ViewCompat.getRootWindowInsets(contentFrame)?.let(::matchCanonicalSidebladeBounds)
        ViewCompat.setOnApplyWindowInsetsListener(scrim) { _, insets ->
            matchCanonicalSidebladeBounds(insets)
            insets
        }
        installLiveGlobalTypeface(scrim)
        ViewCompat.requestApplyInsets(scrim)
        widgetSidebarPanel = scrim
        scrim.alpha = 0f
        panel.translationX = if (side == "left") {
            -widgetSidebarPanelWidthPx().toFloat()
        } else {
            widgetSidebarPanelWidthPx().toFloat()
        }
        scrim.animate().alpha(1f).setDuration(220L).start()
        panel.animate().translationX(0f).setDuration(260L).start()
    }

    private fun closeWidgetSidebar() {
        exitActiveWidgetEdit?.invoke()
        val scrim = widgetSidebarPanel ?: return
        val panel = (scrim as? ViewGroup)?.getChildAt(0)
        widgetSidebarPanel = null // block duplicate close requests while the panel is settling
        val distance = widgetSidebarPanelWidthPx().toFloat() *
            if (widgetSidebarSide() == "left") -1f else 1f
        scrim.animate().cancel()
        panel?.animate()?.cancel()
        scrim.animate().alpha(0f).setDuration(200L).start()
        panel?.animate()
            ?.translationX(distance)
            ?.setDuration(230L)
            ?.withEndAction {
                (scrim.parent as? ViewGroup)?.removeView(scrim)
                sidebarWidgetLayer = null
            }
            ?.start()
            ?: run {
                (scrim.parent as? ViewGroup)?.removeView(scrim)
                sidebarWidgetLayer = null
            }
    }

    /**
     * Subtle line-grid background for widget/icon surfaces. Draws only while [visible] says the
     * surface is in move/edit mode — hosts must invalidate when that state flips. [offsetXPx] and
     * [offsetYPx] shift the grid origin for layers whose grid doesn't start at the layer's top-left.
     */
    private class GridDrawable(
        private val cols: () -> Int,
        private val rows: () -> Int,
        private val cellPx: () -> Int,
        private val cellHeightPx: () -> Int = cellPx,
        private val gridColor: Int = Color.argb(18, 255, 255, 255),
        private val visible: () -> Boolean = { true },
        private val offsetXPx: () -> Int = { 0 },
        private val offsetYPx: () -> Int = { 0 }
    ) : Drawable() {
        private val paint = Paint().apply {
            color = gridColor
            strokeWidth = 1f
            style = Paint.Style.STROKE
            isAntiAlias = true
        }

        override fun draw(canvas: Canvas) {
            if (!visible()) return
            val cell = cellPx().toFloat()
            val cellH = cellHeightPx().toFloat()
            val c = cols()
            val r = rows()
            val w = bounds.width().toFloat()
            val h = bounds.height().toFloat()
            val ox = offsetXPx().toFloat()
            val oy = offsetYPx().toFloat()
            for (i in 0..c) {
                val x = ox + i * cell
                if (x <= w) canvas.drawLine(x, 0f, x, h, paint)
            }
            for (i in 0..r) {
                val y = oy + i * cellH
                if (y <= h) canvas.drawLine(0f, y, w, y, paint)
            }
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private fun buildWidgetSidebarSettingsUi() {
        buildSettingsPage("Widget sidebar", onBack = { buildHomeScreenSettingsUi() }) { list ->
            // --- Live preview at top ---
            val previewWrapper = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(-1, dp(130)).apply { setMargins(0, 0, 0, dp(6)) }
                onPalette { background = roundPanel(C_PANEL_SOFT, 18) }
                setPadding(dp(8), dp(8), dp(8), dp(8))
            }
            fun rebuildSidebarWidgets() {
                sidebarWidgetLayer?.let {
                    rebuildWidgetSurface(it, "widgets_sidebar_placed", ::sidebarWidgetCols, ::sidebarWidgetRows, ::sidebarWidgetCellWidthPx, ::sidebarWidgetRowHeightPx)
                }
            }
            fun updatePreview() {
                previewWrapper.removeAllViews()
                previewWrapper.addView(gridPreview(sidebarWidgetCols(), sidebarWidgetRows().coerceAtMost(10)))
            }
            list.addView(previewWrapper)
            updatePreview()

            addSettingsSection(list, "Panel")
            list.addView(settingsRow("Widget sidebar", widgetSidebarSummary()) {
                if (!widgetSidebarEnabled()) {
                    maybeWarnSimpleModeFeature {
                        prefs.edit().putBoolean("widget_sidebar_enabled", true).apply()
                        buildWidgetSidebarSettingsUi()
                    }
                } else {
                    prefs.edit().putBoolean("widget_sidebar_enabled", false).apply()
                    buildWidgetSidebarSettingsUi()
                }
            })
            list.addView(settingsRow("Edge", "${widgetSidebarSideLabel()} · tap to switch sides") {
                prefs.edit().putString("widget_sidebar_side", if (widgetSidebarSide() == "left") "right" else "left").apply()
                buildWidgetSidebarSettingsUi()
            })
            if (widgetSidebarEnabled()) {
                addSettingsSection(list, "Grid")
                val oldSidebarCols = sidebarWidgetCols()
                addNumberSetting(
                    list,
                    title = "Columns",
                    subtitle = "Widget cells across the sidebar panel",
                    key = "widget_sidebar_cols",
                    defaultValue = oldSidebarCols,
                    min = 2,
                    max = 6,
                    step = 1,
                    suffix = " columns",
                    onChange = { updatePreview() },
                    onCommit = { newCols ->
                        if (newCols != oldSidebarCols) {
                            resnapPlacedWidgets("widgets_sidebar_placed", oldSidebarCols, newCols)
                        }
                        rebuildSidebarWidgets()
                    }
                )
                addNumberSetting(
                    list,
                    title = "Rows",
                    subtitle = "Scrollable widget rows inside the panel",
                    key = "widget_sidebar_rows",
                    defaultValue = sidebarWidgetRows(),
                    min = 2,
                    max = 30,
                    step = 1,
                    suffix = " rows",
                    onChange = { updatePreview() },
                    onCommit = { rebuildSidebarWidgets() }
                )
                addSettingsSection(list, "Widgets")
                list.addView(settingsRow("Add widget", "Pick a widget to place in the sidebar") {
                    buildWidgetPickerUi("sidebar")
                })
            }
            addSettingsSection(list, "About")
            list.addView(TextView(this).apply {
                text = "A side blade-style space for widgets, off the main home screen. Open it from the ▦ handle on the ${widgetSidebarSideLabel().lowercase(Locale.US)} of the home screen, and long-press a widget inside to move, resize, or remove it. Turning the sidebar off keeps its widgets saved for next time."
                setTextColor(C_MUTED)
                textSize = 13f
                setPadding(dp(10), dp(2), dp(10), dp(10))
            }, LinearLayout.LayoutParams(-1, -2))
        }
    }

    /** Custom widget picker: every installed widget provider, grouped by app. */
    private fun buildWidgetPickerUi(target: String = "home") {
        widgetPickTarget = target
        if (target == "sidebar") {
            buildSettingsPage("Add widget", onBack = {
                buildHomeUi()
                openWidgetSidebar()
            }) { populateWidgetPickerList(it) }
            return
        }

        // Keep Home mounted below the picker so Android can preserve one continuous pointer/drag
        // stream from the picker row to the destination widget grid.
        buildHomeUi()
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(20))
        }
        populateWidgetPickerList(list)
        val scroll = ScrollView(this).apply {
            addView(list, ViewGroup.LayoutParams(-1, -2))
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(34), dp(18), dp(18))
            onPalette { setBackgroundColor(surfaceColor(235, 0.05f)) }
            val header = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(this@MainActivity).apply {
                    text = "Add widget"
                    onPalette { setTextColor(C_GOLD) }
                    textSize = 30f
                }, LinearLayout.LayoutParams(0, dp(54), 1f))
                addView(Button(this@MainActivity).apply {
                    text = "Back"
                    contentDescription = "Back"
                    styleButton(primary = false)
                    setOnClickListener { buildHomeUi() }
                }, LinearLayout.LayoutParams(dp(112), dp(46)))
            }
            addView(header, LinearLayout.LayoutParams(-1, -2))
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        contentFrame.addView(panel, FrameLayout.LayoutParams(-1, -1))
        installLiveGlobalTypeface(panel)
    }

    private fun populateWidgetPickerList(list: LinearLayout) {
        addSettingsSection(list, "Elysium Home")
        list.addView(simpleClockPickerRow(), LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(6)) })
        list.addView(simpleMediaPickerRow(), LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(6)) })
        list.addView(sphereClockPickerRow(), LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(6)) })
        list.addView(gaugeClockPickerRow(), LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(6)) })
        list.addView(discClockPickerRow(), LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(6)) })
        list.addView(discClockReadoutPickerRow(), LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(6)) })
        list.addView(favoritesBarPickerRow(), LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(6)) })
        val providers = appWidgetManager.installedProviders.sortedWith(
            compareBy(String.CASE_INSENSITIVE_ORDER) { it.loadLabel(packageManager) }
        )
        if (providers.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "No widgets found on this device"
                setTextColor(C_MUTED)
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(18), dp(10), dp(18))
            }, LinearLayout.LayoutParams(-1, -2))
        } else {
            var lastPackage = ""
            providers.forEach { info ->
                if (info.provider.packageName != lastPackage) {
                    lastPackage = info.provider.packageName
                    addSettingsSection(list, appLabelForPackage(lastPackage))
                }
                list.addView(widgetPickerRow(info), LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(6)) })
            }
        }
    }

    /** Simple mode's wallpaper-first digital clock, available as a native Normal-mode widget. */
    private fun simpleClockWidgetView(preview: Boolean = false): View {
        if (preview) {
            return TextView(this).apply {
                text = SimpleClockPreviewPolicy.timeLabel
                setTextColor(C_TEXT)
                typeface = globalTypeface()
                textSize = SimpleClockPreviewPolicy.textSp
                gravity = Gravity.CENTER
                includeFontPadding = false
                maxLines = 1
                setShadowLayer(2.2f, 0f, 1.5f, Color.BLACK)
            }
        }
        val size = simpleClockSize()
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(4), dp(8), dp(4))
            addView(TextClock(this@MainActivity).apply {
                format12Hour = "h:mm a"
                format24Hour = "HH:mm"
                setTextColor(C_TEXT)
                typeface = globalTypeface()
                textSize = size.timeSp
                maxLines = 1
                TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                    this,
                    size.minTimeSp.toInt(),
                    size.timeSp.toInt(),
                    SimpleClockSizePolicy.AUTOSIZE_STEP_GRANULARITY_SP,
                    TypedValue.COMPLEX_UNIT_SP
                )
                gravity = Gravity.CENTER
                setShadowLayer(2.2f, 0f, 1.5f, Color.BLACK)
                includeFontPadding = false
            }, LinearLayout.LayoutParams(-1, -2))
            addView(TextClock(this@MainActivity).apply {
                format12Hour = "EEEE, MMMM d"
                format24Hour = "EEEE, MMMM d"
                setTextColor(C_TEXT)
                typeface = globalTypeface()
                textSize = size.dateSp
                gravity = Gravity.CENTER
                setShadowLayer(2.2f, 0f, 1.5f, Color.BLACK)
                includeFontPadding = false
                setPadding(0, dp(2), 0, 0)
            }, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun simpleClockPickerRow(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(8), dp(10), dp(8))
        onPalette { background = roundPanel(C_PANEL_SOFT, 16) }
        addView(simpleClockWidgetView(preview = true),
            LinearLayout.LayoutParams(dp(126), dp(84)).apply { setMargins(0, 0, dp(12), 0) })
        val textBox = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        textBox.addView(TextView(this@MainActivity).apply {
            text = "Simple clock"
            setTextColor(C_TEXT)
            textSize = 15f
            maxLines = 1
        })
        textBox.addView(TextView(this@MainActivity).apply {
            text = "Simple mode time and date · follows your selected clock size · 7×3 cells"
            setTextColor(C_MUTED)
            textSize = 12f
        })
        addView(textBox, LinearLayout.LayoutParams(0, -2, 1f))
        setOnLongClickListener {
            if (widgetPickTarget == "sidebar") {
                placeSimpleClockWidget(); true
            } else {
                beginPickerWidgetDrag(this, WidgetPickerDragPayload.Internal(
                    SIMPLE_CLOCK_WIDGET_ID, 7.coerceAtMost(widgetCols()), 3.coerceAtMost(widgetRows()), "Simple clock"
                ))
            }
        }
    }

    private fun placeSimpleClockWidget() {
        val sidebar = widgetPickTarget == "sidebar"
        val storageKey = if (sidebar) "widgets_sidebar_placed" else "widgets_placed"
        val cols = if (sidebar) sidebarWidgetCols() else widgetCols()
        val rows = if (sidebar) sidebarWidgetRows() else widgetRows()
        val existing = loadPlacedWidgets(storageKey)
        val spanCols = 7.coerceAtMost(cols)
        val spanRows = 3.coerceAtMost(rows)
        val (col, row) = findFreeCell(spanCols, spanRows, existing, cols, rows)
        val placed = PlacedWidget(UUID.randomUUID().toString(), SIMPLE_CLOCK_WIDGET_ID, col, row, spanCols, spanRows)
        pendingWidgetEditId = placed.internalId
        savePlacedWidgets(existing + placed, storageKey)
        Toast.makeText(this, "Added Simple clock${if (sidebar) " to the widget sidebar" else ""}", Toast.LENGTH_SHORT).show()
        buildHomeUi()
        if (sidebar) openWidgetSidebar()
    }

    /** Simple mode's live media controls, available as a native Normal-mode widget. */
    private fun simpleMediaPickerRow(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(8), dp(10), dp(8))
        onPalette { background = roundPanel(C_PANEL_SOFT, 16) }
        addView(buildSimpleMediaPage(preview = true),
            LinearLayout.LayoutParams(dp(126), dp(84)).apply { setMargins(0, 0, dp(12), 0) })
        val textBox = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        textBox.addView(TextView(this@MainActivity).apply {
            text = "Media player"
            setTextColor(C_TEXT)
            textSize = 15f
            maxLines = 1
        })
        textBox.addView(TextView(this@MainActivity).apply {
            text = "Simple mode's live media controls · 7×4 cells"
            setTextColor(C_MUTED)
            textSize = 12f
        })
        addView(textBox, LinearLayout.LayoutParams(0, -2, 1f))
        setOnLongClickListener {
            if (widgetPickTarget == "sidebar") {
                placeSimpleMediaWidget(); true
            } else {
                beginPickerWidgetDrag(this, WidgetPickerDragPayload.Internal(
                    SIMPLE_MEDIA_WIDGET_ID, 7.coerceAtMost(widgetCols()), 4.coerceAtMost(widgetRows()), "Media player"
                ))
            }
        }
    }

    private fun placeSimpleMediaWidget() {
        val sidebar = widgetPickTarget == "sidebar"
        val storageKey = if (sidebar) "widgets_sidebar_placed" else "widgets_placed"
        val cols = if (sidebar) sidebarWidgetCols() else widgetCols()
        val rows = if (sidebar) sidebarWidgetRows() else widgetRows()
        val existing = loadPlacedWidgets(storageKey)
        if (existing.any { it.appWidgetId == SIMPLE_MEDIA_WIDGET_ID }) {
            Toast.makeText(this, "Media player is already ${if (sidebar) "in the widget sidebar" else "on the home screen"}", Toast.LENGTH_SHORT).show()
            return
        }
        val spanCols = 7.coerceAtMost(cols)
        val spanRows = 4.coerceAtMost(rows)
        val (col, row) = findFreeCell(spanCols, spanRows, existing, cols, rows)
        val placed = PlacedWidget(UUID.randomUUID().toString(), SIMPLE_MEDIA_WIDGET_ID, col, row, spanCols, spanRows)
        pendingWidgetEditId = placed.internalId
        savePlacedWidgets(existing + placed, storageKey)
        Toast.makeText(this, "Added Media player${if (sidebar) " to the widget sidebar" else ""}", Toast.LENGTH_SHORT).show()
        buildHomeUi()
        if (sidebar) openWidgetSidebar()
    }

    /** Picker row for Elysium's native mechanical disc clock. */
    private fun discClockPickerRow(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(8), dp(10), dp(8))
        onPalette { background = roundPanel(C_PANEL_SOFT, 16) }
        addView(ElysiumDiscClockView(this@MainActivity).apply { setPreviewTime(10, 9, 36) },
            LinearLayout.LayoutParams(dp(84), dp(84)).apply { setMargins(0, 0, dp(12), 0) })
        val textBox = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        textBox.addView(TextView(this@MainActivity).apply {
            text = "Elysium disc clock"
            setTextColor(C_TEXT)
            textSize = 15f
            maxLines = 1
        })
        textBox.addView(TextView(this@MainActivity).apply {
            text = "Three independently rotating mechanical tracks · 7×7 cells"
            setTextColor(C_MUTED)
            textSize = 12f
        })
        addView(textBox, LinearLayout.LayoutParams(0, -2, 1f))
        setOnLongClickListener {
            if (widgetPickTarget == "sidebar") {
                placeDiscClockWidget(); true
            } else {
                beginPickerWidgetDrag(this, WidgetPickerDragPayload.Internal(
                    DISC_CLOCK_WIDGET_ID, 7.coerceAtMost(widgetCols()), 7.coerceAtMost(widgetRows()), "Elysium disc clock"
                ))
            }
        }
    }

    private fun placeDiscClockWidget() {
        val sidebar = widgetPickTarget == "sidebar"
        val storageKey = if (sidebar) "widgets_sidebar_placed" else "widgets_placed"
        val cols = if (sidebar) sidebarWidgetCols() else widgetCols()
        val rows = if (sidebar) sidebarWidgetRows() else widgetRows()
        val existing = loadPlacedWidgets(storageKey)
        val spanCols = 7.coerceAtMost(cols)
        val spanRows = 7.coerceAtMost(rows)
        val (col, row) = findFreeCell(spanCols, spanRows, existing, cols, rows)
        val placed = PlacedWidget(UUID.randomUUID().toString(), DISC_CLOCK_WIDGET_ID, col, row, spanCols, spanRows)
        pendingWidgetEditId = placed.internalId
        savePlacedWidgets(existing + placed, storageKey)
        Toast.makeText(this, "Added Elysium disc clock${if (sidebar) " to the widget sidebar" else ""}", Toast.LENGTH_SHORT).show()
        buildHomeUi()
        if (sidebar) openWidgetSidebar()
    }

    /** Picker row for the disc clock variant with the stacked digital readout. */
    private fun discClockReadoutPickerRow(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(8), dp(10), dp(8))
        onPalette { background = roundPanel(C_PANEL_SOFT, 16) }
        addView(ElysiumDiscClockView(this@MainActivity, showReadout = true).apply { setPreviewTime(10, 9, 36) },
            LinearLayout.LayoutParams(dp(84), dp(84)).apply { setMargins(0, 0, dp(12), 0) })
        val textBox = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        textBox.addView(TextView(this@MainActivity).apply {
            text = "Elysium disc clock · readout"
            setTextColor(C_TEXT)
            textSize = 15f
            maxLines = 1
        })
        textBox.addView(TextView(this@MainActivity).apply {
            text = "Disc clock with stacked HRS/MINS/SECS digital window · 7×7 cells"
            setTextColor(C_MUTED)
            textSize = 12f
        })
        addView(textBox, LinearLayout.LayoutParams(0, -2, 1f))
        setOnLongClickListener {
            if (widgetPickTarget == "sidebar") {
                placeDiscClockReadoutWidget(); true
            } else {
                beginPickerWidgetDrag(this, WidgetPickerDragPayload.Internal(
                    DISC_CLOCK_READOUT_WIDGET_ID, 7.coerceAtMost(widgetCols()), 7.coerceAtMost(widgetRows()), "Elysium disc clock · readout"
                ))
            }
        }
    }

    private fun placeDiscClockReadoutWidget() {
        val sidebar = widgetPickTarget == "sidebar"
        val storageKey = if (sidebar) "widgets_sidebar_placed" else "widgets_placed"
        val cols = if (sidebar) sidebarWidgetCols() else widgetCols()
        val rows = if (sidebar) sidebarWidgetRows() else widgetRows()
        val existing = loadPlacedWidgets(storageKey)
        val spanCols = 7.coerceAtMost(cols)
        val spanRows = 7.coerceAtMost(rows)
        val (col, row) = findFreeCell(spanCols, spanRows, existing, cols, rows)
        val placed = PlacedWidget(UUID.randomUUID().toString(), DISC_CLOCK_READOUT_WIDGET_ID, col, row, spanCols, spanRows)
        pendingWidgetEditId = placed.internalId
        savePlacedWidgets(existing + placed, storageKey)
        Toast.makeText(this, "Added Elysium disc clock (readout)${if (sidebar) " to the widget sidebar" else ""}", Toast.LENGTH_SHORT).show()
        buildHomeUi()
        if (sidebar) openWidgetSidebar()
    }

    /** Picker row for Elysium's kinetic illuminated-sphere clock. */
    private fun sphereClockPickerRow(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(8), dp(10), dp(8))
        onPalette { background = roundPanel(C_PANEL_SOFT, 16) }
        addView(ElysiumSphereClockView(this@MainActivity).apply { setPreviewTime(10, 9, 36) },
            LinearLayout.LayoutParams(dp(126), dp(106)).apply { setMargins(0, 0, dp(12), 0) })
        val textBox = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        textBox.addView(TextView(this@MainActivity).apply {
            text = "Kinetic sphere clock"
            setTextColor(C_TEXT)
            textSize = 15f
            maxLines = 1
        })
        textBox.addView(TextView(this@MainActivity).apply {
            text = "12-hour flip dial · 60-minute and cumulative second tracks · 7×7 cells"
            setTextColor(C_MUTED)
            textSize = 12f
        })
        addView(textBox, LinearLayout.LayoutParams(0, -2, 1f))
        setOnLongClickListener {
            if (widgetPickTarget == "sidebar") {
                placeSphereClockWidget(); true
            } else {
                beginPickerWidgetDrag(this, WidgetPickerDragPayload.Internal(
                    SPHERE_CLOCK_WIDGET_ID, 7.coerceAtMost(widgetCols()), 7.coerceAtMost(widgetRows()), "Kinetic sphere clock"
                ))
            }
        }
    }

    private fun placeSphereClockWidget() {
        val sidebar = widgetPickTarget == "sidebar"
        val storageKey = if (sidebar) "widgets_sidebar_placed" else "widgets_placed"
        val cols = if (sidebar) sidebarWidgetCols() else widgetCols()
        val rows = if (sidebar) sidebarWidgetRows() else widgetRows()
        val existing = loadPlacedWidgets(storageKey)
        val spanCols = 7.coerceAtMost(cols)
        val spanRows = 7.coerceAtMost(rows)
        val (col, row) = findFreeCell(spanCols, spanRows, existing, cols, rows)
        val placed = PlacedWidget(UUID.randomUUID().toString(), SPHERE_CLOCK_WIDGET_ID, col, row, spanCols, spanRows)
        pendingWidgetEditId = placed.internalId
        savePlacedWidgets(existing + placed, storageKey)
        Toast.makeText(this, "Added kinetic sphere clock${if (sidebar) " to the widget sidebar" else ""}", Toast.LENGTH_SHORT).show()
        buildHomeUi()
        if (sidebar) openWidgetSidebar()
    }

    /** Picker row for Elysium's clean three-column temporal gauge clock. */
    private fun gaugeClockPickerRow(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(8), dp(10), dp(8))
        onPalette { background = roundPanel(C_PANEL_SOFT, 16) }
        addView(ElysiumGaugeClockView(this@MainActivity).apply { setPreviewTime(10, 9, 36) },
            LinearLayout.LayoutParams(dp(126), dp(84)).apply { setMargins(0, 0, dp(12), 0) })
        val textBox = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        textBox.addView(TextView(this@MainActivity).apply {
            text = "Temporal gauge clock"
            setTextColor(C_TEXT)
            textSize = 15f
            maxLines = 1
        })
        textBox.addView(TextView(this@MainActivity).apply {
            text = "Live hour, minute, and second gauges · 7×5 cells"
            setTextColor(C_MUTED)
            textSize = 12f
        })
        addView(textBox, LinearLayout.LayoutParams(0, -2, 1f))
        setOnLongClickListener {
            if (widgetPickTarget == "sidebar") {
                placeGaugeClockWidget(); true
            } else {
                beginPickerWidgetDrag(this, WidgetPickerDragPayload.Internal(
                    GAUGE_CLOCK_WIDGET_ID, 7.coerceAtMost(widgetCols()), 5.coerceAtMost(widgetRows()), "Temporal gauge clock"
                ))
            }
        }
    }

    private fun placeGaugeClockWidget() {
        val sidebar = widgetPickTarget == "sidebar"
        val storageKey = if (sidebar) "widgets_sidebar_placed" else "widgets_placed"
        val cols = if (sidebar) sidebarWidgetCols() else widgetCols()
        val rows = if (sidebar) sidebarWidgetRows() else widgetRows()
        val existing = loadPlacedWidgets(storageKey)
        val spanCols = 7.coerceAtMost(cols)
        val spanRows = 5.coerceAtMost(rows)
        val (col, row) = findFreeCell(spanCols, spanRows, existing, cols, rows)
        val placed = PlacedWidget(UUID.randomUUID().toString(), GAUGE_CLOCK_WIDGET_ID, col, row, spanCols, spanRows)
        pendingWidgetEditId = placed.internalId
        savePlacedWidgets(existing + placed, storageKey)
        Toast.makeText(this, "Added temporal gauge clock${if (sidebar) " to the widget sidebar" else ""}", Toast.LENGTH_SHORT).show()
        buildHomeUi()
        if (sidebar) openWidgetSidebar()
    }

    /** Picker row for the internal favorites-bar widget, styled like the system-widget rows. */
    private fun favoritesBarPickerRow(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(8), dp(10), dp(8))
        onPalette { background = roundPanel(C_PANEL_SOFT, 16) }
        addView(TextView(this@MainActivity).apply {
            text = "★"
            textSize = 30f
            gravity = Gravity.CENTER
            onPalette { setTextColor(C_GOLD) }
            onPalette { background = roundPanel(surfaceColor(140, 0.05f), 12) }
        }, LinearLayout.LayoutParams(dp(84), dp(84)).apply { setMargins(0, 0, dp(12), 0) })
        val textBox = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        textBox.addView(TextView(this@MainActivity).apply {
            text = "Favorites bar"
            setTextColor(C_TEXT)
            textSize = 15f
            maxLines = 1
        })
        textBox.addView(TextView(this@MainActivity).apply {
            text = "Your favorites-bar apps · tap to launch, long-press an app to reorder"
            setTextColor(C_MUTED)
            textSize = 12f
        })
        addView(textBox, LinearLayout.LayoutParams(0, -2, 1f))
        setOnLongClickListener {
            if (widgetPickTarget == "sidebar") {
                placeFavoritesBarWidget(); true
            } else {
                beginPickerWidgetDrag(this, WidgetPickerDragPayload.Internal(
                    FAVBAR_WIDGET_ID, widgetCols(), 2.coerceAtMost(widgetRows()), "Favorites bar"
                ))
            }
        }
    }

    private fun placeFavoritesBarWidget() {
        val sidebar = widgetPickTarget == "sidebar"
        val storageKey = if (sidebar) "widgets_sidebar_placed" else "widgets_placed"
        val cols = if (sidebar) sidebarWidgetCols() else widgetCols()
        val rows = if (sidebar) sidebarWidgetRows() else widgetRows()
        val existing = loadPlacedWidgets(storageKey)
        if (existing.any { it.appWidgetId == FAVBAR_WIDGET_ID }) {
            Toast.makeText(this, "Favorites bar is already ${if (sidebar) "in the widget sidebar" else "on the home screen"}", Toast.LENGTH_SHORT).show()
            return
        }
        // Full width × 2 cells (~96dp): icon + label height, matching the drawer bar's proportions.
        val spanCols = cols
        val spanRows = 2
        val (col, row) = findFreeCell(spanCols, spanRows, existing, cols, rows)
        val placed = PlacedWidget(UUID.randomUUID().toString(), FAVBAR_WIDGET_ID, col, row, spanCols, spanRows)
        pendingWidgetEditId = placed.internalId
        savePlacedWidgets(existing + placed, storageKey)
        Toast.makeText(this, "Added Favorites bar${if (sidebar) " to the widget sidebar" else ""}", Toast.LENGTH_SHORT).show()
        buildHomeUi()
        if (sidebar) openWidgetSidebar()
    }

    private fun appLabelForPackage(packageName: String): String = runCatching {
        packageManager.getApplicationInfo(packageName, 0).loadLabel(packageManager).toString()
    }.getOrDefault(packageName)

    /** A widget's actual preview image (or its app icon, if it has none) next to its label and cell size. */
    private fun widgetPickerRow(info: AppWidgetProviderInfo): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(8), dp(10), dp(8))
        onPalette { background = roundPanel(C_PANEL_SOFT, 16) }
        val (spanCols, spanRows) = spanForProvider(info)
        val preview = ImageView(this@MainActivity).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageDrawable(widgetPreviewDrawable(info))
            onPalette { background = roundPanel(surfaceColor(140, 0.05f), 12) }
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        val textBox = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        textBox.addView(TextView(this@MainActivity).apply {
            text = info.loadLabel(packageManager)
            setTextColor(C_TEXT)
            textSize = 15f
            maxLines = 1
        })
        textBox.addView(TextView(this@MainActivity).apply {
            text = "${spanCols}×${spanRows} cells"
            setTextColor(C_MUTED)
            textSize = 12f
        })
        addView(preview, LinearLayout.LayoutParams(dp(84), dp(84)).apply { setMargins(0, 0, dp(12), 0) })
        addView(textBox, LinearLayout.LayoutParams(0, -2, 1f))
        setOnLongClickListener {
            if (widgetPickTarget == "sidebar") {
                startAddWidgetFlow(info); true
            } else {
                beginPickerWidgetDrag(this, WidgetPickerDragPayload.System(info, spanCols, spanRows))
            }
        }
    }

    private fun beginPickerWidgetDrag(source: View, payload: WidgetPickerDragPayload): Boolean {
        val overlay = generateSequence(source.parent) { (it as? View)?.parent }
            .filterIsInstance<View>()
            .firstOrNull { it.parent === contentFrame }
        val preview = createPickerDragPreview(payload)
        val width = payload.spanColumns * widgetCellPx()
        val height = payload.spanRows * widgetCellPx()
        val started = source.startDragAndDrop(
            ClipData.newPlainText("elysium-widget", "widget"),
            WidgetSizedDragShadowBuilder(preview, width, height),
            payload,
            0
        )
        if (started) {
            // ACTION_DRAG_STARTED is dispatched synchronously to the already-mounted Home grid.
            // Remove the picker only after that registration, preserving the held pointer stream.
            source.post { overlay?.let(contentFrame::removeView) }
        }
        return started
    }

    private fun createPickerDragPreview(payload: WidgetPickerDragPayload): View = when (payload) {
        is WidgetPickerDragPayload.Internal -> when (payload.widgetType) {
            FAVBAR_WIDGET_ID -> favoritesBarWidgetView()
            SIMPLE_CLOCK_WIDGET_ID -> simpleClockWidgetView()
            SIMPLE_MEDIA_WIDGET_ID -> buildSimpleMediaPage(preview = true)
            DISC_CLOCK_WIDGET_ID -> ElysiumDiscClockView(this)
            DISC_CLOCK_READOUT_WIDGET_ID -> ElysiumDiscClockView(this, showReadout = true)
            GAUGE_CLOCK_WIDGET_ID -> ElysiumGaugeClockView(this)
            SPHERE_CLOCK_WIDGET_ID -> ElysiumSphereClockView(this)
            else -> View(this)
        }
        is WidgetPickerDragPayload.System -> ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageDrawable(widgetPreviewDrawable(payload.provider))
            onPalette { background = roundPanel(surfaceColor(220, 0.05f), 12) }
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
    }

    private class WidgetSizedDragShadowBuilder(
        private val preview: View,
        private val shadowWidth: Int,
        private val shadowHeight: Int
    ) : View.DragShadowBuilder(preview) {
        override fun onProvideShadowMetrics(outShadowSize: Point, outShadowTouchPoint: Point) {
            outShadowSize.set(shadowWidth.coerceAtLeast(1), shadowHeight.coerceAtLeast(1))
            outShadowTouchPoint.set(outShadowSize.x / 2, outShadowSize.y / 2)
        }

        override fun onDrawShadow(canvas: Canvas) {
            preview.measure(
                View.MeasureSpec.makeMeasureSpec(shadowWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(shadowHeight, View.MeasureSpec.EXACTLY)
            )
            preview.layout(0, 0, shadowWidth, shadowHeight)
            preview.draw(canvas)
        }
    }

    private fun widgetPreviewDrawable(info: AppWidgetProviderInfo): Drawable? {
        val fromProvider = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { info.loadPreviewImage(this, 0) }.getOrNull()
        } else {
            runCatching {
                if (info.previewImage != 0) {
                    packageManager.getResourcesForApplication(info.provider.packageName).getDrawable(info.previewImage, null)
                } else null
            }.getOrNull()
        }
        return fromProvider ?: runCatching { packageManager.getApplicationIcon(info.provider.packageName) }.getOrNull()
    }

    private fun finishPickerWidgetDrop(
        payload: WidgetPickerDragPayload,
        cell: WidgetInteractionPolicy.DropCell
    ) {
        pendingWidgetDropCell = cell
        when (payload) {
            is WidgetPickerDragPayload.Internal -> {
                val existing = loadPlacedWidgets("widgets_placed")
                if (payload.widgetType == SIMPLE_MEDIA_WIDGET_ID && existing.any { it.appWidgetId == SIMPLE_MEDIA_WIDGET_ID }) {
                    pendingWidgetDropCell = null
                    Toast.makeText(this, "Media player is already on the home screen", Toast.LENGTH_SHORT).show()
                    return
                }
                val placed = PlacedWidget(
                    UUID.randomUUID().toString(), payload.widgetType,
                    cell.column, cell.row, payload.spanColumns, payload.spanRows
                )
                pendingWidgetEditId = placed.internalId
                pendingWidgetDropCell = null
                savePlacedWidgets(existing + placed, "widgets_placed")
                buildHomeUi()
            }
            is WidgetPickerDragPayload.System -> startAddWidgetFlow(payload.provider)
        }
    }

    private fun startAddWidgetFlow(info: AppWidgetProviderInfo) {
        val appWidgetId = widgetHost.allocateAppWidgetId()
        if (appWidgetManager.bindAppWidgetIdIfAllowed(appWidgetId, info.provider)) {
            finishAddWidget(appWidgetId, info)
        } else {
            pendingWidgetProvider = info
            pendingWidgetId = appWidgetId
            val bindIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            }
            startActivityForResult(bindIntent, REQUEST_BIND_WIDGET)
        }
    }

    private fun finishAddWidget(appWidgetId: Int, info: AppWidgetProviderInfo) {
        if (info.configure != null) {
            pendingWidgetProvider = info
            pendingWidgetId = appWidgetId
            try {
                val configIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).apply {
                    component = info.configure
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                }
                startActivityForResult(configIntent, REQUEST_CONFIGURE_WIDGET)
            } catch (e: Exception) {
                placeWidget(appWidgetId, info)
            }
        } else {
            placeWidget(appWidgetId, info)
        }
    }

    private fun placeWidget(appWidgetId: Int, info: AppWidgetProviderInfo) {
        val sidebar = widgetPickTarget == "sidebar"
        val storageKey = if (sidebar) "widgets_sidebar_placed" else "widgets_placed"
        val cols = if (sidebar) sidebarWidgetCols() else widgetCols()
        val rows = if (sidebar) sidebarWidgetRows() else widgetRows()
        val (spanCols, spanRows) = spanForProvider(info, cols, rows)
        val existing = loadPlacedWidgets(storageKey)
        val dropCell = pendingWidgetDropCell
        val (col, row) = if (!sidebar && dropCell != null) {
            dropCell.column to dropCell.row
        } else {
            findFreeCell(spanCols, spanRows, existing, cols, rows)
        }
        pendingWidgetDropCell = null
        val placed = PlacedWidget(UUID.randomUUID().toString(), appWidgetId, col, row, spanCols, spanRows)
        pendingWidgetEditId = placed.internalId
        savePlacedWidgets(existing + placed, storageKey)
        Toast.makeText(this, "Added ${info.loadLabel(packageManager)}${if (sidebar) " to the widget sidebar" else ""}", Toast.LENGTH_SHORT).show()
        buildHomeUi()
        if (sidebar) openWidgetSidebar()
    }

    private fun removeWidget(
        placed: PlacedWidget,
        layer: FrameLayout,
        storageKey: String,
        cols: () -> Int,
        rows: () -> Int,
        cellWidthPx: () -> Int = ::widgetCellPx,
        cellHeightPx: () -> Int = ::widgetCellPx
    ) {
        if (workspaceRepository.isDemoActive()) { showDemoLockedFeedback(); return }
        if (placed.appWidgetId >= 0) widgetHost.deleteAppWidgetId(placed.appWidgetId)
        savePlacedWidgets(loadPlacedWidgets(storageKey).filter { it.internalId != placed.internalId }, storageKey)
        activeWidgetEditId = null
        exitActiveWidgetEdit = null
        layer.isClickable = false
        invalidateMoveModeGrids()
        rebuildWidgetSurface(layer, storageKey, cols, rows, cellWidthPx, cellHeightPx)
    }

    private fun rebuildWidgetLayer() {
        if (!::widgetLayer.isInitialized) return
        rebuildWidgetSurface(widgetLayer, "widgets_placed", ::widgetCols, ::widgetRows)
    }

    /** (Re)fills one widget surface — the home widget layer or the sidebar's — from its storage key. */
    private fun rebuildWidgetSurface(
        layer: FrameLayout,
        storageKey: String,
        cols: () -> Int,
        rows: () -> Int,
        cellWidthPx: () -> Int = ::widgetCellPx,
        cellHeightPx: () -> Int = ::widgetCellPx
    ) {
        val startedAt = android.os.SystemClock.elapsedRealtime()
        layer.removeAllViews()
        val all = loadPlacedWidgets(storageKey)
        val gridCols = cols().coerceAtLeast(1)
        val gridRows = rows().coerceAtLeast(1)
        // Internal widgets have no provider to validate; only prune system widgets whose provider vanished.
        // Also repair stale geometry whenever grid dimensions shrink. Without this, a widget saved at six
        // columns can be rendered in a three-column grid and its drag bounds become the invalid range 0..-3.
        val valid = all
            .filter { it.appWidgetId < 0 || appWidgetManager.getAppWidgetInfo(it.appWidgetId) != null }
            .map { placed ->
                val g = SidebarGridGeometry.clampGeometry(placed.col, placed.row, placed.spanCols, placed.spanRows, gridCols, gridRows)
                placed.copy(col = g.col, row = g.row, spanCols = g.spanCols, spanRows = g.spanRows)
            }
        if (valid != all) savePlacedWidgets(valid, storageKey)
        val cellW = cellWidthPx()
        val cellH = cellHeightPx()
        valid.forEach { placed ->
            val itemStartedAt = android.os.SystemClock.elapsedRealtime()
            val rawContent: View = when {
                placed.appWidgetId == FAVBAR_WIDGET_ID -> favoritesBarWidgetView()
                placed.appWidgetId == SIMPLE_CLOCK_WIDGET_ID -> simpleClockWidgetView()
                placed.appWidgetId == SIMPLE_MEDIA_WIDGET_ID -> buildSimpleMediaPage()
                placed.appWidgetId == DISC_CLOCK_WIDGET_ID -> ElysiumDiscClockView(this)
                placed.appWidgetId == DISC_CLOCK_READOUT_WIDGET_ID -> ElysiumDiscClockView(this, showReadout = true)
                placed.appWidgetId == GAUGE_CLOCK_WIDGET_ID -> ElysiumGaugeClockView(this)
                placed.appWidgetId == SPHERE_CLOCK_WIDGET_ID -> ElysiumSphereClockView(this)
                demoWidgetKind(placed.appWidgetId) != null -> demoWidgetView(demoWidgetKind(placed.appWidgetId)!!)
                else -> {
                    val info = appWidgetManager.getAppWidgetInfo(placed.appWidgetId) ?: return@forEach
                    widgetHost.createView(this, placed.appWidgetId, info)
                }
            }
            val content = when {
                // One item plus margins and shell padding. Longer rows scroll instead of shrinking.
                placed.appWidgetId == FAVBAR_WIDGET_ID -> ResponsiveMediaWidgetFrame(this, 74, 72).apply { setContent(rawContent) }
                placed.appWidgetId == SIMPLE_CLOCK_WIDGET_ID -> responsiveInternalWidget(rawContent, designWidthDp = 420, designHeightDp = 180)
                placed.appWidgetId == SIMPLE_MEDIA_WIDGET_ID -> ResponsiveMediaWidgetFrame(this).apply { setContent(rawContent) }
                demoWidgetKind(placed.appWidgetId) != null -> responsiveInternalWidget(rawContent, designWidthDp = 336, designHeightDp = 144)
                else -> rawContent
            }
            (rawContent as? android.appwidget.AppWidgetHostView)?.let {
                updateHostedWidgetBounds(it, placed.spanCols * cellW, placed.spanRows * cellH)
            }
            layer.addView(widgetCellView(placed, content, layer, storageKey, cols, rows, cellWidthPx, cellHeightPx), FrameLayout.LayoutParams(placed.spanCols * cellW, placed.spanRows * cellH).apply {
                gravity = Gravity.TOP or Gravity.START
                leftMargin = placed.col * cellW
                topMargin = placed.row * cellH
            })
            if (placed.appWidgetId == SIMPLE_MEDIA_WIDGET_ID) startSimpleMediaRefresh()
            Log.i("ElysiumPerf", "widget storage=$storageKey id=${placed.appWidgetId} ${android.os.SystemClock.elapsedRealtime() - itemStartedAt}ms")
        }
        Log.i("ElysiumPerf", "rebuildWidgetSurface storage=$storageKey count=${valid.size} total=${android.os.SystemClock.elapsedRealtime() - startedAt}ms")
    }

    private fun responsiveInternalWidget(content: View, designWidthDp: Int, designHeightDp: Int): View =
        ResponsiveInternalWidgetFrame(this, dp(designWidthDp), dp(designHeightDp)).apply {
            setContent(content)
        }

    private fun updateHostedWidgetBounds(host: android.appwidget.AppWidgetHostView, widthPx: Int, heightPx: Int) {
        val bounds = WidgetResponsiveSizingPolicy.boundsDp(widthPx, heightPx, resources.displayMetrics.density)
        host.updateAppWidgetSize(Bundle(), bounds.width, bounds.height, bounds.width, bounds.height)
    }

    /**
     * A widget's live position/size is tracked in [current] rather than the [initial] snapshot, so
     * repeated moves/resizes on the same widget (without a full [rebuildWidgetLayer] in between) always
     * compute deltas from where it actually is now, not where it started.
     */
    private fun widgetCellView(
        initial: PlacedWidget,
        hostView: View, // an AppWidgetHostView, or a launcher-internal widget's own view
        layer: FrameLayout,
        storageKey: String,
        cols: () -> Int,
        rows: () -> Int,
        cellWidthPx: () -> Int = ::widgetCellPx,
        cellHeightPx: () -> Int = ::widgetCellPx
    ): View {
        val container = WidgetCellContainer(this)
        container.allowChildInteraction = initial.appWidgetId == SIMPLE_MEDIA_WIDGET_ID || initial.appWidgetId == FAVBAR_WIDGET_ID
        container.addView(hostView, FrameLayout.LayoutParams(-1, -1))
        val cellW = cellWidthPx()
        val cellH = cellHeightPx()
        var current = initial
        var chromeAdded = false
        var resizeGhost: View? = null
        container.isEditModeActive = { activeWidgetEditId == current.internalId }

        fun persist(updated: PlacedWidget) {
            current = updated
            savePlacedWidgets(loadPlacedWidgets(storageKey).map { if (it.internalId == updated.internalId) updated else it }, storageKey)
        }

        fun addChrome() {
            val border = View(this).apply {
                background = GradientDrawable().apply {
                    setStroke(dp(2), C_GOLD)
                    cornerRadius = dp(10).toFloat()
                    setColor(Color.TRANSPARENT)
                }
            }
            container.addView(border, FrameLayout.LayoutParams(-1, -1))

            val remove = TextView(this).apply {
                text = "✕"
                setTextColor(C_TEXT)
                textSize = 14f
                gravity = Gravity.CENTER
                contentDescription = "Remove widget"
                onPalette { background = roundPanel(surfaceColor(255, 0.12f), 20) }
                setOnClickListener { removeWidget(current, layer, storageKey, cols, rows, cellWidthPx, cellHeightPx) }
                // Peek at ACTION_DOWN just to keep the container from stealing a slow tap as a drag; the
                // click handling above still runs normally since this always returns false (unconsumed).
                setOnTouchListener { v, event ->
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) v.parent?.requestDisallowInterceptTouchEvent(true)
                    false
                }
            }
            container.addView(remove, FrameLayout.LayoutParams(dp(28), dp(28)).apply { gravity = Gravity.TOP or Gravity.END; topMargin = dp(4); rightMargin = dp(4) })

            // Resizing the live AppWidgetHostView on every drag pixel triggers a known Android crash
            // (NPE in FrameLayout.onMeasure) if the widget pushes a RemoteViews update mid-drag. So the
            // live feedback is a plain ghost outline sibling; the real widget is only resized once, on release.
            val resizeHandle = TextView(this).apply {
                text = "↘"
                setTextColor(C_TEXT)
                textSize = 20f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                contentDescription = "Resize widget"
                onPalette { background = roundPanel(surfaceColor(255, 0.12f), 20) }
            }
            var resizeStartX = 0f
            var resizeStartY = 0f
            var liveWidth = 0
            var liveHeight = 0
            resizeHandle.setOnTouchListener { _, event ->
                val containerParams = container.layoutParams as FrameLayout.LayoutParams
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        // A resize can easily run past the container's own 500ms long-press timer;
                        // without this, that timer would fire mid-resize and hijack the gesture into a move.
                        container.requestDisallowInterceptTouchEvent(true)
                        resizeStartX = event.rawX
                        resizeStartY = event.rawY
                        liveWidth = containerParams.width
                        liveHeight = containerParams.height
                        val ghost = View(this).apply {
                            background = GradientDrawable().apply {
                                setStroke(dp(2), C_GOLD)
                                cornerRadius = dp(10).toFloat()
                                setColor(Color.argb(50, 255, 255, 255))
                            }
                        }
                        resizeGhost = ghost
                        layer.addView(ghost, FrameLayout.LayoutParams(liveWidth, liveHeight).apply {
                            gravity = Gravity.TOP or Gravity.START
                            leftMargin = containerParams.leftMargin
                            topMargin = containerParams.topMargin
                        })
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - resizeStartX
                        val dy = event.rawY - resizeStartY
                        liveWidth = (current.spanCols * cellW + dx).toInt().coerceIn(cellW, cols() * cellW - containerParams.leftMargin)
                        liveHeight = (current.spanRows * cellH + dy).toInt().coerceIn(cellH, rows() * cellH - containerParams.topMargin)
                        resizeGhost?.let { g ->
                            val gp = g.layoutParams as FrameLayout.LayoutParams
                            gp.width = liveWidth
                            gp.height = liveHeight
                            g.layoutParams = gp
                        }
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> { resizeGhost?.let { layer.removeView(it) }; resizeGhost=null; true }
                    MotionEvent.ACTION_UP -> {
                        resizeGhost?.let { layer.removeView(it) }
                        resizeGhost = null
                        val newSpanCols = ((liveWidth + cellW / 2) / cellW).coerceIn(1, cols() - current.col)
                        val newSpanRows = ((liveHeight + cellH / 2) / cellH).coerceIn(1, rows() - current.row)
                        containerParams.width = newSpanCols * cellW
                        containerParams.height = newSpanRows * cellH
                        container.layoutParams = containerParams
                        (hostView as? android.appwidget.AppWidgetHostView)?.let {
                            updateHostedWidgetBounds(it, containerParams.width, containerParams.height)
                        }
                        persist(current.copy(spanCols = newSpanCols, spanRows = newSpanRows))
                        true
                    }
                    else -> true
                }
            }
            container.addView(resizeHandle, FrameLayout.LayoutParams(dp(28), dp(28)).apply { gravity = Gravity.BOTTOM or Gravity.END; bottomMargin = dp(4); rightMargin = dp(4) })

            layer.isClickable = true
            exitActiveWidgetEdit = {
                resizeGhost?.let { layer.removeView(it) }
                resizeGhost = null
                container.removeView(border)
                container.removeView(remove)
                container.removeView(resizeHandle)
                chromeAdded = false
                activeWidgetEditId = null
                layer.isClickable = false
                invalidateMoveModeGrids()
            }
        }

        container.onLongPress = {
            if (activeWidgetEditId != null && activeWidgetEditId != current.internalId) exitActiveWidgetEdit?.invoke()
            activeWidgetEditId = current.internalId
            invalidateMoveModeGrids()
            container.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            if (!chromeAdded) {
                chromeAdded = true
                addChrome()
            }
        }
        var widgetFloat: FloatingItemDrag? = null
        container.onDragMove = { dx, dy ->
            val drag = widgetFloat ?: FloatingItemDrag(container,accentColor()) { x,y ->
                val col=((container.left+x+cellW/2f)/cellW).toInt().coerceIn(0,cols()-current.spanCols)
                val row=((container.top+y+cellH/2f)/cellH).toInt().coerceIn(0,rows()-current.spanRows)
                android.graphics.Point(col*cellW-container.left,row*cellH-container.top)
            }.also { widgetFloat=it }
            drag.move(dx,dy,0f)
        }
        container.onDragCancel = { widgetFloat?.end(false) {}; widgetFloat=null }
        container.onDragEnd = {
            widgetFloat?.end(true) { pt ->
                val lp=container.layoutParams as FrameLayout.LayoutParams
                lp.leftMargin+=pt.x; lp.topMargin+=pt.y; container.layoutParams=lp
                persist(current.copy(col=lp.leftMargin/cellW,row=lp.topMargin/cellH))
            }; widgetFloat=null
        }
        // Picker placement rebuilds the destination surface. Once this new cell is attached, consume
        // its one-shot id by entering the same edit state a physical long press would enter.
        if (pendingWidgetEditId == current.internalId &&
            WidgetInteractionPolicy.shouldSelectNewlyPlacedWidget(longPressCompleted = true)
        ) {
            container.post {
                if (pendingWidgetEditId == current.internalId) {
                    pendingWidgetEditId = null
                    container.onLongPress?.invoke()
                }
            }
        }
        return container
    }

    private sealed class DrawerItem {
        data class App(val entry: AppEntry) : DrawerItem()
        data class Folder(val folder: FolderEntry) : DrawerItem()
    }

    private data class NovaRow(
        val id: Long,
        val title: String,
        val intent: String,
        val itemType: Int,
        val container: Long,
        val screen: Int,
        val cellX: Float,
        val rank: Int
    )

    private data class NovaBackupPreview(
        val dbFile: File?,
        val folders: List<FolderEntry>,
        val dockKeys: List<String>,
        val gesturesAvailable: Boolean,
        val error: String
    )

    data class FolderEntry(
        val id: String,
        val name: String,
        val childKeys: List<String>
    )

    data class AppEntry(
        val label: String,
        val packageName: String,
        val component: ComponentName,
        /** The resolved icon every surface renders — written once per scan by loadApps() (plan §6). */
        val icon: Drawable,
        val category: Int = ApplicationInfo.CATEGORY_UNDEFINED,
        /** The raw stock icon resolution starts from; what Icon Forge fingerprints and re-renders. */
        val sourceIcon: Drawable = icon,
        /** APK mtime at scan time — gates the memoized source fingerprint across rescans. */
        val sourceStamp: Long = 0L
    )
}
