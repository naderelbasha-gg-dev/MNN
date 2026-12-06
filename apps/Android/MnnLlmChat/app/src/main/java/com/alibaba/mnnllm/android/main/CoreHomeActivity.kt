package com.alibaba.mnnllm.android.main

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * 3D Core home (Direction A, black and gold). A slowly rotating wireframe sphere with a
 * pulsing glow. Logo slots are intentionally empty: no name and no logo until approved.
 * Buttons only open existing screens. Nothing runs automatically.
 */
class CoreHomeActivity : AppCompatActivity() {

    private val gold = Color.parseColor("#D4AF37")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val firstRunPrefs = getSharedPreferences("gg_first_run", Context.MODE_PRIVATE)
        if (!firstRunPrefs.getBoolean("brain_setup_shown", false)) {
            firstRunPrefs.edit().putBoolean("brain_setup_shown", true).apply()
            startActivity(Intent(this, GgSetupActivity::class.java))
        }
        val density = resources.displayMetrics.density
        val pad = (20 * density).toInt()

        // The core keeps a fixed height and the button list scrolls under it. Before this the whole
        // list was pinned to the bottom of the screen, so with this many buttons the first ones were
        // pushed past the top edge and the first button could not be reached at all.
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#05070A"))

        val coreBox = FrameLayout(this)
        val screenH = resources.displayMetrics.heightPixels
        coreBox.addView(CoreView(this), FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        root.addView(coreBox, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, (screenH * 0.42f).toInt()))

        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.VERTICAL
        bar.setPadding(pad, pad / 2, pad, pad * 2)

        fun btn(label: String, primary: Boolean, action: () -> Unit) {
            val b = Button(this)
            b.text = label
            b.isAllCaps = false
            b.setTextColor(if (primary) Color.BLACK else gold)
            b.setBackgroundColor(if (primary) gold else Color.parseColor("#1C1A14"))
            b.setOnClickListener { action() }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = pad / 2
            bar.addView(b, lp)
        }
        btn("Chat", true) { startActivity(Intent(this, MainActivity::class.java)) }
        btn("Termux helper", false) { startActivity(Intent(this, TermuxHelperActivity::class.java)) }
        btn("Radar", false) { startActivity(Intent(this, RadarActivity::class.java)) }
        btn("Leak check", false) { startActivity(Intent(this, LeakCheckActivity::class.java)) }
        btn("GG memory", false) { startActivity(Intent(this, GgMemoryActivity::class.java)) }
        btn("GG agents", false) { startActivity(Intent(this, GgAgentsActivity::class.java)) }
        btn("GG social", false) { startActivity(Intent(this, GgSocialActivity::class.java)) }
        btn("GG security", false) { startActivity(Intent(this, GgSecurityActivity::class.java)) }
        btn("GG tasks", false) { startActivity(Intent(this, GgTasksActivity::class.java)) }
        btn("GG APIs", false) { startActivity(Intent(this, GgApisActivity::class.java)) }
        btn("GG command log", false) { startActivity(Intent(this, GgRunLogActivity::class.java)) }
        btn("GG setup", true) { startActivity(Intent(this, GgSetupActivity::class.java)) }
        btn("GG own server", false) { startActivity(Intent(this, GgServerActivity::class.java)) }
        btn("Tools catalogue", false) { startActivity(Intent(this, GgToolsCatalogActivity::class.java)) }
        btn("GG team (manager)", false) { startActivity(Intent(this, GgTeamActivity::class.java)) }
        btn("GG code editor", false) { startActivity(Intent(this, GgEditorActivity::class.java)) }
        btn("Notes search", false) { startActivity(Intent(this, NotesSearchActivity::class.java)) }
        btn("Model compare", false) { startActivity(Intent(this, QuantCompareActivity::class.java)) }
        btn("Page reader", false) { startActivity(Intent(this, PageReaderActivity::class.java)) }
        btn("Cloud provider", false) { startActivity(Intent(this, CloudPickerActivity::class.java)) }
        btn("Add your own model", false) { startActivity(Intent(this, AddModelActivity::class.java)) }
        btn("Device check", false) { startActivity(Intent(this, DeviceCheckActivity::class.java)) }
        btn("Brain setup (download and chat)", false) { startActivity(Intent(this, BrainSetupActivity::class.java)) }

