package com.alibaba.mnnllm.android.main

import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.alibaba.mnnllm.android.chat.GgCmdRunner
import org.json.JSONObject

/**
 * Tools catalogue: a list read from assets/gg_tools.json. Tap a row to see the exact Termux commands,
 * then tap Install to run them one by one through the same runner, log and stop lock as everything else.
 * Nothing runs without that second tap.
 */
class GgToolsCatalogActivity : AppCompatActivity() {
    private val gold = Color.parseColor("#D4AF37")
    private val txt = Color.parseColor("#F2EBD3")
    private val dim = Color.parseColor("#CFC6A8")
    private lateinit var detail: TextView
    private lateinit var installBtn: Button
    private lateinit var out: TextView
    private var steps: List<String> = emptyList()
    private var running = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (20 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#05070A"))
        root.setPadding(pad, pad * 2, pad, pad)
        fun tv(s: String, size: Float, color: Int, bold: Boolean = false): TextView {
            val t = TextView(this); t.text = s; t.textSize = size; t.setTextColor(color)
            if (bold) t.setTypeface(null, Typeface.BOLD)
            t.setPadding(0, pad / 4, 0, pad / 4); root.addView(t); return t
        }
        fun btn(label: String, primary: Boolean, a: () -> Unit): Button {
            val b = Button(this); b.text = label; b.isAllCaps = false; b.setTextColor(if (primary) Color.BLACK else gold)
            b.setBackgroundColor(if (primary) gold else Color.parseColor("#1C1A14")); b.setOnClickListener { a() }
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = pad / 4; root.addView(b, lp); return b
        }
        tv("كتالوج الأدوات", 24f, gold, true)
        tv("دوس على أداة تشوف الأمر بالظبط، وبعدين دوس تثبيت. مفيش حاجة بتتثبت من غير الضغطة التانية. بتتنفذ في Termux وبتتسجل في سجل الأوامر. استخدمها على شبكتك وأجهزتك إنت بس.", 13f, dim)
        detail = tv("", 14f, txt)
        installBtn = btn("تثبيت", true) { install() }
        installBtn.visibility = android.view.View.GONE
        out = tv("", 12f, txt)
        out.typeface = Typeface.MONOSPACE
        out.setTextIsSelectable(true)
        val list = try {
            val j = JSONObject(assets.open("gg_tools.json").bufferedReader().readText())
            j.getJSONArray("tools")
        } catch (e: Exception) { tv("مقدرتش أقرا قائمة الأدوات: " + e.javaClass.simpleName, 13f, txt); null }
        if (list != null) for (i in 0 until list.length()) {
            val o = list.getJSONObject(i)
            val name = o.optString("name")
            val desc = o.optString("desc")
            val st = o.optJSONArray("steps")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
            val note = o.optString("note")
            btn(name + "\n" + desc, false) {
                if (running) return@btn
                steps = st
                out.text = ""
                detail.text = name + "\n\nالأوامر اللي هتتنفذ بالترتيب:\n" + st.joinToString("\n") { "$ " + it } +
                    (if (note.isNotBlank()) "\n\nملاحظة: " + note else "") +
                    "\n\nكل أمر بيقف بعد 5 دقايق كحد أقصى."
                installBtn.visibility = if (st.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
            }
        }
        val sv = ScrollView(this); sv.addView(root); setContentView(sv)
        GgInsets.padTopBottom(sv)
    }

    private fun install() {
        if (running || steps.isEmpty()) return
        running = true
        installBtn.isEnabled = false
        out.text = ""
        runStep(0)
    }

    private fun finish(msg: String) {
        running = false
        installBtn.isEnabled = true
        out.append("\n" + msg)
    }

    private fun runStep(i: Int) {
        if (i >= steps.size) { finish("خلص."); return }
        val cmd = steps[i]
        out.append("\n$ " + cmd + "\nشغال...")
        val err = GgCmdRunner.run(this, cmd, "catalogue") { r ->
            runOnUiThread {
                out.append("\n" + r.takeLast(1200))
                val exit = Regex("exit code (-?\\d+)").find(r)?.groupValues?.get(1)
                if (exit != null && exit != "0") finish("وقف: الأمر رجّع كود $exit.") else runStep(i + 1)
            }
        }
        if (err != null) finish(err)
    }
}
