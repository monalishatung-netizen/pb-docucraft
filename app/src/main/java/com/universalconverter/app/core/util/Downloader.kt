package com.universalconverter.app.core.util

import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object Downloader {
    /** Blocking. Returns null on success or an error message. */
    fun fetch(url: String, target: File, minBytes: Long = 1_000L): String? {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".part")
        return try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 20000
            conn.readTimeout = 90000
            conn.instanceFollowRedirects = true
            if (conn.responseCode != 200) {
                "download failed for ${target.name} (HTTP ${conn.responseCode})"
            } else {
                conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                if (tmp.length() >= minBytes && tmp.renameTo(target)) null else "${target.name} looks incomplete"
            }
        } catch (e: Exception) {
            tmp.delete()
            "download failed for ${target.name}: ${e.message}"
        }
    }
}
