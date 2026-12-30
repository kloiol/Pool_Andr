package com.minimalpool.updater

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import com.minimalpool.BuildConfig
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

object GitHubUpdater {

    private const val LATEST_RELEASE_API = "https://api.github.com/repos/kloiol/Pool_Andr/releases/latest"

    fun checkForUpdate(activity: Activity) {
        thread {
            try {
                val url = URL(LATEST_RELEASE_API)
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "MinimalPool-Android")
                    connectTimeout = 8000
                    readTimeout = 8000
                }

                if (conn.responseCode != 200) {
                    conn.disconnect()
                    return@thread
                }

                val responseText = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()

                val json = JSONObject(responseText)
                val latestTag = json.optString("tag_name", "").trim()
                if (latestTag.isEmpty()) return@thread

                val currentVersion = BuildConfig.VERSION_NAME.trim()
                if (!isNewerVersion(latestTag, currentVersion)) return@thread

                // Find .apk asset download URL
                val assets = json.optJSONArray("assets") ?: return@thread
                var apkUrl: String? = null
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name", "")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url", null)
                        break
                    }
                }
                if (apkUrl.isNullOrEmpty()) return@thread

                val downloadUrl = apkUrl
                activity.runOnUiThread {
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    AlertDialog.Builder(activity)
                        .setTitle("Update Available ($latestTag)")
                        .setMessage("A newer version ($latestTag) is available on GitHub. Your current version is $currentVersion. Download and install now?")
                        .setPositiveButton("Update") { _, _ ->
                            downloadAndInstallApk(activity, downloadUrl, latestTag)
                        }
                        .setNegativeButton("Later", null)
                        .show()
                }
            } catch (_: Exception) {
                // Fail silently if offline or rate-limited
            }
        }
    }

    /**
     * Compares version strings like "V2.10" vs "V2.2" or "V1.5" vs "V2.0".
     */
    private fun isNewerVersion(latest: String, current: String): Boolean {
        val latestParts = parseVersionNumbers(latest)
        val currentParts = parseVersionNumbers(current)
        val maxLen = maxOf(latestParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val l = latestParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (l > c) return true
            if (l < c) return false
        }
        return false
    }

    private fun parseVersionNumbers(v: String): List<Int> {
        val cleaned = v.removePrefix("V").removePrefix("v")
        return cleaned.split(".").map { it.filter { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
    }

    private fun downloadAndInstallApk(activity: Activity, apkUrl: String, tag: String) {
        Toast.makeText(activity, "Downloading $tag...", Toast.LENGTH_SHORT).show()
        thread {
            try {
                val updatesDir = File(activity.cacheDir, "updates").apply { mkdirs() }
                val apkFile = File(updatesDir, "MinimalPool_$tag.apk")

                val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 15000
                    readTimeout = 30000
                }
                conn.inputStream.use { input ->
                    FileOutputStream(apkFile).use { output ->
                        input.copyTo(output)
                    }
                }
                conn.disconnect()

                val apkUri = FileProvider.getUriForFile(
                    activity,
                    "${activity.packageName}.fileprovider",
                    apkFile
                )

                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(apkUri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }

                activity.runOnUiThread {
                    activity.startActivity(installIntent)
                }
            } catch (e: Exception) {
                activity.runOnUiThread {
                    Toast.makeText(activity, "Update download failed.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
