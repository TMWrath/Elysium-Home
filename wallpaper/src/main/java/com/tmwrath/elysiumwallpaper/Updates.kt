package com.tmwrath.tmw

import android.app.*
import android.app.job.*
import android.content.*
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.View
import android.widget.*
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import java.util.concurrent.Executors

private const val JOB = 42017
private const val CHANNEL = "project_updates"
private val Context.prefs get() = getSharedPreferences("project_updates", Context.MODE_PRIVATE)
private fun Context.onlinePermission() = checkSelfPermission(android.Manifest.permission.INTERNET) == android.content.pm.PackageManager.PERMISSION_GRANTED
private fun Context.alertsAllowed(): Boolean {
    val manager = getSystemService(NotificationManager::class.java)
    if (Build.VERSION.SDK_INT >= 26) {
        manager.createNotificationChannel(NotificationChannel(CHANNEL,"App updates", NotificationManager.IMPORTANCE_DEFAULT))
        if (manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return false
    }
    return NotificationManagerCompat.from(this).areNotificationsEnabled()
}

class UpdateJob : JobService() {
    private var worker: Thread? = null
    override fun onStartJob(params: JobParameters): Boolean {
        worker = Thread {
            try {
                for (p in catalog) {
                    if (Thread.currentThread().isInterrupted || !onlinePermission() || !prefs.getBoolean("enabled",false) || !alertsAllowed()) break
                    val local = installed(p)?.versionName ?: continue
                    val release = runCatching { latest(p) }.getOrNull() ?: continue
                    if (!newer(release.version,local) || prefs.getString(p.id,null) == release.digest) continue
                    if (Thread.currentThread().isInterrupted || !prefs.getBoolean("enabled",false)) break
                    val open = PendingIntent.getActivity(this,p.id.hashCode(),Intent(this,if (p == selfApp) AppUpdatesActivity::class.java else UpdateActivity::class.java)
                        .putExtra("project",p.id),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                    val notification = NotificationCompat.Builder(this,CHANNEL)
                        .setSmallIcon(android.R.drawable.stat_sys_download_done)
                        .setContentTitle("${p.name} update available")
                        .setContentText("$local → ${release.version} · Tap to review")
                        .setAutoCancel(true).setContentIntent(open).build()
                    runCatching {
                        getSystemService(NotificationManager::class.java).notify(p.id.hashCode(),notification)
                        prefs.edit().putString(p.id,release.digest).apply()
                    }
                }
            } finally { if (!Thread.currentThread().isInterrupted) jobFinished(params,false) }
        }.apply { start() }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean { worker?.interrupt(); return true }
}

open class UpdateHost : Activity() {
    private val pool = Executors.newFixedThreadPool(3)
    private val rows = mutableMapOf<Project,Pair<TextView,Button>>()
    private var busy: Project? = null
    private var resumed = false
    private var permissionFor: Release? = null
    private var alerts: Button? = null
    private var generation = 0
    private fun dpForUpdates(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun button() = Button(this).apply {
        isAllCaps = false
        setTextColor(0xffededf1.toInt())
        textSize = 16f
        typeface = android.graphics.Typeface.SERIF
        minHeight = dpForUpdates(48)
        setBackgroundColor(0xff252529.toInt())
    }
    private fun requestNetwork() {
        if (shouldShowRequestPermissionRationale(android.Manifest.permission.INTERNET)) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName")))
        } else requestPermissions(arrayOf(android.Manifest.permission.INTERNET),44)
    }
    protected fun addAlerts(parent: LinearLayout) {
        alerts = button().also { b ->
            b.setOnClickListener {
                if (!onlinePermission() && !prefs.getBoolean("enabled",false)) requestNetwork()
                else if (prefs.getBoolean("enabled",false)) changeAlerts(false)
                else if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),42)
                else changeAlerts(true)
            }
            parent.addView(b,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = dpForUpdates(16) })
        }
    }
    private fun alertLabel() {
        alerts?.text = if (prefs.getBoolean("enabled",false)) {
            if (alertsAllowed()) "Update notifications: On" else "Notifications blocked · Turn off checks"
        } else if (!onlinePermission()) "Allow network access" else "Enable update notifications"
    }
    private fun changeAlerts(enable: Boolean) {
        val scheduler = getSystemService(JobScheduler::class.java)
        val allowed = enable && onlinePermission() && alertsAllowed()
        val active = allowed && runCatching {
            scheduler.schedule(JobInfo.Builder(JOB,ComponentName(this,UpdateJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true)
                .setPeriodic(6 * 60 * 60 * 1000L).build()) == JobScheduler.RESULT_SUCCESS
        }.getOrDefault(false)
        if (!active) {
            runCatching { scheduler.cancel(JOB) }
            catalog.forEach { getSystemService(NotificationManager::class.java).cancel(it.id.hashCode()) }
            if (enable) Toast.makeText(this, if (allowed) "Android couldn’t schedule checks. You can still check manually."
                else "Allow network and notifications in Android settings.",Toast.LENGTH_LONG).show()
        }
        prefs.edit().putBoolean("enabled",active).apply()
        alertLabel()
    }
    override fun onRequestPermissionsResult(requestCode: Int,permissions: Array<out String>,results: IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,results)
        if (requestCode == 42) changeAlerts(true)
        if (requestCode == 44 && !onlinePermission()) {
            Toast.makeText(this,"Open App info → Permissions → Network to allow update checks.",Toast.LENGTH_LONG).show()
        }
    }
    internal fun addRelease(parent: LinearLayout,p: Project) {
        val status = TextView(this).apply {
            setTextColor(0xffc2c2cc.toInt()); textSize = 15f
            setPadding(0,0,0,dpForUpdates(12))
        }
        val action = button().apply { visibility = View.GONE }
        rows[p] = status to action
        parent.addView(status,-1,-2)
        parent.addView(action,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = dpForUpdates(18) })
    }
    override fun onResume() {
        super.onResume(); resumed = true; alertLabel()
        if (busy == null) refresh()
    }
    override fun onPause() { resumed = false; super.onPause() }
    override fun onDestroy() { generation++; pool.shutdownNow(); super.onDestroy() }
    private fun refresh() {
        val ticket = ++generation
        rows.forEach { (p, views) ->
            val (status, action) = views
            val current = installed(p)
            val local = current?.versionName
            val prefix = local?.let { "Installed $it  ·  " }.orEmpty()
            if (!onlinePermission()) {
                status.text = prefix + "Network access is off"
                action.visibility = View.VISIBLE
                action.text = "Network settings"
                action.setOnClickListener { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName"))) }
                return@forEach
            }
            status.text = prefix + "Checking GitHub…"
            action.visibility = View.GONE
            pool.execute {
                val result = runCatching { latest(p) }
                runOnUiThread {
                    if (ticket != generation || isFinishing || isDestroyed) return@runOnUiThread
                    val release = result.getOrNull()
                    fun offer(title: String, click: () -> Unit) {
                        action.text = title; action.visibility = View.VISIBLE
                        action.isEnabled = busy == null
                        action.setOnClickListener { if (busy == null) click() }
                    }
                    when {
                        result.isFailure -> {
                            status.text = prefix + "Couldn’t check GitHub"
                            offer("Retry") { refresh() }
                        }
                        release == null -> {
                            status.text = prefix + "No public APK available"
                            if (p == selfApp) offer("Check again") { refresh() }
                        }
                        current == null || newer(release.version,local.orEmpty()) -> {
                            status.text = prefix + "GitHub ${release.version}"
                            offer(if (current == null) "Install" else "Install update") { install(release) }
                        }
                        p == selfApp -> {
                            status.text = "Installed $local\nGitHub ${release.version}\n\nNo newer version available."
                            offer("Check again") { refresh() }
                        }
                        else -> status.text = prefix + "GitHub ${release.version} · No newer version detected"
                    }
                }
            }
        }
    }
    private fun install(r: Release) {
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            permissionFor = r
            runCatching { startActivityForResult(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:$packageName")),43) }
                .onFailure { permissionFor = null; Toast.makeText(this,"Allow installs from this app in Android settings.",Toast.LENGTH_LONG).show() }
            return
        }
        busy = r.project
        rows.values.forEach { it.second.isEnabled = false }
        val (status,button) = rows.getValue(r.project)
        button.text = "Downloading…"
        pool.execute {
            val result = runCatching { checkedApk(r) { percent -> runOnUiThread { button.text = if (percent == 100) "Verifying…" else "Downloading $percent%" } } }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                busy = null
                rows.values.forEach { it.second.isEnabled = true }
                button.text = "Retry installation"
                if (!resumed) { status.text = "Return to install"; return@runOnUiThread }
                runCatching {
                    val uri = FileProvider.getUriForFile(this,"$packageName.updates",result.getOrThrow())
                    startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                }.onFailure { status.text = "Install stopped. Check the connection, Android version and app signature." }
            }
        }
    }
    override fun onActivityResult(requestCode: Int,resultCode: Int,data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (requestCode != 43) return
        val release = permissionFor ?: return
        permissionFor = null
        if (Build.VERSION.SDK_INT >= 26 && packageManager.canRequestPackageInstalls()) install(release)
        else Toast.makeText(this,"Installation permission not granted.",Toast.LENGTH_SHORT).show()
    }
}

class UpdateActivity : UpdateHost() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val p = catalog.firstOrNull { it.id == intent.getStringExtra("project") } ?: run { finish(); return }
        val gap = (resources.displayMetrics.density * 24).toInt()
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(gap,gap,gap,gap)
            addView(TextView(context).apply {
                text = "${p.name} updates"; textSize = 26f; typeface = android.graphics.Typeface.SERIF
                setTextColor(android.graphics.Color.WHITE); setPadding(0,0,0,gap)
            })
        }
        addRelease(page,p)
        addAlerts(page)
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; setBackgroundColor(0xff101012.toInt()); addView(page) })
    }
}
