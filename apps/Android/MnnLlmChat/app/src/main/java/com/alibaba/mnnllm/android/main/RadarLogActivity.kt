package com.alibaba.mnnllm.android.main

import android.graphics.Color
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** Read-only list of what the Radar showed. Stored on this phone only. */
class RadarLogActivity : AppCompatActivity() {
    private val gold = Color.parseColor("#D4AF37")
    private val txt = Color.parseColor("#F2EBD3")
    private val dim = Color.parseColor("#CFC6A8")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        render()
    }

    private fun render() {
        val d = resources.displayMetrics.density
        val pad = (20 * d).toInt()
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#05070A"))
        root.setPadding(pad, pad * 2, pad, pad)
        fun tv(s: String, size: Float, color: Int, bold: Boolean = false) {
            val t = TextView(this); t.text = s; t.textSize = size; t.setTextColor(color)
            if (bold) t.setTypeface(null, android.graphics.Typeface.BOLD)
            t.setPadding(0, pad / 4, 0, pad / 4); root.addView(t)
        }
        tv("Radar activity", 24f, gold, true)
        tv("Every time the Radar showed something, written by this app. Kept on this phone only, never sent. " +
            "\"Claimed source\" is what the data says about itself and is not verified. The app cannot prove which program wrote a file.", 13f, dim)
        val items = RadarLog.read(this)
        if (items.isEmpty()) tv("Nothing recorded yet.", 14f, txt)
        for (o in items) {
            val claimed = o.optString("claimed")
            tv(
                "${o.optString("time")}  |  ${o.optString("how")}\n" +
                    "from: ${o.optString("origin")}\n" +
                    "claimed source (not verified): ${if (claimed.isBlank()) "none given" else claimed}\n" +
                    "shown: ${o.optInt("count")} items  ${o.optString("titles")}\n" +
                    "content hash: ${o.optString("hash")}",
                13f, txt
            )
        }
        val b = Button(this); b.text = "Clear log"; b.isAllCaps = false
        b.setTextColor(gold); b.setBackgroundColor(Color.parseColor("#1C1A14"))
        b.setOnClickListener { RadarLog.clear(this); render() }
        root.addView(b)
        val sv = ScrollView(this); sv.addView(root); setContentView(sv)
        GgInsets.padTopBottom(sv)
    }
}
