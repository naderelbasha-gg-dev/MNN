package com.alibaba.mnnllm.android.main

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/**
 * GG team screen: the manager splits a request, free models do the parts, one reply comes back.
 * The parts list shows each part, who is working on it and its state.
 * The run button shows the exact text and every destination before anything is sent.
 */
class GgTeamActivity : AppCompatActivity() {

    private val gold = Color.parseColor("#D4AF37")
    private val txt = Color.parseColor("#F2EBD3")
    private val dim = Color.parseColor("#CFC6A8")
    private val pad get() = (20 * resources.displayMetrics.density).toInt()

    private lateinit var input: EditText
    private lateinit var info: TextView
    private lateinit var status: TextView
    private lateinit var partsBox: LinearLayout
    private lateinit var result: TextView
    private lateinit var runBtn: Button
    private lateinit var stopBtn: Button

    private val rows = HashMap<Int, TextView>()
    private var running = false
    @Volatile private var stopFlag = false
    private var readyLabels: List<String> = emptyList()
    private var localModel = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#05070A"))
        root.setPadding(pad, pad * 2, pad, pad)

        fun tv(text: String, size: Float, color: Int, bold: Boolean = false): TextView {
            val t = TextView(this)
            t.text = text
            t.textSize = size
            t.setTextColor(color)
            if (bold) t.setTypeface(null, Typeface.BOLD)
            t.setPadding(0, pad / 3, 0, pad / 3)
            root.addView(t)
            return t
        }

        fun btn(label: String, primary: Boolean, a: () -> Unit): Button {
            val b = Button(this)
            b.text = label
            b.isAllCaps = false
            b.setTextColor(if (primary) Color.BLACK else gold)
            b.setBackgroundColor(if (primary) gold else Color.parseColor("#1C1A14"))
            b.setOnClickListener { a() }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = pad / 3
            root.addView(b, lp)
            return b
        }

        tv("فريق جي جي — مدير ومندوبين", 22f, gold, true)
        info = tv("بجرّب المفاتيح...", 13f, dim)

        input = EditText(this)
        input.hint = "اكتب الطلب هنا، وجي جي هيقسّمه على مندوبين"
        input.setTextColor(txt)
        input.setHintTextColor(dim)
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        input.minLines = 3
        input.setBackgroundColor(Color.parseColor("#111214"))
        root.addView(input)

        runBtn = btn("شغّل الفريق", true) { confirmAndRun() }
        stopBtn = btn("إيقاف", false) { stopFlag = true }
        stopBtn.isEnabled = false
        btn("مفاتيح الكلاود", false) {
            startActivity(Intent(this, CloudPickerActivity::class.java))
        }

        status = tv("", 13f, dim)
        tv("الأجزاء", 16f, gold, true)
        partsBox = LinearLayout(this)
        partsBox.orientation = LinearLayout.VERTICAL
        root.addView(partsBox)

        tv("الرد النهائي", 16f, gold, true)
        result = tv("", 15f, txt)
        result.setTextIsSelectable(true)
        btn("انسخ الرد", false) { copyResult() }

        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)
        GgInsets.padTopBottom(scroll)
        loadReadiness()
    }

    private fun loadReadiness() {
        Thread {
            val ready = GgTeam.ready(this).map { it.label + " (" + it.model + ")" }
            val miss = GgTeam.missing(this)
            val local = GgTeam.localModel(this)
            runOnUiThread {
                readyLabels = ready
                localModel = local
                val sb = StringBuilder()
                sb.append(if (ready.isEmpty()) "مفيش مفتاح مجاني محفوظ."
                else "المندوبين المتاحين: " + ready.joinToString(" · "))
                if (miss.isNotEmpty()) sb.append("\nناقص: ").append(miss.joinToString(" · "))
                sb.append("\nDeepSeek وQwen Cloud مدفوعين بالاستخدام، فالفريق مش بيستخدمهم. أي مفتاح مدفوع مش هيتنده.")
                if (ready.isEmpty() && local.isNotEmpty()) {
                    sb.append("\nهيشتغل على الموديل اللي على الموبايل بس، من غير إنترنت.")
                }
                if (ready.isEmpty() && local.isEmpty()) {
                    sb.append("\nافتح \"مفاتيح الكلاود\" وحط مفتاح Groq أو Google AI Studio المجاني واقبل تنبيه البيانات.")
                }
                info.text = sb.toString()
                runBtn.isEnabled = ready.isNotEmpty() || local.isNotEmpty()
            }
        }.start()
    }

    private fun confirmAndRun() {
        if (running) return
        val req = input.text.toString().trim()
        if (req.isEmpty()) {
            Toast.makeText(this, "اكتب الطلب الأول", Toast.LENGTH_SHORT).show()
            return
        }
        val dests = if (readyLabels.isEmpty()) "الموديل اللي على الموبايل (مفيش إنترنت)"
        else readyLabels.joinToString(" · ")
        AlertDialog.Builder(this)
            .setTitle("هيتبعت لمين؟")
            .setMessage("النص اللي هيتبعت:\n" + req + "\n\nهيوصل لـ: " + dests +
                "\n\nمجاني بس، مفيش مفتاح مدفوع. المدير هيقسّم الطلب، وكل جزء هيتعمل عند مندوب، " +
                "وبعدين الرد بيتجمع في نص واحد. مفيش حاجة بتتبعت غير بالضغط ده.")
            .setPositiveButton("ابعت وشغّل") { _, _ -> start(req) }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun start(req: String) {
        running = true
        stopFlag = false
        runBtn.isEnabled = false
        stopBtn.isEnabled = true
        partsBox.removeAllViews()
        rows.clear()
        result.text = ""
        status.text = "بيبدأ..."

        val onPlan: (List<GgTeam.Part>) -> Unit = { parts -> runOnUiThread { render(parts) } }
        val onUpdate: (GgTeam.Part) -> Unit = { p ->
            runOnUiThread { rows[p.n]?.text = rowText(p) }
        }
        val onStep: (String) -> Unit = { s -> runOnUiThread { status.text = s } }

        Thread {
            val out = try {
                GgTeam.run(this, req, onPlan, onUpdate, onStep) { stopFlag }
            } catch (e: Throwable) {
                "وقفت بمشكلة: " + e.javaClass.simpleName
            }
            runOnUiThread {
                running = false
                runBtn.isEnabled = true
                stopBtn.isEnabled = false
                status.text = if (stopFlag) "اتوقف" else "خلص"
                result.text = out
            }
        }.start()
    }

    private fun render(parts: List<GgTeam.Part>) {
        partsBox.removeAllViews()
        rows.clear()
        for (p in parts) {
            val t = TextView(this)
            t.setTextColor(txt)
            t.textSize = 14f
            t.setPadding(0, pad / 3, 0, pad / 3)
            t.text = rowText(p)
            partsBox.addView(t)
            rows[p.n] = t
        }
    }

    private fun rowText(p: GgTeam.Part): String {
        val sb = StringBuilder()
        sb.append("جزء ").append(p.n).append(" — ").append(p.title).append("\n")
        sb.append("المندوب: ").append(if (p.member.isBlank()) "—" else p.member)
        sb.append(" · ").append(p.state)
        if (p.answer.isNotBlank()) sb.append("\n").append(p.answer.take(500))
        return sb.toString()
    }

    private fun copyResult() {
        val t = result.text.toString()
        if (t.isBlank()) return
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("GG team", t))
        Toast.makeText(this, "اتنسخ", Toast.LENGTH_SHORT).show()
    }
}
