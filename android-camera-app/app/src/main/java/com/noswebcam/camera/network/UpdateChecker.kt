package com.noswebcam.camera.network

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AppUpdateInfo(
    val latestVersion: String,
    val currentVersion: String,
    val downloadUrl: String
)

object UpdateChecker {
    private const val LATEST_API = "https://api.github.com/repos/Sonhoccode/NosWebcam/releases/latest"

    fun check(context: Context): AppUpdateInfo? {
        return runCatching {
            val current = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
            val conn = (URL(LATEST_API).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 4000
                setRequestProperty("User-Agent", "NosWebcam-Android/$current")
            }
            if (conn.responseCode != 200) return null
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(text)
            val latest = json.optString("tag_name", "").trim().trimStart('v', 'V')
            if (latest.isBlank() || !isNewer(latest, current)) return null

            var downloadUrl = json.optString("html_url", "")
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    val name = a.optString("name", "")
                    val url = a.optString("browser_download_url", "")
                    if (name.endsWith(".apk", ignoreCase = true) && url.isNotBlank()) {
                        downloadUrl = url
                        break
                    }
                }
            }
            AppUpdateInfo(latest, current, downloadUrl)
        }.getOrNull()
    }

    internal fun isNewer(latest: String, current: String): Boolean {
        val l = latest.split(".").map { it.toIntOrNull() ?: 0 }
        val c = current.split(".").map { it.toIntOrNull() ?: 0 }
        val max = maxOf(l.size, c.size)
        for (i in 0 until max) {
            val lv = l.getOrElse(i) { 0 }
            val cv = c.getOrElse(i) { 0 }
            if (lv != cv) return lv > cv
        }
        return false
    }
}
