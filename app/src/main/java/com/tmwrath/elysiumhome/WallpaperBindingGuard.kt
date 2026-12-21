package com.tmwrath.elysiumhome

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.display.DisplayManager
import android.net.Uri
import android.app.WallpaperManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Display
import androidx.core.app.NotificationCompat
import com.tmwrath.elysiumhome.demo.DemoCatalog
import com.tmwrath.elysiumhome.workspaces.SharedPreferencesWorkspaceRepository

/**
 * Reclaims the wallpaper the system loses whenever this package is replaced.
 *
 * Device evidence (Pixel 10 Pro Fold, 2026-08-22): every APK update cleared the live binding
 * (`dumpsys wallpaper` showed mWallpaperComponent reverted to SystemUI ImageWallpaper with
 * mBindSource=SET_LIVE_TO_CLEAR) and the static bitmap behind a live selection is black, so
 * Home stayed black after every update until the user re-selected the wallpaper. Android
 * offers no third-party API to silently re-adopt a live wallpaper component, so this guard
 * does the next best thing the instant the update lands: it re-commits the selected artwork
 * as a static wallpaper (visually identical for still images) and posts one notification
 * whose tap re-opens the canonical live activation flow from MainActivity.
 */
class WallpaperBindingGuardReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        // goAsync(): the notification decision is deferred a few seconds so the system's
        // own PACKAGE_UPDATE_FINISHED rebind can land first; this keeps the process alive
        // across that window without holding any wake lock.
        val pending = goAsync()
        WallpaperBindingGuard.restoreAfterPackageUpdate(context) { pending.finish() }
    }
}

object WallpaperBindingGuard {
    /** MainActivity intent extra set by the restore notification. */
    const val RESTORE_LIVE_EXTRA = "restore_live_wallpaper"

    private const val CHANNEL_ID = "wallpaper_binding_restore"
    private const val NOTIFICATION_ID = 4101

    /** How long to wait after a package replace before deciding whether to alert. */
    private const val NOTIFY_DECISION_DELAY_MS = 3000L

    fun elysiumComponent(context: Context): ComponentName =
        ComponentName(context, ElysiumWallpaperService::class.java)

    fun liveBindingActive(context: Context): Boolean =
        WallpaperManager.getInstance(context).wallpaperInfo?.component == elysiumComponent(context)

    fun restoreAfterPackageUpdate(context: Context, onComplete: (() -> Unit)? = null) {
        val manager = WallpaperManager.getInstance(context)
        if (manager.wallpaperInfo != null) {
            // Either the live binding survived this update (observed as the system's
            // PACKAGE_UPDATE_FINISHED rebind landing before this broadcast), or another
            // live wallpaper is active as a deliberate user choice. Never overwrite either.
            onComplete?.invoke()
            return
        }
        val appContext = context.applicationContext
        if (externalWallpaperChosen(appContext)) {
            // The user deliberately moved to a non-Elysium wallpaper; never overwrite it
            // and never nag about restoring the Elysium engine.
            onComplete?.invoke()
            return
        }
        val uri = selectedHomeUri(appContext)
        if (uri != null) restoreStaticWallpaper(appContext, manager, uri)
        // No decodable artwork (for example EdenAura is purely shader-driven) can only mean
        // the notification path — and so does a successful static restore, because the live
        // engine is still what the user actually chose. But the system occasionally re-binds
        // the live component moments after the replace, so decide the notification only
        // after that settles; a self-healing update must never raise a false alarm. The
        // launcher's Home chip is the notification-independent backstop if this post is lost.
        Handler(Looper.getMainLooper()).postDelayed({
            try {
                if (
                    WallpaperManager.getInstance(appContext).wallpaperInfo == null &&
                    !externalWallpaperChosen(appContext)
                ) {
                    notifyLiveRestore(appContext)
                }
            } finally {
                onComplete?.invoke()
            }
        }, NOTIFY_DECISION_DELAY_MS)
    }

