package com.tmwrath.tmw

import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.widget.*
import org.json.JSONObject

/** The single editor, reachable from any launcher and Android's live-wallpaper settings. */
class WallpaperSettingsActivity : Activity() {
    private lateinit var store: WallpaperSettingsStore
    private lateinit var list: LinearLayout
    private var selected: BuiltInWallpaper? = null
    private var draft = mutableMapOf<String, Any>()
    private var draftPreview: WallpaperDraftPreview? = null
    private var galleryTab = "static"
    private var generation = 0
    private var uiTheme = WallpaperUiTheme()
    private var settingsScroll: ScrollView? = null
    private val themeWorker = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val themeHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var themeRequest = 0
    private var observingTheme = false
    private val themeObserver = object : android.database.ContentObserver(themeHandler) {
        override fun onChange(selfChange: Boolean) { refreshTheme() }
    }
    private var wallpaperColorListener: WallpaperManager.OnColorsChangedListener? = null
    private fun refreshTheme() {
        if (!observingTheme) return
        val request = ++themeRequest
        themeWorker.execute {
            val resolved = WallpaperUiTheme.load(this)
            runOnUiThread {
                if (observingTheme && request == themeRequest && resolved != uiTheme) {
                    uiTheme = resolved
                    val y = settingsScroll?.scrollY ?: 0
                    selected?.let { showDesign(it, false) } ?: showGallery()
                    settingsScroll?.post { settingsScroll?.scrollTo(0, y) }
                }
            }
        }
    }
    override fun onStart() {
        super.onStart()
        observingTheme = true
        runCatching { contentResolver.registerContentObserver(WallpaperUiTheme.URI, true, themeObserver) }
        if (android.os.Build.VERSION.SDK_INT >= 27) {
            wallpaperColorListener = WallpaperManager.OnColorsChangedListener { _, which ->
                if (which and WallpaperManager.FLAG_SYSTEM != 0) refreshTheme()
            }.also { WallpaperManager.getInstance(this).addOnColorsChangedListener(it, themeHandler) }
        }
        refreshTheme()
    }
    override fun onStop() {
        observingTheme = false
        themeRequest++
        contentResolver.unregisterContentObserver(themeObserver)
        if (android.os.Build.VERSION.SDK_INT >= 27) wallpaperColorListener?.let {
            WallpaperManager.getInstance(this).removeOnColorsChangedListener(it)
        }
        wallpaperColorListener = null
        super.onStop()
    }
    private val previews = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val pending by lazy { getSharedPreferences("wallpaper_pending",MODE_PRIVATE) }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        store = WallpaperSettingsStore(this)
        store.ensureDefault()
        galleryTab = state?.getString("gallery_tab") ?: "static"
        val restored = state?.getString("design")?.let { id -> store.designs.firstOrNull { it.drawableName == id } }
        if (restored != null) {
            val json = JSONObject(state.getString("draft") ?: "{}")
            draft = json.keys().asSequence().associateWith { json.get(it) }.toMutableMap()
            showDesign(restored, false)
        } else showGallery()
    }
    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("gallery_tab", galleryTab)
        selected?.let { out.putString("design",it.drawableName); out.putString("draft",JSONObject(draft).toString()) }
    }
    override fun onDestroy() { generation++; previews.shutdownNow(); themeWorker.shutdownNow(); super.onDestroy() }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun panel(color: Int = uiTheme.softPanel, radius: Int = 18) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), uiTheme.stroke)
    }
    private fun page(title: String) {
        generation++
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18),dp(34),dp(18),dp(18))
            setBackgroundColor(uiTheme.overlay)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0,0,0,dp(14))
        }
        header.addView(TextView(this).apply {
            text = if (selected == null) "T.M. Wrath" else title
            setTextColor(uiTheme.accent); textSize = 30f
            typeface = android.graphics.Typeface.create("sans-serif-light",android.graphics.Typeface.NORMAL)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        },LinearLayout.LayoutParams(0,dp(54),1f))
        header.addView(TextView(this).apply {
            text = if(selected == null) "Done" else "Back"
            contentDescription = text
            textSize = 13f; setTextColor(uiTheme.text)
            gravity = android.view.Gravity.CENTER
            background = panel(if (selected == null) uiTheme.primaryPanel else uiTheme.panel, 16); isClickable = true; isFocusable = true
            setOnClickListener { if(selected == null) finish() else showGallery() }
        },LinearLayout.LayoutParams(dp(112),dp(46)).apply { marginStart = dp(8) })
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8),dp(8),dp(8),dp(8))
        }
        val scroll = ScrollView(this).apply { addView(list); isVerticalScrollBarEnabled = false }
        settingsScroll = scroll
        root.addView(header,LinearLayout.LayoutParams(-1,-2))
        if (selected == null) {
            val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            listOf("static" to "Static", "animated" to "Animated", "tiles" to "Tiles").forEach { (key, title) ->
                tabs.addView(TextView(this).apply {
                    text = title
                    textSize = 16f
                    gravity = android.view.Gravity.CENTER
                    isSelected = galleryTab == key
                    setTextColor(if (isSelected) uiTheme.accent else uiTheme.muted)
                    background = panel(if (galleryTab == key) uiTheme.panel else uiTheme.softPanel)
                    isClickable = true; isFocusable = true
                    setOnClickListener { if (galleryTab != key) { galleryTab = key; showGallery() } }
                }, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                    marginStart = dp(4); marginEnd = dp(4); bottomMargin = dp(12)
                })
            }
            root.addView(tabs, LinearLayout.LayoutParams(-1, -2))
        }
        root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root)
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                androidx.core.view.WindowInsetsCompat.Type.displayCutout())
            v.setPadding(dp(18)+bars.left,dp(34)+bars.top,dp(18)+bars.right,dp(18)+bars.bottom)
            insets
        }
        androidx.core.view.ViewCompat.requestApplyInsets(root)
    }
    private fun label(value: String, size: Float = 15f) {
        val section = size >= 20f
        list.addView(TextView(this).apply {
            text = value; textSize = if(section) 13f else 12f
            setTextColor(if(section) uiTheme.accent else uiTheme.muted)
            if(section) letterSpacing = 0.08f
            setPadding(dp(8),dp(if(section) 14 else 8),dp(8),dp(if(section) 6 else 12))
        })
    }
    private fun button(value: CharSequence, action: () -> Unit) {
        list.addView(TextView(this).apply {
            text = value; textSize = 16f; setTextColor(uiTheme.text)
            minHeight = dp(52); gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(14),dp(12),dp(14),dp(12))
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x22ffffff),panel(),null)
            isClickable = true; isFocusable = true
            setOnClickListener { action() }
        },LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = dp(8) })
    }
    private fun toast(value: String) = Toast.makeText(this,value,Toast.LENGTH_LONG).show()
    private fun gridCell(item: BuiltInWallpaper): android.view.View {
        val cell = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = item.title
            background = panel()
            clipToOutline = true
            isClickable = true; isFocusable = true
            setOnClickListener { showDesign(item) }
        }
        cell.addView(image, LinearLayout.LayoutParams(-1, dp(150)))
        cell.addView(TextView(this).apply {
            text = item.title + if(store.active.getString("design_id",null) == item.drawableName) " · Selected" else ""
            textSize = 13f; setTextColor(uiTheme.text)
            gravity = android.view.Gravity.CENTER
            setPadding(dp(6),dp(8),dp(6),dp(8))
            isClickable = true; isFocusable = true
            setOnClickListener { showDesign(item) }
        }, LinearLayout.LayoutParams(-1, -2))
        val ticket = generation
        val id = resources.getIdentifier(item.drawableName,"drawable",packageName)
        if (id != 0) previews.execute {
            val bitmap = BitmapFactory.decodeResource(resources,id,BitmapFactory.Options().apply { inSampleSize = 4 })
            runOnUiThread { if(ticket == generation && !isDestroyed) image.setImageBitmap(bitmap) else bitmap?.recycle() }
        }
        return cell
    }
    private fun showGallery() {
        selected = null
        page("T.M. Wrath")
        val active = WallpaperManager.getInstance(this).wallpaperInfo?.packageName == packageName
        label(if(active) "Active on this device" else "Works with any launcher. Android will ask before applying it.")
        label(when {
            uiTheme.linked && uiTheme.colorMatch -> "Theme · Elysium Home / Color Match"
            uiTheme.linked -> "Theme · Elysium Home"
            else -> "Theme · Elysium neutral. Install the updated Home to follow its colors."
        })
        val sections = when (galleryTab) {
            "animated" -> listOf("Live designs" to WallpaperGalleryCatalog.animated)
            "tiles" -> listOf("Patterns" to WallpaperGalleryCatalog.tiles)
            else -> listOf("Artwork" to WallpaperGalleryCatalog.presets)
        }
        sections.forEach { (heading,items) ->
            label(heading,23f)
            var row: LinearLayout? = null
            items.forEachIndexed { index, item ->
                if (index % 2 == 0) {
                    row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
                }
                row?.addView(gridCell(item), LinearLayout.LayoutParams(0, -2, 1f).apply {
                    marginEnd = if (index % 2 == 0) dp(8) else 0
                })
            }
        }
    }
    private fun showDesign(item: BuiltInWallpaper, reload: Boolean = true) {
        selected = item
        if(reload) draft = store.values(item).toMutableMap()
        page(item.title)
        draftPreview = WallpaperDraftPreview(this, item) { draft }.apply {
            contentDescription = "Wallpaper result preview"
            background = panel(); clipToOutline = true
        }
        val metrics = resources.displayMetrics
        val previewHeight = dp(300)
        val previewWidth = (previewHeight.toFloat() * metrics.widthPixels / metrics.heightPixels).toInt()
        list.addView(draftPreview, LinearLayout.LayoutParams(previewWidth, previewHeight).apply {
            gravity = android.view.Gravity.CENTER_HORIZONTAL; bottomMargin = dp(12)
        })
        item.description?.let { label(it) }
        label("Live result preview. Changes appear here without changing your applied wallpaper.")
        label("Appearance",22f)
        if(item.animatedRenderer != null) {
            label("Accent color")
            ThemeAccentPalette.colors.forEach { color ->
                val hex = Integer.toHexString(color).takeLast(6).uppercase()
                val selected = draft["theme_accent"] == color
                val labelText = SpannableString("●  #$hex${if (selected) " · Selected" else ""}")
                labelText.setSpan(ForegroundColorSpan(color), 0, 1, 0)
                button(labelText) {
                    draft["theme_accent"] = color
                    showDesign(item, false)
                }
            }
        } else if(item.lockedDrawableName == null) {
            slider("Zoom", "wallpaper_zoom_percent",100,200)
            slider("Horizontal position", "wallpaper_horizontal_position",0,100)
            val tiled = draft["wallpaper_tile"] == true
            button(if(tiled) "Tiling: on" else "Tiling: off") { draft["wallpaper_tile"] = !tiled; showDesign(item,false) }
            if(tiled) {
                label("Portrait grid",20f)
                slider("Columns","wallpaper_tile_portrait_columns",1,8); slider("Rows","wallpaper_tile_portrait_rows",1,8)
                label("Landscape grid",20f)
                slider("Columns","wallpaper_tile_landscape_columns",1,8); slider("Rows","wallpaper_tile_landscape_rows",1,8)
            }
        } else label("Lock-aware design: illuminated at home, dark on the lock screen. Android controls which screens receive this wallpaper.")
        button("Reset this design's draft") { draft = store.defaults(item).toMutableMap(); showDesign(item,false) }
        button("Save design settings") {
            store.save(item.drawableName,draft)
            if(store.active.getString("design_id",null) == item.drawableName) store.select(draft)
            toast("Settings saved" )
        }
        button("Preview and apply with Android") { beginPreview() }
    }
    private fun slider(title: String, key: String, min: Int, max: Int) {
        val value = (draft[key] as? Int ?: min).coerceIn(min,max)
        val text = TextView(this).apply { setTextColor(uiTheme.text); textSize = 16f; this.text = "$title: $value" }; list.addView(text)
        list.addView(SeekBar(this).apply {
            this.max = max-min; progress = value-min; contentDescription = title
            val tint = android.content.res.ColorStateList.valueOf(uiTheme.accent)
            progressTintList = tint; thumbTintList = tint
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.argb(60,255,255,255))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(v: SeekBar?, progress: Int, fromUser: Boolean) { if(fromUser) { draft[key]=progress+min; text.text="$title: ${progress+min}"; draftPreview?.invalidate() } }
                override fun onStartTrackingTouch(v: SeekBar?) {}
                override fun onStopTrackingTouch(v: SeekBar?) {}
            })
        })
    }
    private fun beginPreview() {
        WallpaperSettingsStore.replace(pending,draft)
        try { startActivityForResult(Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,ComponentName(this,ElysiumWallpaperService::class.java)),31) }
        catch (_: Exception) { pending.edit().clear().commit(); toast("This device does not provide a live wallpaper preview.") }
    }
    @Deprecated("Legacy Activity result bridge")
    override fun onActivityResult(requestCode: Int,resultCode: Int,data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode != 31) return
        if(resultCode == RESULT_OK && pending.contains("wallpaper_source_kind")) {
            val values = pending.all.filterValues { it != null }.mapValues { it.value!! }
            store.select(values)
            (values["design_id"] as? String)?.let { store.save(it,values) }
            toast("Wallpaper applied")
        }
        pending.edit().clear().commit()
    }
}
