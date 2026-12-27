package com.calculator.app

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** The newest GitHub release, as the update check sees it. */
data class Release(val version: String, val pageUrl: String, val apkUrl: String?, val apkSize: Long)

/**
 * Checks the same GitHub releases as the Windows app (main.js) and downloads the APK from there.
 * Network only happens when the user taps "Check for updates".
 */
object UpdateChecker {
    const val LATEST_RELEASE_API = "https://api.github.com/repos/hengcoder9/Calculator-apppasscode/releases/latest"

    /** Same rule as the Windows app: compares the first three numbers of "1.3.14". */
    fun isNewer(latest: String, current: String): Boolean {
        val a = latest.split('.').map { it.toIntOrNull() ?: 0 }
        val b = current.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until 3) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** Reads GitHub's release JSON; the APK is the first asset whose name ends in .apk. */
    fun parseRelease(json: String): Release {
        val obj = JSONObject(json)
        val assets = obj.optJSONArray("assets")
        var apkUrl: String? = null
        var apkSize = 0L
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                if (asset.optString("name").endsWith(".apk", ignoreCase = true)) {
                    apkUrl = asset.optString("browser_download_url").ifEmpty { null }
                    apkSize = asset.optLong("size")
                    break
                }
            }
        }
        return Release(
            version = obj.getString("tag_name").removePrefix("v"),
            pageUrl = obj.optString("html_url"),
            apkUrl = apkUrl,
            apkSize = apkSize
        )
    }

    /** Blocking: call off the main thread. */
    fun fetchLatest(): Release {
        val conn = open(LATEST_RELEASE_API)
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        try {
            if (conn.responseCode != 200) throw IOException("GitHub returned ${conn.responseCode}")
            return parseRelease(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }

    /** Blocking: downloads [url] to [target], reporting progress from 0 to 1 (or -1 if the size is unknown). */
    fun download(url: String, target: File, onProgress: (Float) -> Unit) {
        val conn = open(url)
        try {
            if (conn.responseCode != 200) throw IOException("Download failed (${conn.responseCode})")
            val total = conn.contentLengthLong
            target.parentFile?.mkdirs()
            val partial = File(target.path + ".part")
            conn.inputStream.use { input ->
                partial.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var lastReported = -1
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        if (total > 0) {
                            val percent = (done * 100 / total).toInt()
                            if (percent != lastReported) {
                                lastReported = percent
                                onProgress(percent / 100f)
                            }
                        } else {
                            onProgress(-1f)
                        }
                    }
                }
            }
            if (total > 0 && partial.length() != total) throw IOException("Download was cut off")
            if (!partial.renameTo(target)) {
                target.delete()
                if (!partial.renameTo(target)) throw IOException("Couldn't save the download")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Calculatory-Android")
        }
}
