package com.alibaba.mnnllm.android.main

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Activity log for the Radar. Written by the app itself every time the Radar shows something, so it does
 * not depend on any assistant reporting honestly. Lives in app-private storage. Never sent anywhere.
 * "claimedSource" is whatever the imported data says about itself and is NOT verified.
 */
object RadarLog {
    private const val FILE = "radar_activity.log"
    private const val MAX = 300

    private fun f(c: Context) = File(c.filesDir, FILE)

    fun shortHash(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(6).joinToString("") { "%02x".format(it) }

    @Synchronized
    fun add(c: Context, how: String, origin: String, claimedSource: String, count: Int, titles: List<String>, hash: String) {
        val o = JSONObject()
        o.put("time", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
        o.put("how", how)
        o.put("origin", origin.take(160))
        o.put("claimed", claimedSource.take(80))
        o.put("count", count)
        o.put("titles", titles.take(12).joinToString("; ") { it.take(50) })
        o.put("hash", hash)
        val lines = (if (f(c).exists()) f(c).readLines() else emptyList()) + o.toString()
        f(c).writeText(lines.takeLast(MAX).joinToString("\n") + "\n")
    }

    @Synchronized
    fun read(c: Context): List<JSONObject> =
        (if (f(c).exists()) f(c).readLines() else emptyList()).mapNotNull { runCatching { JSONObject(it) }.getOrNull() }.reversed()

    @Synchronized
    fun clear(c: Context) {
        f(c).delete()
        add(c, "log cleared by the user", "this screen", "", 0, emptyList(), "")
    }
}