        val scroll = ScrollView(this)
        scroll.isFillViewport = true
        scroll.addView(bar, ScrollView.LayoutParams(
            ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private class CoreView(context: Context) : View(context) {
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 2f * resources.displayMetrics.density
        }
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
        private val slot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * resources.displayMetrics.density
            color = Color.argb(110, 212, 175, 55)
        }
        private val start = System.nanoTime()
        private val rings = 7
        private val segs = 48

        private fun gold(alpha: Float): Int =
            Color.argb((alpha.coerceIn(0f, 1f) * 255).toInt(), 212, 175, 55)

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val t = (System.nanoTime() - start) / 1e9f
            val cx = w / 2f
            val cy = h * 0.40f
            val r = min(w, h) * 0.26f
            val d = resources.displayMetrics.density

            // Empty logo slots: a dashed circle top center and two small ones at the sides.
            slot.pathEffect = DashPathEffect(floatArrayOf(10f * d, 8f * d), 0f)
            c.drawCircle(cx, 70f * d, 28f * d, slot)
            c.drawCircle(cx - 70f * d, 70f * d, 16f * d, slot)
            c.drawCircle(cx + 70f * d, 70f * d, 16f * d, slot)

            // Pulsing glow behind the core.
            val pulse = 0.85f + 0.15f * sin(t * 1.6f)
            val gr = r * 1.9f * pulse
            glow.shader = RadialGradient(cx, cy, gr,
                intArrayOf(Color.argb(90, 212, 175, 55), Color.argb(0, 212, 175, 55)),
                floatArrayOf(0.25f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, gr, glow)

            val ay = t * 0.5f          // spin around the vertical axis
            val ax = 0.45f             // fixed tilt
            val sy = sin(ay); val cyaw = cos(ay)
            val sx = sin(ax); val cx2 = cos(ax)
            val cam = 3.2f

            fun project(x: Float, y: Float, z: Float, out: FloatArray) {
                // rotate around Y
                val x1 = x * cyaw + z * sy
                val z1 = -x * sy + z * cyaw
                // tilt around X
                val y2 = y * cx2 - z1 * sx
                val z2 = y * sx + z1 * cx2
                val p = cam / (cam - z2)
                out[0] = cx + x1 * r * p
                out[1] = cy + y2 * r * p
                out[2] = z2
            }

            val a = FloatArray(3)
            val b = FloatArray(3)
            // latitude rings
            for (i in 1 until rings) {
                val lat = -PI.toFloat() / 2f + PI.toFloat() * i / rings
                val ry = sin(lat); val rr = cos(lat)
                project(rr, ry, 0f, a)
                for (s in 1..segs) {
                    val ang = 2f * PI.toFloat() * s / segs
                    project(rr * cos(ang), ry, rr * sin(ang), b)
                    drawSeg(c, a, b)
                    a[0] = b[0]; a[1] = b[1]; a[2] = b[2]
                }
            }
            // longitude lines
            for (i in 0 until 10) {
                val lon = PI.toFloat() * i / 10f
                val lc = cos(lon); val ls = sin(lon)
                project(0f, -1f, 0f, a)
                for (s in 1..segs) {
                    val ang = 2f * PI.toFloat() * s / segs
                    val rr = sin(ang)
                    project(rr * lc, -cos(ang), rr * ls, b)
                    drawSeg(c, a, b)
                    a[0] = b[0]; a[1] = b[1]; a[2] = b[2]
                }
            }
            // orbiting bright node
            val oa = t * 1.1f
            project(1.35f * cos(oa), 0.2f * sin(oa * 2f), 1.35f * sin(oa), a)
            dot.color = gold(if (a[2] > 0f) 1f else 0.45f)
            c.drawCircle(a[0], a[1], 5f * d, dot)

            // centre point
            dot.color = gold(0.9f)
            c.drawCircle(cx, cy, 4f * d * pulse, dot)

            postInvalidateOnAnimation()
        }

        private fun drawSeg(c: Canvas, a: FloatArray, b: FloatArray) {
            val depth = (a[2] + b[2]) / 2f            // -1 back .. 1 front
            line.color = gold(0.18f + 0.5f * (depth + 1f) / 2f)
            c.drawLine(a[0], a[1], b[0], b[1], line)
        }
    }
}
