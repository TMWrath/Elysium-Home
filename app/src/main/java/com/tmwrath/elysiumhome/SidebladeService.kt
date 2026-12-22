package com.tmwrath.elysiumhome

import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.ListView
import android.widget.BaseAdapter
import android.widget.AbsListView
import android.widget.TextView

import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.tmwrath.elysiumhome.workspaces.SharedPreferencesWorkspaceRepository
import com.tmwrath.elysiumhome.demo.DemoCatalog
import org.json.JSONObject
import java.io.File
import java.util.Locale

class SidebladeService : Service(), SharedPreferences.OnSharedPreferenceChangeListener {
    companion object {
        const val ACTION_OPEN_DRAWER = "com.tmwrath.elysiumhome.OPEN_SIDEBLADE_DRAWER"
    }

    private val rawPrefs by lazy { getSharedPreferences("elysium_home", MODE_PRIVATE) }
    private val workspaceRepository by lazy { SharedPreferencesWorkspaceRepository(rawPrefs) }
    private val prefs: SharedPreferences by lazy { workspaceRepository.preferences() }
    private val fontLibraryStore by lazy { FontLibraryStore(rawPrefs) }
    private val fontTypefaceCache = mutableMapOf<String, Typeface?>()
    private val windowManager: WindowManager by lazy { getSystemService(WINDOW_SERVICE) as WindowManager }
    private val mainHandler = Handler(Looper.getMainLooper())
    private var handleView: View? = null
    private var drawerView: View? = null
    private var drawerPanel: LinearLayout? = null
    private val apps = mutableListOf<SidebladeApp>()

