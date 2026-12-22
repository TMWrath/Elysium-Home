package com.tmwrath.tmw

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import org.json.JSONArray
import java.io.File
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

internal data class Project(val name: String, val repo: String, val id: String)
internal val selfApp = Project("T.M. Wrath", "tmw-android", "com.tmwrath.tmw")
internal val catalog = listOf(
    selfApp,
    Project("Elysium Home", "Elysium-Home", "com.tmwrath.elysiumhome"),
    Project("EvoKB", "EvoKB", "com.tmwrath.evokb"),
    Project("Spire", "Spire", "com.tmwrath.spire")
)
internal data class Release(val project: Project, val version: String, val url: String, val digest: String, val size: Long, val published: String)

private fun versionKey(value: String): List<Long>? {
    val parts = value.trim().lowercase().removePrefix("v").substringBefore('+').removeSuffix("-lava").split('-', limit=2)
    val core = parts[0].split('.').map { it.toLongOrNull() ?: return null }
    if (core.size !in 1..4) return null
    val suffix = parts.getOrNull(1).orEmpty()
    val match = Regex("(alpha|beta|rc)[.-]?([0-9]*)").matchEntire(suffix)
    if (suffix.isNotEmpty() && match == null) return null
    return List(4) { core.getOrNull(it) ?: 0L } + listOf(
        listOf("alpha", "beta", "rc", "").indexOf(match?.groupValues?.get(1).orEmpty()).toLong(),
        match?.groupValues?.get(2)?.toLongOrNull() ?: 0L)
}
internal fun newer(remote: String, local: String): Boolean {
    val a = versionKey(remote) ?: return false
    val b = versionKey(local) ?: return false
    return a.indices.firstOrNull { a[it] != b[it] }?.let { a[it] > b[it] } ?: false
}
internal fun allowed(repo: String, url: String) =
    url.startsWith("https://github.com/TMWrath/$repo/releases/download/") && url.endsWith(".apk", true) &&
        !url.contains("..") && !url.substringAfterLast('/').contains("debug", true)
internal fun eligible(expected: String, actual: String, code: Long, installed: Long?, signed: Boolean) =
    expected == actual && signed && (installed == null || code > installed)

internal fun Context.installed(p: Project): PackageInfo? = try {
    packageManager.getPackageInfo(p.id, PackageManager.GET_SIGNATURES)
} catch (_: PackageManager.NameNotFoundException) { null }

private fun <T> fetch(url: String, read: (java.io.InputStream) -> T): T? {
    val conn = URL(url).openConnection() as HttpsURLConnection
    try {
        conn.connectTimeout = 12000
        conn.readTimeout = 30000
        conn.setRequestProperty("User-Agent", "TMWrath-Android")
        if (conn.responseCode == 404) return null
        check(conn.responseCode == 200 && conn.url.protocol == "https")
        return conn.inputStream.use(read)
    } finally { conn.disconnect() }
}

internal fun latest(p: Project): Release? {
    val rows = fetch("https://api.github.com/repos/TMWrath/${p.repo}/releases?per_page=30") {
        JSONArray(it.bufferedReader().readText())
    } ?: return null
    val candidates = mutableListOf<Release>()
    for (i in 0 until rows.length()) {
        val row = rows.getJSONObject(i)
        if (row.optBoolean("draft")) continue
        val assets = row.getJSONArray("assets")
        val choices = (0 until assets.length()).mapNotNull { j ->
            val asset = assets.getJSONObject(j)
            val url = asset.getString("browser_download_url")
            val hash = asset.optString("digest").removePrefix("sha256:")
            if (!allowed(p.repo,url) || !hash.matches(Regex("[a-f0-9]{64}"))) return@mapNotNull null
            val abi = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86").firstOrNull { url.substringAfterLast('/').contains(it,true) }
            if (abi != null && abi !in Build.SUPPORTED_ABIS) return@mapNotNull null
            Release(p, row.getString("tag_name"), url, hash, asset.getLong("size"), row.getString("published_at"))
        }
        choices.sortedByDescending { it.url.contains("universal",true) }.firstOrNull()?.let { candidates.add(it) }
    }
    return candidates.maxWithOrNull(Comparator { a,b -> when {
        newer(a.version,b.version) -> 1
        newer(b.version,a.version) -> -1
        else -> a.published.compareTo(b.published)
    } })
}

internal fun download(dir: File, r: Release, progress: (Int) -> Unit): File {
    require(allowed(r.project.repo,r.url) && r.size in 1..1_073_741_824L)
    dir.mkdirs()
    val temp = File.createTempFile("apk", ".part", dir)
    try {
        val md = MessageDigest.getInstance("SHA-256")
        var total = 0L
        var percent = -1
        fetch(r.url) { input ->
            temp.outputStream().use { output ->
                val buffer = ByteArray(65536)
                while (true) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedException()
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    check(total <= r.size)
                    output.write(buffer,0,n)
                    md.update(buffer,0,n)
                    val value = (total * 100 / r.size).toInt()
                    if (value != percent) { percent = value; progress(value) }
                }
            }
        }
        check(total == r.size && md.digest().joinToString("") { "%02x".format(it) } == r.digest)
        val dest = File(dir, "${r.project.repo}-${r.digest}.apk")
        check(temp.renameTo(dest))
        return dest
    } finally { temp.delete() }
}

internal fun Context.checkedApk(r: Release, progress: (Int) -> Unit): File {
    val dir = File(cacheDir,"releases")
    dir.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86400000L }?.forEach { it.delete() }
    val file = download(dir,r,progress)
    val info = checkNotNull(packageManager.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNATURES))
    val local = installed(r.project)
    val signatures = info.signatures.orEmpty()
    if (r.project == selfApp) {
        checkNotNull(local)
        check(!info.versionName.isNullOrBlank() && newer(info.versionName!!, local.versionName.orEmpty()))
        check(versionKey(info.versionName!!) == versionKey(r.version))
    }
    val signed = signatures.isNotEmpty() && (local == null || signatures.toSet() == local.signatures.orEmpty().toSet())
    check(info.applicationInfo?.minSdkVersion?.let { it <= Build.VERSION.SDK_INT } == true)
    check(eligible(r.project.id,info.packageName,PackageInfoCompat.getLongVersionCode(info),local?.let { PackageInfoCompat.getLongVersionCode(it) },signed))
    return file
}