    /**
     * True when no live wallpaper is bound at all but an Elysium wallpaper selection exists
     * (artwork URI, demo showcase, or animated preset) — and only when the package has actually
     * been replaced since install. This is the "update broke the binding" state: Elysium always
     * renders through its live engine, so a null wallpaperInfo with a stored selection means the
     * engine is missing, while a foreign live wallpaper component is a deliberate user choice that
     * must be left alone. A fresh install ships a seeded selection with no live binding ever
     * established, so without the update check every first launch looked like a stranded engine
     * and showed the restore chip over the intro.
     */
    fun liveEngineMissingWithSelection(context: Context): Boolean {
        val rawPrefs = context.getSharedPreferences("elysium_home", Context.MODE_PRIVATE)
        val hasSelection = selectedHomeUri(context) != null ||
            rawPrefs.getString("wallpaper_source_kind", null) != null
        return WallpaperRecoveryPolicy.shouldOfferLiveRestore(
            liveBindingActive = WallpaperManager.getInstance(context).wallpaperInfo != null,
            packageUpdated = packageHasUpdatedSinceInstall(context),
            // A deliberate non-Elysium choice (system picker or third-party live wallpaper) opts
            // the user out of Elysium engine restores until they pick Elysium art again.
            externalWallpaperChosen = rawPrefs.getBoolean("external_wallpaper_chosen", false),
            hasStoredSelection = hasSelection,
        )
    }

    /** Only a package replace can strand a previously bound engine; fresh installs never qualify. */
    @Suppress("DEPRECATION")
    private fun packageHasUpdatedSinceInstall(context: Context): Boolean = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        WallpaperRecoveryPolicy.packageHasUpdatedSinceInstall(info.firstInstallTime, info.lastUpdateTime)
    }.getOrDefault(false)

    /** Mirrors the engine's reloadSource() selection: demo showcase first, then stored prefs. */
    private fun selectedHomeUri(context: Context): String? {
        val rawPrefs = context.getSharedPreferences("elysium_home", Context.MODE_PRIVATE)
        val repository = SharedPreferencesWorkspaceRepository(rawPrefs)
        if (repository.isDemoActive()) return DemoCatalog.current().wallpaper.homeUri
        return repository.preferences().getString(WallpaperTargetPolicy.HOME_URI_KEY, null)
    }

    /** True when the user deliberately chose a non-Elysium wallpaper via the System tab. */
    private fun externalWallpaperChosen(context: Context): Boolean =
        context.getSharedPreferences("elysium_home", Context.MODE_PRIVATE)
            .getBoolean("external_wallpaper_chosen", false)

    private fun restoreStaticWallpaper(context: Context, manager: WallpaperManager, uriText: String): Boolean {
        val bitmap = decodeSampled(context, uriText) ?: return false
        // The pre-update binding served Home and Lock from one engine (mSystemWasBoth=true),
        // so commit the artwork to both flags; either surface the system shows next is correct.
        val committed = runCatching {
            manager.setBitmap(bitmap, null, true, WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK)
        }.isSuccess
        bitmap.recycle()
        // Notification decision is deferred to the post-settle re-check in
        // restoreAfterPackageUpdate(); a static commit alone is not proof the live
        // engine is still wanted-missing once the system finishes settling.
        return committed
    }

    /** Same bounds-then-sample decode the live engine uses, sized to the physical display. */
    private fun decodeSampled(context: Context, uriText: String): Bitmap? = runCatching {
        val uri = Uri.parse(uriText)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val real = DisplayMetrics()
        val display = (context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
            .getDisplay(Display.DEFAULT_DISPLAY)
        display?.getRealMetrics(real)
        val metrics = if (real.widthPixels > 0 && real.heightPixels > 0) real else context.resources.displayMetrics
        // Matches ElysiumWallpaperService.WALLPAPER_MAX_SCALE (private there).
        val targetWidth = (metrics.widthPixels * 1.1f).toInt()
        val targetHeight = (metrics.heightPixels * 1.1f).toInt()
        context.contentResolver.openInputStream(uri)?.use { stream ->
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

    private fun notifyLiveRestore(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Wallpaper restore",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Alerts when a system update disabled the Elysium live wallpaper"
                }
            )
        }
        val tapIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(RESTORE_LIVE_EXTRA, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        manager.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Elysium wallpaper update")
                .setContentText("The update disabled the live wallpaper. Tap to restore it.")
                .setContentIntent(tapIntent)
                .setAutoCancel(true)
                .build()
        )
    }
}