    // O(1) component-key lookup over [apps], rebuilt wherever apps is repopulated. Mirrors
    // MainActivity.appIndex: the old linear scans allocated a flattenToString() per app per
    // comparison and ran per drawer item / folder-preview child on every rebuild.
    private val appIndex = HashMap<String, SidebladeApp>()
    private fun rebuildAppIndex() {
        appIndex.clear()
        appIndex.putAll(apps.associateBy { it.component.flattenToString() })
    }
    @Volatile private var appIconLoadGeneration = 0
    private var folderStack = mutableListOf<String>()
    private var currentQuery = ""
    private var sidebladeRailAlphabetical = false
    private var sidebladeRailResetRunnable: Runnable? = null
    private var draggingHandle = false
    private var systemDialogReceiverRegistered = false
    private val systemDialogReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_CLOSE_SYSTEM_DIALOGS) removeDrawer()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!sidebladeEnabled() || !canDrawOverlays()) {
            stopSelf()
            return
        }
        ContextCompat.registerReceiver(this, packageEvents, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        loadApps()
        prefs.registerOnSharedPreferenceChangeListener(this)
        registerSystemDialogReceiver()
        showHandle()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!sidebladeEnabled() || !canDrawOverlays()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (handleView == null) showHandle()
        if (intent?.action == ACTION_OPEN_DRAWER) showDrawer()
        return START_STICKY
    }

    override fun onDestroy() {
        ++appIconLoadGeneration
        appLoader.shutdownNow()
        runCatching { unregisterReceiver(packageEvents) }
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        mainHandler.removeCallbacks(refreshIconPalette)
        unregisterSystemDialogReceiver()
        removeDrawer()
        finishClosingDrawer()
        removeHandle()
        super.onDestroy()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) removeDrawer()
    }

    private fun registerSystemDialogReceiver() {
        if (systemDialogReceiverRegistered) return
        val filter = IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
        ContextCompat.registerReceiver(this, systemDialogReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        systemDialogReceiverRegistered = true
    }

    private fun unregisterSystemDialogReceiver() {
        if (!systemDialogReceiverRegistered) return
        runCatching { unregisterReceiver(systemDialogReceiver) }
        systemDialogReceiverRegistered = false
    }

    private val refreshIconPalette = Runnable {
        ThemedAppIcons.colors(prefs)?.let { palette ->
            apps.forEach { ThemedAppIcons.retint(it.icon, palette) }
        }
        if (!draggingHandle) refreshHandle()
        if (drawerView != null) rebuildDrawer()
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        if (key == "theme_accent" || key == "theme_surface") {
            mainHandler.removeCallbacks(refreshIconPalette)
            mainHandler.post(refreshIconPalette)
            return
        }
        if (key == "active_workspace_id") {
            folderStack.clear()
            loadApps()
            return
        }
        if (key == ThemedAppIcons.KEY || key == "icon_forge_settings" || key == AppVisibilityPolicy.PREF_HIDDEN_APPS) {
            loadApps()
            return
        }
        if (key == FontLibraryStore.KEY) {
            fontTypefaceCache.clear()
            mainHandler.post {
                refreshHandle()
                if (drawerView != null) rebuildDrawer()
            }
            return
        }
        if (key == "launcher_mode") {
            mainHandler.post {
                refreshHandle()
                if (drawerView != null) rebuildDrawer()
            }
            return
        }
        if (key != null && (key == "favorites_bar_enabled" || key == "favorites_bar_items")) {
            mainHandler.post { if (drawerView != null) rebuildDrawer() }
            return
        }
        // Workspace-owned keys (folder_ids, folder_<id>_name/_children/_studio, dock, wallpaper Color
        // Match, etc.) are persisted inside the workspace_state_<id> blob, so a rewrite of that blob is
        // how folder data, Folder Studio style saves, and per-workspace Color Match changes reach this
        // process. Rebuild the open drawer against the fresh state; a folder open in the panel that no
        // longer exists simply renders empty.
        if (key != null && key.startsWith("workspace_state_")) {
            mainHandler.post { if (drawerView != null) rebuildDrawer() }
            return
        }
        // Theme and folder-style keys (theme_accent/theme_surface — including Color Match results,
        // which write both — plus the global default folder style and its legacy glyph key): retint
        // the handle and rebuild an open drawer so surfaces, accents, and folder icons pick up the
        // new theme immediately instead of keeping colors captured at build time.
        if (key == "default_folder_style" || key == "folder_icon_style") {
            if (draggingHandle) return
            mainHandler.post {
                refreshHandle()
                if (drawerView != null) rebuildDrawer()
            }
            return
        }
        if (key == null || !key.startsWith("sideblade_")) return
        if (draggingHandle) return
        mainHandler.post {
            if (!sidebladeEnabled() || !canDrawOverlays()) {
                stopSelf()
            } else {
                refreshHandle()
                if (drawerView != null && (key == "sideblade_side" || key == "sideblade_opacity")) {
                    removeDrawer()
                }
            }
        }
    }

    private fun sidebladeEnabled(): Boolean = if (workspaceRepository.isDemoActive()) {
        DemoCatalog.current().sidebladeEnabled
    } else {
        prefs.getBoolean("sideblade_enabled", false)
    }

    private fun canDrawOverlays(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)

    private fun presentation(): SidebladePresentation =
        SidebladePresentationPolicy.forLauncherMode(prefs.getString("launcher_mode", "normal"))

    private fun refreshHandle() {
        removeHandle()
        showHandle()
    }

    private fun showHandle() {
        if (handleView != null) return
        val side = sidebladeSide()
        var currentSide = side
        val params = overlayParams(
            width = dp(sidebladeHandleWidthDp()),
            height = dp(sidebladeHandleHeightDp()),
            focusable = false
        ).apply {
            gravity = (if (side == "left") Gravity.START else Gravity.END) or Gravity.TOP
            y = dp(sidebladeTopDp())
        }
        val handle = TextView(this).apply {
            text = if (side == "left") "❯" else "❮"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(accentColor())
            background = roundPanel(surfaceColor(sidebladeOpacity(), 0.07f), 18)
            var downX = 0f
            var downY = 0f
            var startY = 0
            var dragging = false
            var longPressArmed = false
            val longPress = Runnable {
                dragging = true
                draggingHandle = true
                longPressArmed = false
                alpha = 0.82f
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.rawX
                        downY = event.rawY
                        startY = params.y
                        dragging = false
                        longPressArmed = true
                        mainHandler.postDelayed(longPress, 420)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val moved = kotlin.math.abs(event.rawY - downY) > dp(8) || kotlin.math.abs(event.rawX - downX) > dp(8)
                        if (moved && !dragging && longPressArmed) {
                            mainHandler.removeCallbacks(longPress)
                            longPressArmed = false
                        }
                        if (dragging) {
                            val maxY = (resources.displayMetrics.heightPixels - dp(sidebladeHandleHeightDp())).coerceAtLeast(0)
                            params.y = (startY + (event.rawY - downY).toInt()).coerceIn(0, maxY)
                            val screenWidth = resources.displayMetrics.widthPixels
                            val newSide = when {
                                event.rawX < screenWidth * 0.35f -> "left"
                                event.rawX > screenWidth * 0.65f -> "right"
                                else -> currentSide
                            }
                            if (newSide != currentSide) {
                                currentSide = newSide
                                params.gravity = (if (currentSide == "left") Gravity.START else Gravity.END) or Gravity.TOP
                                text = if (currentSide == "left") "❯" else "❮"
                            }
                            prefs.edit()
                                .putInt("sideblade_top_dp", pxToDp(params.y))
                                .putString("sideblade_side", currentSide)
                                .apply()
                            runCatching { windowManager.updateViewLayout(this, params) }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        mainHandler.removeCallbacks(longPress)
                        longPressArmed = false
                        if (dragging) {
                            dragging = false
                            alpha = 1f
                            prefs.edit()
                                .putInt("sideblade_top_dp", pxToDp(params.y))
                                .putString("sideblade_side", currentSide)
                                .apply()
                            mainHandler.postDelayed({ draggingHandle = false }, 220)
                            return@setOnTouchListener true
                        }
                        val dx = event.rawX - downX
                        val dy = event.rawY - downY
                        val threshold = dp(42).toFloat()
                        when {
                            kotlin.math.abs(dx) < dp(12) && kotlin.math.abs(dy) < dp(12) -> performSidebladeAction("tap")
                            kotlin.math.abs(dx) > kotlin.math.abs(dy) && kotlin.math.abs(dx) > threshold -> {
                                val inward = (currentSide == "left" && dx > 0) || (currentSide == "right" && dx < 0)
                                if (inward) performSidebladeAction("inward") else performSidebladeAction("outward")
                            }
                            dy < -threshold -> performSidebladeAction("up")
                            dy > threshold -> performSidebladeAction("down")
                        }
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        mainHandler.removeCallbacks(longPress)
                        longPressArmed = false
                        dragging = false
                        draggingHandle = false
                        alpha = 1f
                        true
                    }
                    else -> true
                }
            }
        }
        applyGlobalTypeface(handle)
        windowManager.addView(handle, params)
        handleView = handle
    }

    private fun removeHandle() {
        handleView?.let { runCatching { windowManager.removeView(it) } }
        handleView = null
    }

    private fun performSidebladeAction(gesture: String) {
        when (sidebladeGestureAction(gesture)) {
            "Open app drawer overlay" -> showDrawer()
            "Close app drawer overlay" -> removeDrawer()
            "Toggle app drawer overlay" -> if (drawerView == null) showDrawer() else removeDrawer()
            "Refresh app list" -> {
                loadApps()
            }
            "None" -> Unit
            else -> {
                val action = sidebladeGestureAction(gesture)
                GestureActionContract.appComponent(action)?.let { flat ->
                    val component = ComponentName.unflattenFromString(flat) ?: return
                    runCatching { startActivity(Intent(Intent.ACTION_MAIN).setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    return
                }
                GestureActionContract.workspaceId(action)?.let { id ->
                    if (workspaceRepository.list().none { it.id == id }) return
                    workspaceRepository.activate(id)
                    workspaceRepository.setEditing(id)
                    startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                }
            }
        }
    }

    private fun sidebladeGestureAction(gesture: String): String {
        val default = if (gesture == "inward" || gesture == "tap") "Open app drawer overlay" else "None"
        return prefs.getString("sideblade_${gesture}_action", default) ?: default
    }

    private fun showDrawer() {
        if (drawerView != null) return
        finishClosingDrawer()
        folderStack.clear()
        currentQuery = ""
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            isClickable = true
            isFocusable = true
            isFocusableInTouchMode = true
            setOnClickListener { removeDrawer() }
            setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    // Back steps out of an open folder to the app list first; only a back press at the
                    // root closes the whole overlay.
                    if (folderStack.isNotEmpty()) {
                        folderStack.removeAt(folderStack.lastIndex)
                        currentQuery = ""
                        rebuildDrawer()
                    } else {
                        removeDrawer()
                    }
                    true
                } else {
                    false
                }
            }
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(20), dp(14), dp(14))
            background = roundPanel(surfaceColor(244, 0.04f), 26)
            isClickable = true
            setOnClickListener { }
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val safe = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            panel.setPadding(
                dp(14) + safe.left,
                dp(20) + safe.top,
                dp(14) + safe.right,
                dp(14) + safe.bottom
            )
            insets
        }
        // Match the widget overlay's panel width exactly so both edge surfaces share one footprint.
        root.addView(panel, FrameLayout.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.88f).toInt(),
            FrameLayout.LayoutParams.MATCH_PARENT,
            (if (sidebladeSide() == "left") Gravity.START else Gravity.END) or Gravity.TOP
        ))
        val params = overlayParams(
            width = WindowManager.LayoutParams.MATCH_PARENT,
            height = WindowManager.LayoutParams.MATCH_PARENT,
            focusable = true
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        drawerView = root
        drawerPanel = panel
        windowManager.addView(root, params)
        ViewCompat.requestApplyInsets(root)
        panel.translationX = if (sidebladeSide() == "left") {
            -(resources.displayMetrics.widthPixels * 0.88f)
        } else {
            resources.displayMetrics.widthPixels * 0.88f
        }
        panel.animate().translationX(0f).setDuration(260L).start()
        root.requestFocus()
        rebuildDrawer()
    }

    private var closingRoot: View? = null
    private var closingPanel: View? = null

    private fun finishClosingDrawer() {
        val root = closingRoot ?: return
        closingRoot = null
        closingPanel?.animate()?.cancel()
        closingPanel = null
        runCatching { windowManager.removeView(root) }
    }

    private fun removeDrawer() {
        val root = drawerView ?: return
        val panel = drawerPanel ?: return
        cancelRailReset()
        drawerView = null
        drawerPanel = null
        folderStack.clear()
        currentQuery = ""
        panel.animate().cancel()
        closingRoot = root
        closingPanel = panel
        val distance = resources.displayMetrics.widthPixels * 0.88f *
            if (sidebladeSide() == "left") -1f else 1f
        panel.animate().translationX(distance).setDuration(230L)
            .withEndAction { if (closingRoot === root) finishClosingDrawer() }.start()
    }

    private fun rebuildDrawer() {
        val panel = drawerPanel ?: return
        cancelRailReset()
        val presentation = presentation()
        panel.removeAllViews()
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(TextView(this).apply {
            text = folderStack.lastOrNull()?.let { folderName(it) }
                ?: if (presentation.simple) "Apps" else "Sideblade"
            setTextColor(accentColor())
            textSize = 28f
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        }, LinearLayout.LayoutParams(-1, dp(52)))
        panel.addView(titleRow)

        if (folderStack.isNotEmpty()) {
            panel.addView(TextView(this).apply {
                text = "‹ Back"
                textSize = 15f
                setTextColor(Color.rgb(248, 248, 248))
                setPadding(dp(8), dp(8), dp(8), dp(8))
                setOnClickListener {
                    if (folderStack.isNotEmpty()) folderStack.removeAt(folderStack.lastIndex)
                    rebuildDrawer()
                }
            }, LinearLayout.LayoutParams(-1, -2))
        }

        buildFavoritesBarRow()?.let { panel.addView(it, LinearLayout.LayoutParams(-1, dp(64)).apply { setMargins(0, dp(4), 0, dp(6)) }) }

        val search = EditText(this).apply {
            hint = "Search apps"
            setSingleLine(true)
            setText(currentQuery)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.rgb(120, 120, 120))
            background = roundPanel(surfaceColor(214, 0.07f), 18)
            setPadding(dp(14), 0, dp(14), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { currentQuery = s?.toString().orEmpty() }
                override fun afterTextChanged(s: Editable?) { rebuildDrawerItems(panel) }
            })
        }
        panel.addView(search, LinearLayout.LayoutParams(-1, dp(48)).apply { setMargins(0, dp(6), 0, dp(10)) })
        val adapter = DrawerAdapter(presentation, globalTypeface())
        val scroll = ListView(this).apply {
            tag = "sideblade-items"
            isVerticalScrollBarEnabled = false
            divider = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            dividerHeight = dp(6)
            this.adapter = adapter
        }
        lateinit var alphabetRail: FlowingAlphabetScroller
        var alphabetRailActive = false
        var scrollIdleRunnable: Runnable? = null
        alphabetRail = FlowingAlphabetScroller(
                context = this@SidebladeService,
                accentColor = { accentColor() },
                availableLetters = { adapter.letters },
                onLetterSelected = { letter ->
                    val index = adapter.items.indexOfFirst { it.title.firstOrNull()?.uppercaseChar() == letter }
                    if (index >= 0) scroll.setSelectionFromTop(index, 0)
                },
                onInteractionStart = {
                    alphabetRailActive = true
                    scroll.isVerticalScrollBarEnabled = false
                    sidebladeRailResetRunnable?.let(mainHandler::removeCallbacks)
                    if (!sidebladeRailAlphabetical) {
                        sidebladeRailAlphabetical = true
                        rebuildDrawerItems(panel)
                    }
                },
                onInteractionEnd = {
                    alphabetRailActive = false
                    scheduleSidebladeDefaultOrdering(panel, adapter, scroll)
                }
            )
        scroll.setOnScrollChangeListener { _, _, _, _, _ ->
            if (alphabetRailActive) return@setOnScrollChangeListener
            scrollIdleRunnable?.let(scroll::removeCallbacks)
            scroll.isVerticalScrollBarEnabled = true
            alphabetRail.animate().cancel()
            alphabetRail.animate().alpha(0f).setStartDelay(0L).setDuration(120L).start()
            scrollIdleRunnable = Runnable {
                scroll.isVerticalScrollBarEnabled = false
                alphabetRail.animate().cancel()
                alphabetRail.animate().alpha(1f).setStartDelay(100L).setDuration(180L).start()
            }.also { scroll.postDelayed(it, 180L) }
        }
        scroll.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    if (!alphabetRailActive) scroll.isVerticalScrollBarEnabled = true
                    alphabetRail.animate().cancel()
                    alphabetRail.animate().alpha(0f).setDuration(120L).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    scrollIdleRunnable?.let(scroll::removeCallbacks)
                    scrollIdleRunnable = Runnable {
                        if (!alphabetRailActive) {
                            scroll.isVerticalScrollBarEnabled = false
                            alphabetRail.animate().cancel()
                            alphabetRail.animate().alpha(1f).setDuration(180L).start()
                        }
                    }.also { scroll.postDelayed(it, 280L) }
                }
            }
            false
        }
        val listArea = FrameLayout(this).apply {
            addView(scroll, FrameLayout.LayoutParams(-1, -1).apply { rightMargin = dp(14) })
            addView(alphabetRail, FrameLayout.LayoutParams(dp(74), -1, Gravity.END))
        }
        panel.addView(listArea, LinearLayout.LayoutParams(-1, 0, 1f))
        applyGlobalTypeface(panel)
        rebuildDrawerItems(panel)
    }

    private fun rebuildDrawerItems(panel: LinearLayout) {
        val scroll = findTaggedChild(panel, "sideblade-items") as? ListView ?: return
        val adapter = scroll.adapter as? DrawerAdapter ?: return
        val folders = loadFolders()
        val folderById = folders.associateBy { it.id }
        val studioStore = FolderStudioStore(prefs)
        val members = folders.associate { folder ->
            folder.id to (folder.childKeys + studioStore.loadState(folder.id, folder.childKeys).pinnedKeys)
        }
        val query = currentQuery.trim().lowercase(Locale.US)
        val items = if (query.isNotBlank()) {
            folders.map { "folder:${it.id}" } + apps.map { "app:${it.component.flattenToString()}" }
        } else if (folderStack.isNotEmpty()) {
            val childItems = members[folderStack.last()].orEmpty().distinct()
            childItems.filter { it.startsWith("folder:") } + childItems.filter { it.startsWith("app:") }
        } else {
            val rootFolderIds = FolderRootVisibilityPolicy.rootFolderIds(
                folders.map { it.id },
                members.values.toList()
            ).toSet()
            val childKeys = members.values.flatten().toSet()
            val rootFolders = folders.filter { it.id in rootFolderIds }
            rootFolders.map { "folder:${it.id}" } +
                apps.map { "app:${it.component.flattenToString()}" }.filter { it !in childKeys }
        }
        val rows = items.mapNotNull { key ->
            when {
                key.startsWith("folder:") -> folderById[key.removePrefix("folder:")]?.let { SidebladeItem.Folder(it) }
                key.startsWith("app:") -> appIndex[key.removePrefix("app:")]?.let { SidebladeItem.App(it) }
                else -> null
            }
        }.filter { item ->
            query.isBlank() || item.title.lowercase(Locale.US).contains(query) || item.subtitle.lowercase(Locale.US).contains(query)
        }.let { visibleItems ->
            if (sidebladeRailAlphabetical) visibleItems.sortedBy { it.title.lowercase(Locale.US) } else visibleItems
        }
        adapter.replace(rows)
        scroll.setSelection(0)
    }

    private fun cancelRailReset() {
        sidebladeRailResetRunnable?.let(mainHandler::removeCallbacks)
        sidebladeRailResetRunnable = null
        sidebladeRailAlphabetical = false
    }

    private fun scheduleSidebladeDefaultOrdering(panel: LinearLayout, adapter: DrawerAdapter, scroll: ListView) {
        sidebladeRailResetRunnable?.let(mainHandler::removeCallbacks)
        sidebladeRailResetRunnable = Runnable {
            if (!sidebladeRailAlphabetical || drawerPanel !== panel || !scroll.isAttachedToWindow) return@Runnable
            val anchor = adapter.items.getOrNull(scroll.firstVisiblePosition)
            val top = scroll.getChildAt(0)?.top ?: 0
            cancelRailReset()
            rebuildDrawerItems(panel)
            val index = adapter.items.indexOfFirst { it.key == anchor?.key }
            if (index >= 0) scroll.setSelectionFromTop(index, top)
        }.also { mainHandler.postDelayed(it, 3000L) }
    }

    private val SidebladeItem.key: String get() = when (this) {
        is SidebladeItem.App -> "app:${app.component.flattenToString()}"
        is SidebladeItem.Folder -> "folder:${folder.id}"
    }

    private inner class DrawerAdapter(val style: SidebladePresentation, val font: Typeface) : BaseAdapter() {
        var items = emptyList<SidebladeItem>()
            private set
        var letters = emptySet<Char>()
            private set

        fun replace(rows: List<SidebladeItem>) {
            items = rows
            letters = rows.mapNotNull { it.title.firstOrNull()?.uppercaseChar() }.filter { it in 'A'..'Z' }.toSet()
            notifyDataSetChanged()
        }

        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = convertView as? DrawerRow ?: DrawerRow(style, font)
            row.bind(items[position])
            return row
        }
    }

    private inner class DrawerRow(private val presentation: SidebladePresentation, font: Typeface) :
        LinearLayout(this@SidebladeService) {
        private val image = ImageView(context)
        private val label = TextView(context)
        private val detail = TextView(context)
        private lateinit var bound: SidebladeItem

        init {
            layoutParams = AbsListView.LayoutParams(-1, dp(62))
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = roundPanel(surfaceColor(if (presentation.simple) 190 else 205,
                if (presentation.simple) 0.04f else 0.09f), 16)
            addView(image, LinearLayout.LayoutParams(dp(42), dp(42)))
            label.apply {
                typeface = font
                setTextColor(Color.rgb(248, 248, 248))
                textSize = if (presentation.simple) 16.5f else 15f
                if (presentation.simple) setShadowLayer(1.6f, 0f, 1f, Color.BLACK)
                maxLines = 1
            }
            detail.apply {
                typeface = font
                setTextColor(Color.rgb(150, 150, 150))
                textSize = 12f
                maxLines = 1
            }
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(dp(10), 0, 0, 0)
                addView(label)
                addView(detail)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            setOnClickListener {
                when (val item = bound) {
                    is SidebladeItem.App -> launchApp(item.app)
                    is SidebladeItem.Folder -> {
                        folderStack.add(item.folder.id)
                        currentQuery = ""
                        rebuildDrawer()
                    }
                }
            }
            setOnLongClickListener {
                when (val item = bound) {
                    is SidebladeItem.App -> showAppLongPressMenu(item.app, this)
                    is SidebladeItem.Folder -> showFolderLongPressMenu(item.folder, this)
                }
                true
            }
        }

        fun bind(item: SidebladeItem) {
            bound = item
            label.text = item.title
            detail.text = item.subtitle
            detail.visibility = if (presentation.showAppSubtitles || item is SidebladeItem.Folder) VISIBLE else GONE
            val icon = when (item) {
                is SidebladeItem.App -> item.app.icon.takeIf { presentation.showAppIcons }
                is SidebladeItem.Folder -> folderIconDrawable(item.folder)
            }
            image.setImageDrawable(icon)
            image.visibility = if (icon == null) GONE else VISIBLE
        }
    }

    // Key of the favorites-bar item currently in move mode (long-press → Move item), or null when idle.
    private var favoritesBarMoveKey: String? = null

    // Same process-scoped usage model MainActivity uses (shared via the common elysium_home prefs), so
    // successful launches from the Sideblade panel feed the same usage-adaptive Favorites-bar ordering.
    private val favoritesUsageStore by lazy { FavoritesUsageStore.get(this) }

    /** Favorites-bar keys in display order: usage-adaptive when idle, raw manual order while dragging. */
    private fun favoritesBarDisplayKeys(): List<String> {
        val manual = loadFavoritesBarKeys()
        return if (favoritesBarMoveKey != null || prefs.getBoolean("favorites_bar_manual_order",false)) manual else favoritesUsageStore.rank(manual)
    }

    /** Bar of favorited apps shown at the top of the Sideblade panel, when enabled and non-empty. */
    private fun buildFavoritesBarRow(): View? {
        val presentation = presentation()
        if (!favoritesBarEnabled()) return null
        val favApps = favoritesBarDisplayKeys().mapNotNull { key -> apps.firstOrNull { "app:${it.component.flattenToString()}" == key } }
        if (favApps.isEmpty()) return null
        if (favoritesBarMoveKey != null && favApps.none { "app:${it.component.flattenToString()}" == favoritesBarMoveKey }) {
            favoritesBarMoveKey = null
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false // an item mid-drag may poke past its slot
        }
        favApps.forEach { app ->
            row.addView(
                favoritesBarItemView(app),
                LinearLayout.LayoutParams(if (presentation.showFavoriteLabels) -2 else dp(56), -1).apply {
                    setMargins(dp(3), 0, dp(3), 0)
                }
            )
        }
        val scroll = HorizontalScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(row, ViewGroup.LayoutParams(-2, -1))
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundPanel(surfaceColor(210, 0.09f), 18)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            addView(scroll, LinearLayout.LayoutParams(-1, -1))
        }
    }

    private fun favoritesBarItemView(app: SidebladeApp): View = LinearLayout(this).apply {
        val presentation = presentation()
        val key = "app:${app.component.flattenToString()}"
        tag = key
        val moving = favoritesBarMoveKey == key
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(3), dp(3), dp(3), dp(3))
        if (moving) {
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.argb(30, 238, 238, 238))
                setStroke(dp(2), Color.rgb(238, 238, 238))
            }
        } else if (favoritesBarMoveKey != null) {
            alpha = 0.55f
        }
        if (presentation.showFavoriteLabels) {
            minimumWidth = dp(60)
            addView(TextView(this@SidebladeService).apply {
                text = app.label
                textSize = 15f
                setTextColor(Color.rgb(248, 248, 248))
                setShadowLayer(1.6f, 0f, 1f, Color.BLACK)
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(dp(6), 0, dp(6), 0)
            }, LinearLayout.LayoutParams(-2, -1))
        } else {
            addView(ImageView(this@SidebladeService).apply { setImageDrawable(app.icon) }, LinearLayout.LayoutParams(dp(36), dp(36)))
        }
        setOnClickListener { launchApp(app) }
        installHeldItem(this, menu={heldMenu.open { showAppLongPressMenu(app,this) }},
            begin={ if(workspaceRepository.isDemoActive()) null else FloatingItemDrag.row(this,Color.WHITE) { it.tag is String } },
            drop={ pt -> finishFavoritesBarItemMove(this,key,pt.x) })
    }

    /**
     * Drag handler for the favorites-bar item in move mode: the item follows the finger along the bar
     * and, on release, snaps into the nearest slot; the new order persists in favorites_bar_items.
     * The rebuild is posted to the main looper — never run synchronously from inside onTouch — because
     * tearing the panel down mid-touch-dispatch corrupts the ViewGroup child array (null children).
     */


    private fun finishFavoritesBarItemMove(view: View, key: String, offset: Int) {
        favoritesBarMoveKey = null
        val row = view.parent as? ViewGroup ?: return
        val visible = (0 until row.childCount).map(row::getChildAt).filter { it.tag is String }
        val target = visible.minByOrNull { kotlin.math.abs(it.left - (view.left + offset)) }?.tag as? String ?: return
        val ordered = FavoriteDropOrder.move(loadFavoritesBarKeys(),visible.map { it.tag as String },key,target) ?: return
        prefs.edit().putString("favorites_bar_items",ordered.joinToString("\n")).putBoolean("favorites_bar_manual_order",true).apply()
        mainHandler.post { if (drawerView != null) rebuildDrawer() }
    }

    /**
     * App-styled context menu popup, matching MainActivity's showAppLongPressMenu/showStyledMenu look
     * and options: pin to dock, favorite, file into a folder, app info, uninstall.
     */
    private val heldMenu = HeldMenu()
    private fun showStyledMenu(anchor: View, options: List<Pair<String, () -> Unit>>) {
        val listColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val container = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            background = roundPanel(surfaceColor(236, 0.07f), 16)
            setPadding(dp(6), dp(6), dp(6), dp(6))
            addView(listColumn, ViewGroup.LayoutParams(-1, -2))
        }
        val popup = PopupWindow(container, dp(232), ViewGroup.LayoutParams.WRAP_CONTENT, true).also(heldMenu::configure)
        options.forEach { (label, action) ->
            listColumn.addView(TextView(this).apply {
                text = label
                setTextColor(Color.rgb(248, 248, 248))
                textSize = 15f
                setPadding(dp(14), dp(13), dp(14), dp(13))
                background = roundPanel(surfaceColor(210, 0.09f), 12)
                isClickable = true
                setOnClickListener {
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    popup.dismiss()
                    action()
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(2), 0, dp(2)) })
        }
        popup.elevation = dp(12).toFloat()
        popup.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        anchor.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        showPopupClamped(popup, container, anchor, dp(232), dp(8))
    }

    /**
     * Positions [popup] near [anchor] clamped inside the overlay window so no option clips off-screen:
     * below the anchor when it fits, flipped above when not, x/y clamped with [marginPx] padding, and
     * over-tall menus given an exact scrollable height. Mirrors MainActivity.showPopupClamped.
     */
    private fun showPopupClamped(popup: PopupWindow, content: View, anchor: View, widthPx: Int, marginPx: Int) {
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
        val y = when {
            anchorBottom + menuH <= windowH - marginPx -> anchorBottom
            loc[1] - menuH >= marginPx -> loc[1] - menuH
            else -> (windowH - marginPx - menuH).coerceAtLeast(marginPx)
        }
        val x = loc[0].coerceIn(marginPx, (windowW - marginPx - widthPx).coerceAtLeast(marginPx))
        popup.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y)
    }

    private fun showFolderLongPressMenu(folder: SidebladeFolder, anchor: View) {
        if (workspaceRepository.isDemoActive()) {
            showStyledMenu(anchor, listOf("Protected demo item" to { demoLockedFeedback() }))
            return
        }
        val key = "folder:${folder.id}"
        val docked = loadDockItemKeys().contains(key)
        val options = FolderActionsPolicy.actions(docked).map { action ->
            when (action) {
                FolderAction.ADD_TO_DOCK, FolderAction.REMOVE_FROM_DOCK ->
                    (if (docked) "Remove from dock" else "Add to dock") to { toggleDockFolder(folder) }
                FolderAction.ADD_TO_HOME -> "Add to home screen" to { addFolderToHome(folder) }
                FolderAction.EDIT -> "Edit folder" to { openFolderSettings() }
                FolderAction.DELETE -> "Delete folder" to { confirmDeleteFolder(folder) }
            }
        }
        showStyledMenu(anchor, options)
    }

    private fun toggleDockFolder(folder: SidebladeFolder) {
        val key = "folder:${folder.id}"
        val items = loadDockItemKeys().toMutableList()
        if (key in items) items.remove(key) else {
            if (items.size >= dockCapacity()) {
                return
            }
            items.add(key)
        }
        saveDockItemKeys(items)
    }

    private fun addFolderToHome(folder: SidebladeFolder) {
        val intent = Intent(this, MainActivity::class.java).apply {
            action = "com.tmwrath.elysiumhome.ADD_FOLDER_TO_HOME"
            putExtra("folder_id", folder.id)
            putExtra("folder_name", folder.name)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
        removeDrawer()
    }

    private fun openFolderSettings() {
        startActivity(Intent(this, MainActivity::class.java).apply {
            action = "com.tmwrath.elysiumhome.OPEN_FOLDER_SETTINGS"
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        })
        removeDrawer()
    }

    private fun confirmDeleteFolder(folder: SidebladeFolder) {
        val root = drawerView as? FrameLayout ?: return
        val scrim = FrameLayout(this).apply {
            setBackgroundColor(Color.argb((255 * DialogVisualContract.DIM_AMOUNT).toInt(), 0, 0, 0))
            isClickable = true
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundPanel(surfaceColor(245, 0f), DialogVisualContract.CORNER_RADIUS_DP)
            setPadding(
                dp(DialogVisualContract.HORIZONTAL_PADDING_DP),
                dp(DialogVisualContract.TOP_PADDING_DP),
                dp(DialogVisualContract.HORIZONTAL_PADDING_DP),
                dp(DialogVisualContract.BOTTOM_PADDING_DP)
            )
            isClickable = true
        }
        panel.addView(TextView(this).apply {
            text = "Delete ${folder.name}?"
            setTextColor(Color.WHITE)
            textSize = DialogVisualContract.TITLE_SIZE_SP
        }, LinearLayout.LayoutParams(-1, -2))
        panel.addView(TextView(this).apply {
            text = "This removes the folder everywhere. Apps are not uninstalled."
            setTextColor(Color.rgb(153, 153, 153))
            textSize = DialogVisualContract.BODY_SIZE_SP
            setPadding(0, dp(10), 0, dp(18))
        }, LinearLayout.LayoutParams(-1, -2))
        val actions = LinearLayout(this).apply { gravity = Gravity.END }
        fun actionButton(label: String, action: () -> Unit) = TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = DialogVisualContract.BODY_SIZE_SP
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(12), dp(18), dp(12))
            background = roundPanel(surfaceColor(220, 0.07f), DialogVisualContract.BUTTON_RADIUS_DP)
            setOnClickListener {
                root.removeView(scrim)
                action()
            }
        }
        actions.addView(actionButton("Cancel") {})
        actions.addView(actionButton("Delete") { deleteFolderEverywhere(folder) }, LinearLayout.LayoutParams(-2, -2).apply {
            marginStart = dp(8)
        })
        panel.addView(actions, LinearLayout.LayoutParams(-1, -2))
        scrim.addView(panel, FrameLayout.LayoutParams(
            (resources.displayMetrics.widthPixels * DialogVisualContract.WIDTH_FRACTION).toInt(),
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        ))
        applyGlobalTypeface(panel)
        root.addView(scrim, FrameLayout.LayoutParams(-1, -1))
    }

    private fun deleteFolderEverywhere(folder: SidebladeFolder) {
        val key = "folder:${folder.id}"
        val folders = loadFolders()
        val cleanup = FolderReferenceCleanup.remove(
            folder.id,
            folders.map { it.id }.toSet(),
            loadDockItemKeys(),
            emptyList(),
            folders.associate { it.id to it.childKeys }
        )
        val edit = prefs.edit()
            .putStringSet("folder_ids", cleanup.folderIds)
            .remove("folder_${folder.id}_name")
            .remove("folder_${folder.id}_children")
            .remove("folder_${folder.id}_studio")
        cleanup.childrenByFolder.forEach { (id, children) -> edit.putStringSet("folder_${id}_children", children.toSet()) }
        val home = prefs.getString("home_items", null)
        if (home != null) {
            val source = runCatching { org.json.JSONArray(home) }.getOrNull()
            if (source != null) {
                val cleaned = org.json.JSONArray()
                for (i in 0 until source.length()) source.optJSONObject(i)?.takeIf { it.optString("key") != key }?.let(cleaned::put)
                edit.putString("home_items", cleaned.toString())
            }
        }
        edit.apply()
        saveDockItemKeys(cleanup.dockKeys)
        folderStack.removeAll { it == folder.id }
        rebuildDrawer()
    }

    /** Long-press an app anywhere in Sideblade: same options as the app drawer's long-press menu.
     *  [extraOptions] lets a host surface (e.g. the favorites bar) append its own actions. */
    private fun showAppLongPressMenu(app: SidebladeApp, anchor: View, extraOptions: List<Pair<String, () -> Unit>> = emptyList()) {
        if (workspaceRepository.isDemoActive()) {
            showStyledMenu(anchor, listOf("Protected demo item" to { demoLockedFeedback() }))
            return
        }
        val key = "app:${app.component.flattenToString()}"
        val pinned = loadDockItemKeys().contains(key)
        val favorited = loadFavoritesBarKeys().contains(key)
        val systemApp = isSystemPackage(app.packageName)
        showStyledMenu(anchor, listOf(
            (if (pinned) "Remove from dock" else "Add to dock") to { toggleDockApp(app) },
            (if (favorited) "Remove from favorites" else "Add to favorites") to { toggleFavoriteBarApp(app) },
            "Add to folder" to { showAddToFolderChooser(app, anchor) },
            "App info" to { openAppInfo(app) },
            (if (systemApp) "Disable" else "Uninstall") to {
                if (systemApp) disableApp(app) else uninstallApp(app)
            }
        ) + extraOptions)
    }

    private fun showAddToFolderChooser(app: SidebladeApp, anchor: View) {
        val folders = loadFolders()
        val key = "app:${app.component.flattenToString()}"
        if (folders.isEmpty()) {
            return
        }
        showStyledMenu(anchor, folders.map { folder ->
            folder.name to {
                if (!folder.childKeys.contains(key)) {
                    val updatedChildren = folder.childKeys + key
                    saveFolderChildren(folder.id, updatedChildren)
                    FolderStudioStore(prefs).addPinnedKey(folder.id, key, updatedChildren)
                    if (drawerView != null) rebuildDrawer()
                }
            }
        })
    }

    private fun saveFolderChildren(folderId: String, children: List<String>) {
        prefs.edit().putStringSet("folder_${folderId}_children", children.toSet()).apply()
    }

    private fun openAppInfo(app: SidebladeApp) {
        try {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", app.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            removeDrawer()
        } catch (_: Exception) {}
    }

    /** Launches the system uninstall confirmation flow. User apps only — pre-installed apps can't
     *  be uninstalled and go through [disableApp] instead. Uses ACTION_UNINSTALL_PACKAGE (the old
     *  ACTION_DELETE intent is no longer reliably handled by the system package installer). */
    private fun uninstallApp(app: SidebladeApp) {
        try {
            startActivity(
                Intent(Intent.ACTION_UNINSTALL_PACKAGE, Uri.fromParts("package", app.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            removeDrawer()
        } catch (_: Exception) {}
    }

    private fun isSystemPackage(packageName: String): Boolean = runCatching {
        @Suppress("DEPRECATION")
        val flags = packageManager.getApplicationInfo(packageName, 0).flags
        flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    }.getOrDefault(false)

    /** Disables a pre-installed app via PackageManager. Without the signature-level
     *  CHANGE_COMPONENT_ENABLED_STATE grant this throws SecurityException, so on failure we fall
     *  back to the system app-details screen where the user can flip the Disable toggle manually. */
    private fun disableApp(app: SidebladeApp) {
        val disabled = runCatching {
            packageManager.setApplicationEnabledSetting(
                app.packageName,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
                0
            )
        }.isSuccess
        if (disabled) {
            if (drawerView != null) rebuildDrawer()
        } else {
            openAppInfo(app)
        }
    }

    private fun dockItemsPerPage(): Int = prefs.getInt("dock_items_per_page", 6).coerceIn(1, 10)

    private fun dockPageCount(): Int = prefs.getInt("dock_page_count", 1).coerceIn(1, 5)

    private fun dockCapacity(): Int = dockItemsPerPage() * dockPageCount()

    private fun loadDockItemKeys(): List<String> {
        val ordered = prefs.getString("dock_items_ordered", null)
        if (!ordered.isNullOrBlank()) return ordered.split("\n").map { it.trim() }.filter { it.isNotBlank() }.distinct().take(dockCapacity())
        val legacy = (prefs.getStringSet("favorites", emptySet()) ?: emptySet()).filter { it.isNotBlank() }.map { "app:$it" }
        return legacy.distinct().take(dockCapacity())
    }

    private fun saveDockItemKeys(keys: List<String>) {
        val cleaned = keys.filter { it.startsWith("app:") || it.startsWith("folder:") }.distinct().take(dockCapacity())
        prefs.edit()
            .putString("dock_items_ordered", cleaned.joinToString("\n"))
            .putStringSet("favorites", cleaned.mapNotNull { key -> key.removePrefix("app:").takeIf { key.startsWith("app:") } }.toSet())
            .apply()
    }

    private fun toggleDockApp(app: SidebladeApp) {
        val key = "app:${app.component.flattenToString()}"
        val items = loadDockItemKeys().toMutableList()
        if (items.contains(key)) {
            items.remove(key)
        } else {
            if (items.size >= dockCapacity()) {
                return
            }
            items.add(key)
        }
        saveDockItemKeys(items)
    }

    private fun favoritesBarEnabled(): Boolean = workspaceRepository.isDemoActive() || prefs.getBoolean("favorites_bar_enabled", false)

    private fun loadFavoritesBarKeys(): List<String> {
        if (workspaceRepository.isDemoActive()) return DemoCatalog.current().favoriteKeys
        val ordered = prefs.getString("favorites_bar_items", null) ?: return emptyList()
        return ordered.split("\n").map { it.trim() }.filter { it.startsWith("app:") }.distinct()
    }

    private fun saveFavoritesBarKeys(keys: List<String>) {
        prefs.edit().putString("favorites_bar_items", keys.filter { it.startsWith("app:") }.distinct().joinToString("\n")).apply()
    }

    private fun toggleFavoriteBarApp(app: SidebladeApp) {
        val key = "app:${app.component.flattenToString()}"
        val items = loadFavoritesBarKeys().toMutableList()
        if (items.contains(key)) {
            items.remove(key)
        } else {
            items.add(key)
        }
        saveFavoritesBarKeys(items)
        if (drawerView != null) rebuildDrawer()
    }

    private fun demoLockedFeedback() {
        // Demo actions remain intentionally inert without interrupting the user with a toast.
    }

    private fun launchApp(app: SidebladeApp) {
        if (workspaceRepository.isDemoActive()) {
            return
        }
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            component = app.component
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        }
        runCatching { startActivity(intent); removeDrawer() }
            .onSuccess {
                // Count only successful launches, and only for current favorites (non-favorites carry
                // no ordering influence). The debounced write is flushed to the shared prefs.
                val key = "app:${app.component.flattenToString()}"
                if (loadFavoritesBarKeys().contains(key)) {
                    favoritesUsageStore.recordLaunch(key)
                    favoritesUsageStore.flush(loadFavoritesBarKeys().toSet())
                }
            }
            .onFailure { }
    }

    private val appLoader = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val packageEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_PACKAGE_REMOVED && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
            loadApps()
        }
    }

    private fun loadApps() {
        if (appLoader.isShutdown) return
        if (workspaceRepository.isDemoActive()) {
            ++appIconLoadGeneration
            apps.clear()
            apps.addAll(DemoCatalog.current().apps.map { app ->
                SidebladeApp(
                    app.label,
                    "demo.elysium",
                    ComponentName("demo.elysium", app.id),
                    demoAppIcon(app.glyph, app.color.toInt(), app.iconResource)
                )
            }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label }))
            rebuildAppIndex()
            if (drawerView != null) rebuildDrawer()
            return
        }
        val intent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
        val hiddenApps = (prefs.getStringSet(AppVisibilityPolicy.PREF_HIDDEN_APPS, emptySet()) ?: emptySet()).toSet()
        val generation = ++appIconLoadGeneration
        val colors = ThemedAppIcons.colors(prefs)
        val settings = IconForgeSettingsStore(prefs).load().effective()
        val packPackage = settings.selectedIconPackPackage
            ?.takeIf { colors == null && settings.renderMode == IconRenderMode.ICON_PACK }
        val size = dp(64)
        appLoader.execute {
            if (generation != appIconLoadGeneration) return@execute
            val stockApps = packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL).mapNotNull { info ->
                if (generation != appIconLoadGeneration) return@execute
                val activity = info.activityInfo ?: return@mapNotNull null
                val component = ComponentName(activity.packageName, activity.name)
                if (!AppVisibilityPolicy.isVisible(component.flattenToString(), hiddenApps)) return@mapNotNull null
                runCatching { SidebladeApp(
                    label = info.loadLabel(packageManager)?.toString().orEmpty().ifBlank { activity.packageName },
                    packageName = activity.packageName,
                    component = component,
                    icon = info.loadIcon(packageManager),
                    stamp = runCatching { java.io.File(activity.applicationInfo.sourceDir).lastModified() }.getOrDefault(0L)
                ) }.getOrNull()
            }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
            val resolver = packPackage?.let { runCatching { IconPackResolver.load(packageManager, it) }.getOrNull() }
            val rendered = stockApps.map { app ->
                if (generation != appIconLoadGeneration) return@execute
                runCatching {
                    if (colors != null) {
                        app.copy(icon = ThemedAppIcons.resolve(resources, app.icon, app.component.flattenToString(),
                            app.stamp, size, colors))
                    } else if (resolver != null) {
                        val decision = IconResolution.decide(
                            settings,
                            app.component.flattenToString(),
                            packHasEntry = resolver.hasEntryFor(app.component),
                            packIsElysiumBundled = resolver.packPackageName == packageName
                        )
                        val resolved = when (decision) {
                            IconResolutionDecision.ICON_PACK -> resolver.resolve(app.component)
                            IconResolutionDecision.ELYSIUM_FALLBACK -> ElysiumFallbackIconRenderer.render(
                                resources,
                                app.icon,
                                app.label,
                                app.packageName,
                                size
                            )?.let { BitmapDrawable(resources, it) }
                            IconResolutionDecision.ICON_FORGE,
                            IconResolutionDecision.SYSTEM -> null
                        }
                        app.copy(icon = resolved ?: app.icon.constantState?.newDrawable(resources)?.mutate() ?: app.icon)
                    } else app
                }.getOrDefault(app)
            }
            mainHandler.post {
                if (generation != appIconLoadGeneration) return@post
                ThemedAppIcons.colors(prefs)?.takeIf { it != colors }?.let { latest ->
                    rendered.forEach { ThemedAppIcons.retint(it.icon, latest) }
                }
                apps.clear()
                apps.addAll(rendered)
                rebuildAppIndex()
                if (drawerView != null) rebuildDrawer()
            }
        }
    }

    /** Mirrors MainActivity: public T.M. Wrath product art when available, fictional glyph tiles otherwise. */
    private fun demoAppIcon(glyph: String, color: Int, iconResource: String? = null): Drawable {
        iconResource?.let { resourceName ->
            val resourceId = resources.getIdentifier(resourceName, "drawable", packageName)
            if (resourceId != 0) {
                return requireNotNull(androidx.core.content.ContextCompat.getDrawable(this, resourceId))
            }
        }
        return object : Drawable() {
            private val tile = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
            private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = Color.WHITE
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }

            override fun draw(canvas: Canvas) {
                val frame = RectF(bounds)
                canvas.drawRoundRect(frame, frame.width() * 0.26f, frame.height() * 0.26f, tile)
                glyphPaint.textSize = frame.height() * 0.46f
                canvas.drawText(glyph, frame.centerX(), frame.centerY() - (glyphPaint.ascent() + glyphPaint.descent()) / 2f, glyphPaint)
            }

            override fun setAlpha(alpha: Int) { tile.alpha = alpha; glyphPaint.alpha = alpha }
            override fun setColorFilter(filter: android.graphics.ColorFilter?) { tile.colorFilter = filter; glyphPaint.colorFilter = filter }
            @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
            override fun getIntrinsicWidth(): Int = dp(64)
            override fun getIntrinsicHeight(): Int = dp(64)
        }
    }

    private fun loadFolders(): List<SidebladeFolder> {
        if (workspaceRepository.isDemoActive()) return DemoCatalog.current().folders.map { SidebladeFolder(it.id, it.name, it.childKeys) }
        val ids = (prefs.getStringSet("folder_ids", emptySet()) ?: emptySet()).toList()
        return ids.mapNotNull { id ->
            val name = prefs.getString("folder_${id}_name", null) ?: return@mapNotNull null
            val children = (prefs.getStringSet("folder_${id}_children", emptySet()) ?: emptySet()).toList()
            SidebladeFolder(id, name, children)
        }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }

    private fun folderName(id: String): String = loadFolders().firstOrNull { it.id == id }?.name ?: "Folder"

    // ---- Folder icons: same Folder Studio model and shared renderer as MainActivity ----

    private val folderStudioStore by lazy { FolderStudioStore(prefs) }

    /** The current theme accent, matching MainActivity.accentColor (theme_accent pref, silver default). */
    private fun accentColor(): Int = prefs.getInt("theme_accent", 0xFFEEEEEE.toInt())

    // The shared folder-icon renderer (FolderIconRenderer.kt): same silhouette/surface/border/glyph/
    // preview-grid pipeline the launcher renders folders with, driven by this process's theme prefs.
    private val folderIconRenderer by lazy {
        FolderIconRenderer(
            density = resources.displayMetrics.density,
            accentColor = ::accentColor,
            defaultFolderStyle = ::defaultFolderStyle,
            defaultCustomIcon = { folderCustomIconBitmap(DEFAULT_FOLDER_STYLE_ID) }
        )
    }

    /**
     * The global/default folder style — mirrors MainActivity.defaultFolderStyle, including the
     * legacy pre-Folder-Studio seed from the old "Folder icons" glyph picker so an upgrade renders
     * the same look on both surfaces.
     */
    private fun defaultFolderStyle(): FolderStyleConfig {
        val raw = prefs.getString("default_folder_style", null)
        val json = raw?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (json != null) return FolderStyleConfig.fromJson(json, hasCustomFolderIcon(DEFAULT_FOLDER_STYLE_ID))
        val legacyIconKey = FolderStyleConfig.coerceIconKey(prefs.getString("folder_icon_style", "square"))
        return FolderStyleConfig(
            // Null means follow the live theme accent. Persisting the current color would freeze
            // folders when wallpaper Color Match or the selected accent changes later.
            accentColor = null,
            iconSource = if (hasCustomFolderIcon(DEFAULT_FOLDER_STYLE_ID)) FolderIconSource.CUSTOM else FolderIconSource.BUILT_IN,
            builtInIconKey = legacyIconKey
        )
    }

    // Custom folder icon bitmaps saved by the launcher (filesDir/folder_icons/<id>.png), cached by
    // id + file timestamp so a re-pick in the launcher shows up here without restarting the service.
    private val folderIconCache = mutableMapOf<String, Bitmap?>()

    private fun hasCustomFolderIcon(folderId: String): Boolean = folderCustomIconBitmap(folderId) != null

    /** The folder's custom image when the launcher has one saved, else null. */
    private fun folderCustomIconBitmap(folderId: String): Bitmap? {
        val file = File(File(filesDir, "folder_icons"), "$folderId.png")
        val cacheKey = "$folderId:${if (file.exists()) file.lastModified() else 0L}"
        if (folderIconCache.containsKey(cacheKey)) return folderIconCache[cacheKey]
        val decoded = if (file.exists()) runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull() else null
        folderIconCache.keys.filter { it.startsWith("$folderId:") }.forEach { folderIconCache.remove(it) }
        folderIconCache[cacheKey] = decoded
        return decoded
    }

    /**
     * The actual per-folder icon, rendered exactly like MainActivity.folderIconDrawable: loads this
     * folder's persisted [FolderStudioState] — falling back to the global default style for folders
     * that follow it or predate Folder Studio — and renders through the shared [FolderIconRenderer]
     * with this folder's real child icons (icon-pack-resolved, same as the app rows). No generic
     * fallback glyph: every Folder Studio control (silhouette, colors, transparency, border, built-in/
     * custom icon, app-preview grid) is honored.
     */
    private fun folderIconDrawable(folder: SidebladeFolder): Drawable {
        val state = folderStudioStore.loadState(folder.id, folder.childKeys, hasCustomFolderIcon(folder.id))
        val style = FolderIconStylePolicy.effectiveFolderStyle(state.followDefaultStyle, state.style, defaultFolderStyle())
        return folderIconRenderer.folderDrawable(style, folderChildPreviewIcons(folder.childKeys), folderCustomIconBitmap(folder.id))
    }

    /** Up to four preview icons for a folder's actual child keys. */
    private fun folderChildPreviewIcons(childKeys: List<String>): List<Drawable> =
        childKeys.take(4).mapNotNull { resolveMemberIcon(it) }

    /**
     * Resolves one child key to its preview Drawable — a fresh copy (not the shared list instance)
     * for an app so mutating preview bounds is safe and the icon-pack-resolved artwork is preserved,
     * or this same renderer (recursively) for a nested child folder.
     */
    private fun resolveMemberIcon(key: String): Drawable? = when {
        key.startsWith("app:") -> appIndex[key.removePrefix("app:")]
            ?.icon?.let { it.constantState?.newDrawable(resources)?.mutate() ?: it }
        key.startsWith("folder:") -> loadFolders().firstOrNull { it.id == key.removePrefix("folder:") }?.let { folderIconDrawable(it) }
        else -> null
    }

    private fun sidebladeSide(): String = prefs.getString("sideblade_side", "right") ?: "right"
    // Collapsed pill matches the widget sidebar activator: 24×110dp.
    private fun sidebladeHandleWidthDp(): Int = prefs.getInt("sideblade_handle_width_dp", 24).coerceIn(8, 200)
    private fun sidebladeHandleHeightDp(): Int = prefs.getInt("sideblade_handle_height_dp", 110).coerceIn(40, 720)
    private fun sidebladeTopDp(): Int = prefs.getInt("sideblade_top_dp", 160).coerceIn(0, 900)
    private fun sidebladeOpacity(): Int = prefs.getInt("sideblade_opacity", 170).coerceIn(45, 255)

    /** Surface color derived from the theme_surface pref so the Sideblade matches the launcher. */
    private fun surfaceColor(alpha: Int, lightness: Float): Int {
        val tint = prefs.getInt("theme_surface", 0xFF121212.toInt())
        if (tint == 0xFF000000.toInt()) return Color.argb(alpha, 0, 0, 0)
        val hsv = FloatArray(3)
        Color.colorToHSV(tint, hsv)
        val sat = minOf(hsv[1], 0.60f)
        val rgb = Color.HSVToColor(floatArrayOf(hsv[0], sat, lightness.coerceIn(0f, 1f)))
        return Color.argb(alpha, Color.red(rgb), Color.green(rgb), Color.blue(rgb))
    }

    private fun overlayParams(width: Int, height: Int, focusable: Boolean): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val flags = if (focusable) {
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        }
        return WindowManager.LayoutParams(width, height, type, flags, PixelFormat.TRANSLUCENT)
    }

    private fun findTaggedChild(view: View, tag: String): View? {
        if (view.tag == tag) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                // getChildAt can return null if the hierarchy is mutated mid-traversal — skip holes
                // instead of crashing.
                val child = view.getChildAt(i) ?: continue
                findTaggedChild(child, tag)?.let { return it }
            }
        }
        return null
    }

    private fun roundPanel(color: Int, radiusDp: Int): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        setStroke(dp(1), Color.argb(48, 255, 255, 255))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)

    private fun pxToDp(value: Int): Int = (value / resources.displayMetrics.density).toInt().coerceIn(0, 900)

    private fun typefaceForFont(id: String): Typeface? {
        if (fontTypefaceCache.containsKey(id)) return fontTypefaceCache[id]
        val font = fontLibraryStore.load().font(id)
        val value = font?.let {
            runCatching { Typeface.createFromFile(java.io.File(java.io.File(filesDir, "fonts"), it.fileName)) }.getOrNull()
        }
        fontTypefaceCache[id] = value
        return value
    }

    private fun globalTypeface(): Typeface {
        val library = fontLibraryStore.load()
        val resolved = FontResolution.resolve(null, null, library) { typefaceForFont(it) != null }
        return if (resolved.kind == ResolvedFontKind.IMPORTED) {
            typefaceForFont(resolved.fontId.orEmpty()) ?: Typeface.DEFAULT
        } else Typeface.DEFAULT
    }

    private fun applyGlobalTypeface(view: View) {
        val typeface = globalTypeface()
        fun apply(current: View) {
            if (current is TextView && current.typeface !== typeface) current.typeface = typeface
            if (current is ViewGroup) repeat(current.childCount) { apply(current.getChildAt(it)) }
        }
        apply(view)
    }

    private data class SidebladeApp(val label: String, val packageName: String, val component: ComponentName, val icon: android.graphics.drawable.Drawable, val stamp: Long = 0L)
    private data class SidebladeFolder(val id: String, val name: String, val childKeys: List<String>)
    private sealed class SidebladeItem(val title: String, val subtitle: String) {
        class App(val app: SidebladeApp) : SidebladeItem(app.label, app.packageName)
        class Folder(val folder: SidebladeFolder) : SidebladeItem(folder.name, "Folder · ${folder.childKeys.size} items")
    }
}
