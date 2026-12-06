package com.alibaba.mnnllm.android.main

import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity

/**
 * Compare two downloaded local models (for example two quantization levels of the same model) on fixed
 * Egyptian-Arabic test prompts. Shows each answer and the time it took, side by side in order. He judges quality himself.
 * Everything runs on the phone. Nothing is scored automatically.
 */
class QuantCompareActivity : AppCompatActivity() {
    private val gold = Color.parseColor("#D4AF37")
    private val txt = Color.parseColor("#F2EBD3")
    private val dim = Color.parseColor("#CFC6A8")
    private val panel = Color.parseColor("#1C1A14")
    private lateinit var status: TextView
    private lateinit var out: TextView
    private lateinit var runBtn: Button
    private lateinit var sa: Spinner
    private lateinit var sb: Spinner
    private var ids: List<String> = emptyList()
    private var names: List<String> = emptyList()
    @Volatile private var busy = false

    private val prompts = listOf(
        "ازاي أرد على عميل بيقولي إن سعر الماكينة غالي؟ رد قصير بالمصري.",
        "اكتبلي رسالة واتساب قصيرة بالمصري أأجل بيها ميتينج لبكرة.",
        "اشرح لي في 3 جمل يعني إيه جنريتور ديزل 100 كيلو فولت أمبير.",
        "ترجم للإنجليزي: محتاج عرض سعر لموتور ٥٠٠ كيلو وات يوصل إسكندرية الأسبوع الجاي.",
        "لخص في سطرين: العميل عايز يشتري ماكينتين بس مستني الموافقة من الإدارة وقال هيرد آخر الأسبوع."
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.BLACK)
        root.setPadding(pad, pad * 2, pad, pad)
        fun tv(s: String, size: Float, color: Int, bold: Boolean = false): TextView {
            val t = TextView(this); t.text = s; t.textSize = size; t.setTextColor(color)
            if (bold) t.setTypeface(null, Typeface.BOLD)
            t.setPadding(0, pad / 4, 0, pad / 4)
            t.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            root.addView(t); return t
        }
        tv("Model compare", 24f, gold, true)
        tv("Pick two downloaded models (for example two quantization levels of the same model, such as 4-bit and 8-bit). The app runs 5 fixed Egyptian Arabic prompts on each and shows the answers with timing. You judge the quality. It takes a few minutes and loads each model in turn.", 13f, dim)
        val m = LocalLlm.models(); ids = m.map { it.first }; names = m.map { it.second }
        sa = Spinner(this); sb = Spinner(this)
        if (names.size >= 1) {
            val ad = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
            sa.adapter = ad; sb.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
            if (names.size > 1) sb.setSelection(1)
        }
        root.addView(sa); root.addView(sb)
        runBtn = Button(this); runBtn.text = "Run comparison"; runBtn.isAllCaps = false
        runBtn.setTextColor(Color.BLACK); runBtn.setBackgroundColor(gold)
        runBtn.setOnClickListener { go() }
        root.addView(runBtn)
        status = tv(if (names.size < 2) "Download at least two models first." else "", 13f, gold)
        runBtn.isEnabled = names.size >= 2
        out = tv("", 14f, txt); out.setTextIsSelectable(true)
        val sv = ScrollView(this); sv.setBackgroundColor(Color.BLACK); sv.addView(root); setContentView(sv)
        GgInsets.padTopBottom(sv)
    }

    private fun go() {
        if (busy) return
        val a = sa.selectedItemPosition; val b = sb.selectedItemPosition
        if (a == b) { status.text = "Pick two different models."; return }
        busy = true; runBtn.isEnabled = false; out.text = ""
        Thread {
            val log = StringBuilder()
            for ((mi, idx) in listOf(a, b).withIndex()) {
                log.append("=== ").append(if (mi == 0) "A: " else "B: ").append(names[idx]).append(" ===\n")
                for ((pi, p) in prompts.withIndex()) {
                    runOnUiThread { status.text = "Model " + (if (mi == 0) "A" else "B") + ", prompt " + (pi + 1) + " of " + prompts.size + "..." }
                    val t0 = System.currentTimeMillis()
                    val r = LocalLlm.run(ids[idx], "/no_think\n" + p) { }
                    val sec = (System.currentTimeMillis() - t0) / 1000.0
                    log.append("\n[").append(pi + 1).append("] ").append(p).append("\n")
                    log.append(r.second ?: r.first.trim()).append("\n(").append(String.format(java.util.Locale.US, "%.1f", sec)).append(" s, includes load time on the first prompt)\n")
                    val snap = log.toString()
                    runOnUiThread { out.text = snap }
                    if (r.second != null) break
                }
                log.append("\n")
            }
            runOnUiThread { busy = false; runBtn.isEnabled = true; status.text = "Done. Compare the answers yourself." }
        }.start()
    }
}
