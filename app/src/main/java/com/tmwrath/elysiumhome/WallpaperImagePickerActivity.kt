package com.tmwrath.elysiumhome

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/** Legacy entry point redirects to Android/companion wallpaper selection. */
class WallpaperImagePickerActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        startActivity(Intent(this, NativeWallpaperActivity::class.java))
        finish()
    }
}
