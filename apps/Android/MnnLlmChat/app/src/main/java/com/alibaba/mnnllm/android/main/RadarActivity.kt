package com.alibaba.mnnllm.android.main

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import org.json.JSONArray
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** One typed result shown on the radar. risk 0..100: higher risk sits nearer the centre. */
data class RadarResult(val label: String, val kind: String, val risk: Int, val detail: String, val source: String = "")

/**
 * Radar: DISPLAY ONLY. It draws typed results from (a) the built-in Wi-Fi module, which reads the phone's own
 * Wi-Fi scan list, and (b) findings the user imports by paste or file. It never runs a command, never
 * dispatches a tool, and never sends anything off the phone. No cracking, no connecting, no probing.
 */
class RadarActivity : AppCompatActivity() {
    private val gold = Color.parseColor("#D4AF37")
    private val txt = Color.parseColor("#F2EBD3")
    private val dim = Color.parseColor("#CFC6A8")
    private val results = mutableListOf<RadarResult>()
    private lateinit var radar: RadarView
    private lateinit var list: LinearLayout
    private lateinit var note: TextView

    private val askLocation = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) scanWifi() else note.text = "Wi-Fi list needs the location permission (Android hides network names without it). Nothing was scanned."
    }
    private val pickFile = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val fname = runCatching {
                contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull() ?: "unknown file"
            val s = runCatching { contentResolver.openInputStream(uri)?.use { it.readBytes().take(200_000).toByteArray().toString(Charsets.UTF_8) } }.getOrNull()
            if (s != null) importJson(s, "file import", "file: $fname (${uri.authority ?: "?"})") else note.text = "Could not read that file."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        val pad = (20 * d).toInt()
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#05070A"))
        root.setPadding(pad, pad * 2, pad, pad)
        fun tv(s: String, size: Float, color: Int, bold: Boolean = false): TextView {
            val t = TextView(this); t.text = s; t.textSize = size; t.setTextColor(color)
            if (bold) t.setTypeface(null, android.graphics.Typeface.BOLD)
            t.setPadding(0, pad / 4, 0, pad / 4); root.addView(t); return t
        }
        fun btn(label: String, primary: Boolean, a: () -> Unit) {
            val b = Button(this); b.text = label; b.isAllCaps = false
            b.setTextColor(if (primary) Color.BLACK else gold)
            b.setBackgroundColor(if (primary) gold else Color.parseColor("#1C1A14"))
            b.setOnClickListener { a() }
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = pad / 4; root.addView(b, lp)
        }
        tv("Radar", 24f, gold, true)
        tv("Shows results. It does not run anything. Closer to the centre means higher risk.", 13f, dim)
        radar = RadarView(this)
        root.addView(radar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (320 * d).toInt()))
        note = tv("", 13f, dim)
        btn("Wi-Fi: networks this phone can see", true) { startWifi() }
        btn("Import findings (paste)", false) { pasteDialog() }
        btn("Import findings (file)", false) { pickFile.launch("*/*") }
        btn("Clear", false) {
            RadarLog.add(this, "view cleared by the user", "this screen", "", results.size, emptyList(), "")
            RadarFeed.clear(this); results.clear(); refresh(); note.text = "Cleared."
        }
        btn("Radar activity (what was shown)", false) { startActivity(android.content.Intent(this, RadarLogActivity::class.java)) }
        list = LinearLayout(this); list.orientation = LinearLayout.VERTICAL
        root.addView(list)
        val sv = ScrollView(this); sv.addView(root); setContentView(sv)
        refresh()
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    private fun reload() {
        results.clear(); results.addAll(RadarFeed.all(this)); refresh()
    }

    private fun refresh() {
        radar.results = results.toList()
        radar.invalidate()
        list.removeAllViews()
        for (r in results.sortedByDescending { it.risk }) {
            val t = TextView(this)
            t.setTextColor(if (r.risk >= 60) Color.parseColor("#E5735A") else txt)
            t.textSize = 14f
            t.text = "${r.risk}  ${r.label}  [${r.kind}${if (r.source.isNotEmpty()) " / " + r.source else ""}]\n${r.detail}"
            t.setPadding(0, 12, 0, 12)
            list.addView(t)
        }
    }

    private fun startWifi() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) scanWifi()
        else askLocation.launch(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    private fun scanWifi() {
        try {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            if (!wm.isWifiEnabled) { note.text = "Wi-Fi is off. Turn it on to see networks."; return }
            @Suppress("DEPRECATION") runCatching { wm.startScan() }   // best effort, Android may throttle it
            val found: List<ScanResult> = wm.scanResults
            val wl = mutableListOf<RadarResult>()
            for (s in found) {
                @Suppress("DEPRECATION") val ssid = (s.SSID ?: "").ifBlank { "(hidden network)" }
                val caps = s.capabilities ?: ""
                val (risk, why) = when {
                    caps.contains("WEP") -> 90 to "WEP: broken encryption"
                    !caps.contains("WPA") && !caps.contains("RSN") && !caps.contains("SAE") -> 80 to "open, no encryption"
                    caps.contains("SAE") -> 10 to "WPA3"
                    caps.contains("RSN") -> 25 to "WPA2"
                    else -> 60 to "WPA (old)"
                }
                wl.add(RadarResult(ssid, "wifi", risk, "$why, signal ${s.level} dBm, ${s.frequency} MHz"))
            }
            note.text = if (found.isEmpty()) "No networks returned. Android may be throttling scans, or location is switched off. Try again in a minute."
            else "${found.size} networks from the phone's own scan list. Risk here is only the encryption type, not a security test of anything."
            RadarLog.add(this, "Wi-Fi scan of this phone", "phone's own scan list", "", found.size,
                found.map { ((it.SSID ?: "").ifBlank { "(hidden network)" }) }, RadarLog.shortHash(found.joinToString { it.BSSID ?: "" }))
            RadarFeed.replace(this, "wifi", wl)
            reload()
        } catch (e: SecurityException) {
            note.text = "Permission refused."
        } catch (e: Exception) {
            note.text = "Wi-Fi scan failed: ${e.javaClass.simpleName}."
        }
    }

    private fun pasteDialog() {
        val e = EditText(this); e.hint = "[{\"label\":\"x\",\"kind\":\"site\",\"risk\":70,\"detail\":\"...\"}]"
        e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE; e.minLines = 4
        AlertDialog.Builder(this).setTitle("Paste findings (JSON list)").setView(e)
            .setPositiveButton("Show") { _, _ -> importJson(e.text.toString(), "paste", "pasted by the user on this screen") }.setNegativeButton("Cancel", null).show()
    }

    private fun importJson(s: String, how: String, origin: String) {
        try {
            val a = JSONArray(s.trim())
            var n = 0
            val il = mutableListOf<RadarResult>()
            val titles = mutableListOf<String>()
            val claimed = linkedSetOf<String>()
            for (i in 0 until min(a.length(), 300)) {
                val o = a.getJSONObject(i)
                il.add(RadarResult(o.optString("label", "?").take(60), o.optString("kind", "finding").take(20),
                    o.optInt("risk", 50).coerceIn(0, 100), o.optString("detail", "").take(300)))
                titles.add(o.optString("label", "?"))
                o.optString("source", "").takeIf { it.isNotBlank() }?.let { claimed.add(it) }
                n++
            }
            note.text = "Imported $n findings. They are shown as given, not verified."
            RadarLog.add(this, how, origin, claimed.joinToString(", "), n, titles, RadarLog.shortHash(s))
            RadarFeed.add(this, "import", il)
            reload()
        } catch (e: Exception) {
            note.text = "That is not a JSON list of {label, kind, risk, detail}."
        }
    }

    private class RadarView(context: Context) : View(context) {
        var results: List<RadarResult> = emptyList()
        private val start = System.nanoTime()
        private val goldC = Color.parseColor("#D4AF37")
        private val warnC = Color.parseColor("#E5735A")
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f * resources.displayMetrics.density }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * resources.displayMetrics.density; strokeCap = Paint.Cap.ROUND }
        private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

        private fun ease(p: Float): Float { val q = 1f - p.coerceIn(0f, 1f); return 1f - q * q * q }

        override fun onDraw(c: Canvas) {
            val d = resources.displayMetrics.density
            val w = width.toFloat(); val h = height.toFloat()
            val cx = w / 2f; val cy = h / 2f; val rMax = min(w, h) / 2f - 10f * d
            val t = (System.nanoTime() - start) / 1e9f
            val open = ease(t / 1.1f)                      // rings grow out of the centre when the screen opens
            val r = rMax * open
            val twoPi = 2f * PI.toFloat()

            // soft gold atmosphere
            glow.shader = RadialGradient(cx, cy, rMax, intArrayOf(Color.argb(70, 212, 175, 55), Color.argb(18, 212, 175, 55), Color.argb(0, 212, 175, 55)), floatArrayOf(0.1f, 0.6f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, rMax, glow)
            glow.shader = null

            // rings with depth: inner rings brighter
            for (i in 1..4) {
                ring.color = Color.argb(60 + (4 - i) * 22, 212, 175, 55)
                c.drawCircle(cx, cy, r * i / 4f, ring)
            }
            ring.color = Color.argb(45, 212, 175, 55)
            c.drawLine(cx - r, cy, cx + r, cy, ring); c.drawLine(cx, cy - r, cx, cy + r, ring)
            text.textSize = 9f * d; text.color = Color.argb((150 * open).toInt(), 212, 175, 55)
            c.drawText("HIGH", cx, cy - r * 0.25f - 3f * d, text)
            c.drawText("MID", cx, cy - r * 0.5f - 3f * d, text)
            c.drawText("LOW", cx, cy - r * 0.75f - 3f * d, text)

            // sweep with a fading trail
            val a = (t * 1.1f) % twoPi
            val deg = Math.toDegrees(a.toDouble()).toFloat()
            c.save()
            c.rotate(deg, cx, cy)
            glow.shader = android.graphics.SweepGradient(cx, cy,
                intArrayOf(Color.argb(0, 212, 175, 55), Color.argb(0, 212, 175, 55), Color.argb(120, 212, 175, 55)),
                floatArrayOf(0f, 0.78f, 1f))
            c.drawCircle(cx, cy, r, glow)
            glow.shader = null
            edge.color = Color.argb(230, 240, 215, 120)
            c.drawLine(cx, cy, cx + r, cy, edge)
            c.restore()

            // blips: glow, and a flash when the sweep has just passed
            val ordered = results.sortedByDescending { it.risk }
            for ((idx, res) in ordered.withIndex()) {
                val ang = ((abs(res.label.hashCode()) % 3600) / 3600f) * twoPi
                val dist = r * (1f - res.risk / 100f * 0.85f)
                val x = cx + dist * cos(ang); val y = cy + dist * sin(ang)
                var behind = (a - ang) % twoPi; if (behind < 0) behind += twoPi
                val fresh = (1f - behind / twoPi)             // 1 right after the sweep, fading to 0
                val base = if (res.risk >= 60) warnC else goldC
                val rad = (3f + res.risk / 25f) * d
                glow.shader = RadialGradient(x, y, rad * 3.2f, intArrayOf(Color.argb((40 + 140 * fresh * fresh).toInt(), Color.red(base), Color.green(base), Color.blue(base)), Color.argb(0, Color.red(base), Color.green(base), Color.blue(base))), null, Shader.TileMode.CLAMP)
                c.drawCircle(x, y, rad * 3.2f, glow); glow.shader = null
                fill.color = base; c.drawCircle(x, y, rad, fill)
                if (idx < 3) {
                    text.textSize = 10f * d; text.color = Color.argb(220, 242, 235, 211)
                    c.drawText(res.label.take(14), x, y - rad - 4f * d, text)
                }
            }

            // 3D core: breathing halo and a lit sphere
            val pulse = 0.5f + 0.5f * sin(t * 2.0f)
            glow.shader = RadialGradient(cx, cy, 22f * d * open, intArrayOf(Color.argb((70 + 60 * pulse).toInt(), 212, 175, 55), Color.argb(0, 212, 175, 55)), null, Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, 22f * d * open, glow)
            val orb = 7f * d
            glow.shader = RadialGradient(cx - orb * 0.35f, cy - orb * 0.4f, orb * 1.4f, intArrayOf(Color.parseColor("#FFF3C4"), goldC, Color.parseColor("#5A4510")), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, orb, glow); glow.shader = null

            // state line
            text.textSize = 11f * d
            if (results.isEmpty()) {
                text.color = Color.argb((200 * open).toInt(), 242, 235, 211)
                c.drawText("Standing by", cx, cy + rMax * 0.42f, text)
                text.textSize = 10f * d; text.color = Color.argb((150 * open).toInt(), 207, 198, 168)
                c.drawText("Nothing to show yet", cx, cy + rMax * 0.42f + 15f * d, text)
            } else {
                val high = results.count { it.risk >= 60 }
                text.color = Color.argb(220, 212, 175, 55)
                c.drawText(results.size.toString() + " shown, " + high + " high risk", cx, cy + rMax + 0f * d - 2f * d, text)
            }
            postInvalidateOnAnimation()
        }
    }
}
