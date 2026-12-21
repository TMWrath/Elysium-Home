package com.tmwrath.elysiumhome

import android.app.Activity
import android.app.AlertDialog
import android.app.WallpaperInfo
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.service.wallpaper.WallpaperService
import android.widget.*

/** Launcher-side system wallpaper hub. Never installs or restores a wallpaper on resume. */
class NativeWallpaperActivity : Activity() {
    private lateinit var list: LinearLayout
    private val wallpaperPackage = "com.tmwrath.tmw"
    override fun onCreate(state: Bundle?) { super.onCreate(state); showHub() }
    override fun onResume() { super.onResume(); showHub() }
    private fun showHub() {
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24); setBackgroundColor(Color.BLACK) }
        val scroll = ScrollView(this).apply { addView(list) }
        setContentView(scroll)
        scroll.setOnApplyWindowInsetsListener { v, i -> v.setPadding(i.systemWindowInsetLeft, i.systemWindowInsetTop, i.systemWindowInsetRight, i.systemWindowInsetBottom); i }
        row("‹ Back") { finish() }
        label("Wallpaper", 28f)
        label("Android owns your wallpaper. Elysium respects changes made in other apps.")
        row("Choose image") {
            launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { type = "image/*"; addCategory(Intent.CATEGORY_OPENABLE); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }, 21)
        }
        row("Android wallpaper picker") { launch(Intent(Intent.ACTION_SET_WALLPAPER)) }
        label("T.M. Wrath", 23f)
        val installed = runCatching { packageManager.getApplicationInfo(wallpaperPackage, 0) }.isSuccess
        val current = WallpaperManager.getInstance(this).wallpaperInfo
        label(if (!installed) "Not installed — Elysium Home works without it." else if (current?.packageName == wallpaperPackage) "Installed · active" else "Installed · not active")
        if (installed) row("Designs and settings") {
            launch(Intent().setComponent(ComponentName(wallpaperPackage, "$wallpaperPackage.WallpaperSettingsActivity")))
        } else label("Install the companion T.M. Wrath APK, then return here. It is not published in an app store yet.")
        label("Installed live wallpapers", 23f)
        @Suppress("DEPRECATION")
        val installedWallpapers = packageManager.queryIntentServices(Intent(WallpaperService.SERVICE_INTERFACE), android.content.pm.PackageManager.GET_META_DATA)
            .mapNotNull { runCatching { WallpaperInfo(this, it) }.getOrNull() }
            .sortedBy { it.loadLabel(packageManager).toString().lowercase() }
        if (installedWallpapers.isEmpty()) label("No live wallpapers available. You can also try Android's picker above.")
        installedWallpapers.forEach { info ->
            val name = info.loadLabel(packageManager).toString()
            row(name + if (info.component == current?.component) " · Active" else "") {
                launch(Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, info.component))
            }
            info.settingsActivity?.let { settings -> row("$name settings") { launch(Intent().setComponent(ComponentName(info.packageName, settings))) } }
        }
    }
    private fun label(value: String, size: Float = 15f) { list.addView(TextView(this).apply { text = value; textSize = size; setTextColor(Color.LTGRAY); setPadding(8,24,8,16) }) }
    private fun row(value: String, action: () -> Unit) { list.addView(Button(this).apply { text = value; isAllCaps = false; setTextColor(Color.WHITE); minHeight = 64; background = GradientDrawable().apply { setColor(0xff101010.toInt()); cornerRadius = 18f; setStroke(1,Color.GRAY) }; setOnClickListener { action() } }, LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = 12 }) }
    private fun launch(intent: Intent, request: Int? = null) {
        try { if (request == null) startActivity(intent) else startActivityForResult(intent,request) }
        catch (_: Exception) { Toast.makeText(this,"This device does not provide that wallpaper action.",Toast.LENGTH_LONG).show() }
    }
    @Deprecated("Legacy Activity result bridge")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (requestCode != 21 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        // Android's crop activity owns placement and Home/Lock choices where available.
        val manager = WallpaperManager.getInstance(this)
        val crop = runCatching { manager.getCropAndSetWallpaperIntent(uri) }.getOrNull()
        if (crop != null && crop.resolveActivity(packageManager) != null) { launch(crop); return }
        AlertDialog.Builder(this).setTitle("Apply image to")
            .setItems(arrayOf("Home screen", "Lock screen", "Home and lock")) { _, index ->
                val flags = intArrayOf(WallpaperManager.FLAG_SYSTEM,WallpaperManager.FLAG_LOCK,WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK)[index]
                Thread {
                    val ok = runCatching { contentResolver.openInputStream(uri)?.use { manager.setStream(it,null,true,flags) } ?: error("Image unavailable") }.isSuccess
                    runOnUiThread { Toast.makeText(this,if(ok) "Wallpaper applied" else "Could not apply image",Toast.LENGTH_LONG).show() }
                }.start()
            }.setNegativeButton("Cancel",null).show()
    }
}
