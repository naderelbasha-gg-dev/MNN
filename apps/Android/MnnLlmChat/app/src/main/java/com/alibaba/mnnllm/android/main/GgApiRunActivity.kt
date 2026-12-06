// GG API run screen: shows one planned API request and runs it on Nader's tap.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.main

import android.graphics.Color
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.alibaba.mnnllm.android.chat.GgApis
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * Opened from a gold run button in the chat with the request GG planned.
 * The key comes from the on-device store, never from the model. The result is
 * shown here and logged so the GG agent loop brings it back into the chat.
 */
class GgApiRunActivity : AppCompatActivity() {

    private val gold = Color.parseColor("#D4AF37")
    private lateinit var out: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = resources.displayMetrics.density
        val pad = (20 * density).toInt()

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#05070A"))
        root.setPadding(pad, pad, pad, pad)

        val name = intent.getStringExtra("gg_api_name") ?: ""
        val method = (intent.getStringExtra("gg_api_method") ?: "GET").uppercase()
        val path = intent.getStringExtra("gg_api_path") ?: ""
        val body = intent.getStringExtra("gg_api_body") ?: ""

        fun tv(text: String, size: Float, color: Int): TextView {
            val t = TextView(this)
            t.text = text
            t.setTextColor(color)
            t.textSize = size
            return t
        }

        root.addView(tv("طلب API", 22f, gold))
        val entry = GgApis.find(this, name)
        if (entry == null) {
            root.addView(tv("الواجهة \"$name\" مش محفوظة. ضيفها الأول من شاشة GG APIs.", 14f, Color.WHITE))
            setContentView(root)
            GgInsets.padTopBottom(root)
            return
        }
        root.addView(tv("الواجهة: " + entry.name, 15f, Color.WHITE))
        root.addView(tv("الطريقة: $method", 15f, Color.WHITE))
        root.addView(tv("الرابط: " + entry.baseUrl.trimEnd('/') + path, 15f, Color.WHITE))
        if (body.isNotBlank()) {
            root.addView(tv("البيانات: $body", 13f, Color.GRAY))
        }
        root.addView(tv("المفتاح هيتحط في الطلب من المخزن على الموبايل. الطلب بيتبعت للواجهة دي بس.", 12f, Color.GRAY))

        val run = Button(this)
        run.text = "نفّذ الطلب"
        run.isAllCaps = false
        run.setBackgroundColor(gold)
        run.setTextColor(Color.BLACK)
        run.setOnClickListener { execute(entry, method, path, body) }
        root.addView(run)

        out = tv("", 13f, Color.WHITE)
        root.addView(out)

        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)
        GgInsets.padTopBottom(scroll)

        // Opened from a GG run button: that tap was the approval, so run now.
        if (intent.getBooleanExtra("gg_autorun", false)) {
            execute(entry, method, path, body)
        }
    }

    private fun execute(entry: GgApis.ApiEntry, method: String, path: String, body: String) {
        out.text = "بيشتغل..."
        Thread {
            val result = try {
                call(entry, method, path, body)
            } catch (e: Exception) {
                "error: " + (e.message ?: e.javaClass.simpleName)
            }
            val trimmed = result.take(3000)
            runOnUiThread { out.text = trimmed }
            try {
                RadarLog.add(this, "API result (" + entry.name + "): " + trimmed.takeLast(1500),
                    entry.baseUrl, "", 0, emptyList(), "")
            } catch (_: Exception) {
            }
        }.start()
    }

    private fun call(entry: GgApis.ApiEntry, method: String, path: String, body: String): String {
        val url = URL(entry.baseUrl.trimEnd('/') + path)
        val c = url.openConnection() as HttpURLConnection
        c.connectTimeout = 20000
        c.readTimeout = 20000
        c.requestMethod = if (method == "POST" || method == "PUT" || method == "DELETE") method else "GET"
        c.setRequestProperty("Accept", "application/json")
        when (entry.auth) {
            "bearer" -> c.setRequestProperty("Authorization", "Bearer " + entry.key)
            "x-api-key" -> c.setRequestProperty("x-api-key", entry.key)
        }
        if (body.isNotBlank() && c.requestMethod != "GET") {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            OutputStreamWriter(c.outputStream).use { it.write(body.take(2000)) }
        }
        val code = c.responseCode
        val stream = if (code in 200..299) c.inputStream else (c.errorStream ?: c.inputStream)
        val text = BufferedReader(InputStreamReader(stream)).use { it.readText() }
        return "HTTP $code\n$text"
    }
}
