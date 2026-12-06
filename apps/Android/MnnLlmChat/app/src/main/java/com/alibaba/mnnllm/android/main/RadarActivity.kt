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
import kotlin.math.sqrt
import android.graphics.RectF
import android.view.MotionEvent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Path
import android.graphics.DashPathEffect
import java.io.File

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
    private lateinit var detail: TextView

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

    private val pickLogo = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val ok = runCatching {
                val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                val bm = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bm != null) {
                    val sc = 256f / maxOf(bm.width, bm.height)
                    val small = if (sc < 1f) Bitmap.createScaledBitmap(bm, (bm.width * sc).toInt().coerceAtLeast(1), (bm.height * sc).toInt().coerceAtLeast(1), true) else bm
                    File(filesDir, "radar_logo.png").outputStream().use { small.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    true
                } else false
            }.getOrDefault(false)
            if (ok) { radar.loadLogo(); note.text = "Logo set. It stays on this phone." } else note.text = "Could not read that image."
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
        tv("Shows results. It does not run anything. Points nearer the front, bigger and brighter mean higher risk.", 13f, dim)
        radar = RadarView(this)
        root.addView(radar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (320 * d).toInt()))
        tv("Legend:  green = Safe (0-34)   amber = Medium (35-59)   red = High (60-100)", 12f, dim)
        detail = tv("Tap a point on the sphere to see what it is.", 13f, txt)
        radar.onPick = { r -> detail.text = if (r == null) "Tap a point on the sphere to see what it is." else "${r.label}\nrisk ${r.risk}  [${r.kind}${if (r.source.isNotEmpty()) " / " + r.source else ""}]\n${r.detail}" }
        note = tv("", 13f, dim)
        btn("Wi-Fi: networks this phone can see", true) { startWifi() }
        btn("Import findings (paste)", false) { pasteDialog() }
        btn("Import findings (file)", false) { pickFile.launch("*/*") }
        btn("Clear", false) {
            RadarLog.add(this, "view cleared by the user", "this screen", "", results.size, emptyList(), "")
            RadarFeed.clear(this); results.clear(); refresh(); note.text = "Cleared."
        }
        btn("Centre logo: choose my image", false) { pickLogo.launch("image/*") }
        btn("Centre logo: remove", false) { File(filesDir, "radar_logo.png").delete(); radar.loadLogo(); note.text = "Logo removed. The centre slot is empty." }
        btn("Radar activity (what was shown)", false) { startActivity(android.content.Intent(this, RadarLogActivity::class.java)) }
        list = LinearLayout(this); list.orientation = LinearLayout.VERTICAL
        root.addView(list)
        val sv = ScrollView(this); sv.addView(root); setContentView(sv)
        GgInsets.padTopBottom(sv)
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

    /**
     * Radar as the same 3D golden wireframe sphere as the home screen. Results are glowing points on its surface.
     * Higher risk sits nearer the sphere's front pole (and is bigger, brighter, warm red from 60 up).
     * Drag to rotate, tap a point for details. A bright ring sweeps over the sphere. Display only.
     */
    private class RadarView(context: Context) : View(context) {
        var results: List<RadarResult> = emptyList()
        var onPick: ((RadarResult?) -> Unit)? = null
        private var picked: RadarResult? = null
        private val goldC = Color.parseColor("#D4AF37")
        private val warnC = Color.parseColor("#E5735A")
        private val safeC = Color.parseColor("#5FBF7F")
        private val medC = Color.parseColor("#E8B84A")
        private fun riskC(r: Int) = if (r >= 60) warnC else if (r >= 35) medC else safeC
        private var logo: Bitmap? = null
        private val logoP = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val glassP = Paint(Paint.ANTI_ALIAS_FLAG)
        private val slotP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.4f * context.resources.displayMetrics.density }
        fun loadLogo() {
            logo = runCatching { BitmapFactory.decodeFile(File(context.filesDir, "radar_logo.png").absolutePath) }.getOrNull()
            invalidate()
        }
        init { loadLogo() }
        private val d = resources.displayMetrics.density
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.6f * d }
        private val sweepP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f * d; strokeCap = Paint.Cap.ROUND }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        private val start = System.nanoTime()
        private var last = start
        private var yaw = 0.6f
        private var pitch = 0.35f
        private var dragging = false
        private var downX = 0f; private var downY = 0f; private var lastX = 0f; private var lastY = 0f
        private var downT = 0L; private var moved = false
        private var cxs = 0f; private var cys = 0f; private var rs = 0f
        private val screen = HashMap<RadarResult, FloatArray>()

        private fun col(a: Float, c: Int = goldC) = Color.argb((a.coerceIn(0f, 1f) * 255).toInt(), Color.red(c), Color.green(c), Color.blue(c))

        /** Position of a result on the unit sphere: front pole = highest risk. */
        private fun dirOf(r: RadarResult): FloatArray {
            val theta = (1f - r.risk / 100f) * 1.4f
            val phi = ((abs(r.label.hashCode()) % 3600) / 3600f) * 2f * PI.toFloat()
            return floatArrayOf(sin(theta) * cos(phi), sin(theta) * sin(phi), cos(theta))
        }

        private fun proj(x: Float, y: Float, z: Float, o: FloatArray) {
            val sy = sin(yaw); val cyw = cos(yaw); val sx = sin(pitch); val cxp = cos(pitch)
            val x1 = x * cyw + z * sy
            val z1 = -x * sy + z * cyw
            val y2 = y * cxp - z1 * sx
            val z2 = y * sx + z1 * cxp
            val p = 3.2f / (3.2f - z2)
            o[0] = cxs + x1 * rs * p; o[1] = cys + y2 * rs * p; o[2] = z2
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    dragging = true; moved = false; downX = e.x; downY = e.y; lastX = e.x; lastY = e.y; downT = System.currentTimeMillis()
                }
                MotionEvent.ACTION_MOVE -> {
                    yaw += (e.x - lastX) * 0.01f
                    pitch = (pitch + (e.y - lastY) * 0.01f).coerceIn(-1.3f, 1.3f)
                    lastX = e.x; lastY = e.y
                    if (abs(e.x - downX) + abs(e.y - downY) > 12f * d) moved = true
                }
                MotionEvent.ACTION_UP -> {
                    dragging = false
                    if (!moved && System.currentTimeMillis() - downT < 500) pick(e.x, e.y)
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
                MotionEvent.ACTION_CANCEL -> { dragging = false; parent?.requestDisallowInterceptTouchEvent(false) }
            }
            return true
        }

        private fun pick(x: Float, y: Float) {
            var best: RadarResult? = null; var bd = 30f * d
            for ((res, p) in screen) {
                if (p[2] < -0.15f) continue
                val dd = Math.hypot((p[0] - x).toDouble(), (p[1] - y).toDouble()).toFloat()
                if (dd < bd) { bd = dd; best = res }
            }
            picked = best
            onPick?.invoke(best)
        }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            val now = System.nanoTime()
            val t = (now - start) / 1e9f
            val dt = (now - last) / 1e9f; last = now
            if (!dragging) yaw += dt * 0.25f
            val open = 1f - (1f - (t / 1.0f).coerceIn(0f, 1f)).let { it * it * it }
            cxs = w / 2f; cys = h / 2f; rs = min(w, h) * 0.40f * open
            val twoPi = 2f * PI.toFloat()

            // glow behind the sphere
            val pulse = 0.88f + 0.12f * sin(t * 1.6f)
            val gr = rs * 1.7f * pulse
            glow.shader = RadialGradient(cxs, cys, gr.coerceAtLeast(1f), intArrayOf(Color.argb(50, 212, 175, 55), Color.argb(0, 212, 175, 55)), floatArrayOf(0.3f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(cxs, cys, gr.coerceAtLeast(1f), glow); glow.shader = null

            // clear glass body: see-through, faint tint, bright rim, soft highlight (no solid fill)
            if (rs > 1f) {
                glassP.shader = RadialGradient(cxs, cys, rs, intArrayOf(Color.argb(6, 255, 243, 196), Color.argb(22, 212, 175, 55), Color.argb(90, 240, 215, 120)), floatArrayOf(0f, 0.8f, 1f), Shader.TileMode.CLAMP)
                c.drawCircle(cxs, cys, rs, glassP); glassP.shader = null
                line.color = col(0.85f, Color.parseColor("#F0D778")); c.drawCircle(cxs, cys, rs, line)
                glassP.shader = RadialGradient(cxs - rs * 0.4f, cys - rs * 0.45f, rs * 0.45f, intArrayOf(Color.argb(90, 255, 255, 255), Color.argb(0, 255, 255, 255)), null, Shader.TileMode.CLAMP)
                c.drawCircle(cxs - rs * 0.4f, cys - rs * 0.45f, rs * 0.45f, glassP); glassP.shader = null
            }

            // wireframe: same engine as the home sphere
            val a = FloatArray(3); val b = FloatArray(3)
            val segs = 48
            for (i in 1 until 7) {
                val lat = -PI.toFloat() / 2f + PI.toFloat() * i / 7
                val ry = sin(lat); val rr = cos(lat)
                proj(rr, ry, 0f, a)
                for (sg in 1..segs) {
                    val ang = twoPi * sg / segs
                    proj(rr * cos(ang), ry, rr * sin(ang), b)
                    line.color = col(0.14f + 0.45f * ((a[2] + b[2]) / 2f + 1f) / 2f); c.drawLine(a[0], a[1], b[0], b[1], line)
                    a[0] = b[0]; a[1] = b[1]; a[2] = b[2]
                }
            }
            for (i in 0 until 10) {
                val lon = PI.toFloat() * i / 10f
                val lc = cos(lon); val ls = sin(lon)
                proj(0f, -1f, 0f, a)
                for (sg in 1..segs) {
                    val ang = twoPi * sg / segs
                    val rr = sin(ang)
                    proj(rr * lc, -cos(ang), rr * ls, b)
                    line.color = col(0.14f + 0.45f * ((a[2] + b[2]) / 2f + 1f) / 2f); c.drawLine(a[0], a[1], b[0], b[1], line)
                    a[0] = b[0]; a[1] = b[1]; a[2] = b[2]
                }
            }

            // scan ring: a bright band sweeping bottom to top across the screen
            val sp = (t * 0.45f) % 1f
            val sh = 1f - 2f * sp                      // 1 (bottom in screen coords) .. -1
            val sring = sqrt((1f - sh * sh).coerceAtLeast(0f))
            val sy2 = cys + sh * rs
            if (rs > 1f) {
                sweepP.color = col(0.85f, Color.parseColor("#F0D778"))
                val oval = RectF(cxs - sring * rs, sy2 - sring * rs * 0.28f, cxs + sring * rs, sy2 + sring * rs * 0.28f)
                c.drawOval(oval, sweepP)
            }

            // results as glowing points on the surface
            screen.clear()
            val pts = ArrayList<Triple<RadarResult, FloatArray, Float>>()
            for (res in results) {
                val dv = dirOf(res); val o = FloatArray(3)
                proj(dv[0], dv[1], dv[2], o)
                screen[res] = o
                pts.add(Triple(res, o, 0f))
            }
            pts.sortBy { it.second[2] }
            for ((res, o, _) in pts) {
                val front = (o[2] + 1f) / 2f             // 0 back .. 1 front
                val base = riskC(res.risk)
                val near = 1f - (abs(o[1] - sy2) / (rs * 0.35f)).coerceIn(0f, 1f)   // flash when the ring passes
                val rad = (2.5f + res.risk / 30f) * d * (0.7f + 0.5f * front)
                val al = (0.25f + 0.75f * front) * (0.55f + 0.45f * res.risk / 100f)
                glow.shader = RadialGradient(o[0], o[1], rad * 3.4f, intArrayOf(col(al * 0.6f + 0.4f * near, base), col(0f, base)), null, Shader.TileMode.CLAMP)
                c.drawCircle(o[0], o[1], rad * 3.4f, glow); glow.shader = null
                fill.color = col(al.coerceAtLeast(0.3f), base); c.drawCircle(o[0], o[1], rad, fill)
                if (res === picked) {
                    line.color = col(1f, Color.parseColor("#FFF3C4")); c.drawCircle(o[0], o[1], rad * 2.2f, line)
                }
            }
            // labels for the top 3 risks when they face the viewer
            text.textSize = 10f * d; text.color = col(0.9f, Color.parseColor("#F2EBD3"))
            for (res in results.sortedByDescending { it.risk }.take(8)) {
                val o = screen[res] ?: continue
                if (o[2] > 0.1f) { text.color = col(0.95f, riskC(res.risk)); c.drawText(res.label.take(16), o[0], o[1] - 12f * d, text) }
            }

            // centre logo slot: empty by default, shows the user's own image if one was chosen
            val slot = rs * 0.22f
            if (rs > 1f) {
                val lg = logo
                if (lg != null) {
                    val sc = (slot * 2f) / maxOf(lg.width, lg.height)
                    val wdt = lg.width * sc; val hgt = lg.height * sc
                    c.drawBitmap(lg, null, RectF(cxs - wdt / 2f, cys - hgt / 2f, cxs + wdt / 2f, cys + hgt / 2f), logoP)
                } else {
                    slotP.color = col(0.45f); slotP.pathEffect = DashPathEffect(floatArrayOf(6f * d, 5f * d), 0f)
                    c.drawCircle(cxs, cys, slot, slotP); slotP.pathEffect = null
                }
            }

            // state line
            text.textSize = 11f * d
            if (results.isEmpty()) {
                text.color = col(0.85f, Color.parseColor("#F2EBD3")); c.drawText("Standing by", cxs, h - 30f * d, text)
                text.textSize = 10f * d; text.color = col(0.7f, Color.parseColor("#CFC6A8")); c.drawText("Nothing to show yet", cxs, h - 14f * d, text)
            } else {
                text.color = col(0.9f); c.drawText(results.size.toString() + " shown, " + results.count { it.risk >= 60 } + " high risk. Drag to turn, tap a point.", cxs, h - 10f * d, text)
            }
            postInvalidateOnAnimation()
        }
    }
}
