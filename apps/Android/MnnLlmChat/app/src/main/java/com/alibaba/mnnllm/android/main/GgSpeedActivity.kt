// GG speed screen: one place to see what the phone actually managed, and to change the settings
// that decide it. Every value here is written to the model's own custom_config.json, so the next
// time the chat opens the model it loads with them. Nothing is guessed: the numbers come straight
// from the engine's metrics for the last reply.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.main

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.alibaba.mnnllm.android.chat.GgSpeed
import com.alibaba.mnnllm.android.modelsettings.ModelConfig
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class GgSpeedActivity : AppCompatActivity() {

    private val gold = Color.parseColor("#D4AF37")
    private val txt = Color.parseColor("#F2EBD3")
    private val dim = Color.parseColor("#CFC6A8")

    private lateinit var live: TextView
    private lateinit var current: TextView
    private lateinit var note: TextView
    private lateinit var mmapWarn: TextView
    private var cfg: ModelConfig? = null
    private var modelId: String? = null

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            refreshLive()
            handler.postDelayed(this, 1000)
        }
    }

    private val backends = listOf("cpu", "opencl")
    // GG: fp16, the model's own precision. Never fp32 here.
    private val ggFastPrecision = "low"

    private val precisions = listOf("low", "high")
    private val memories = listOf("low", "normal", "high")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        val pad = (20 * d).toInt()

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#05070A"))
        root.setPadding(pad, pad * 2, pad, pad * 2)

        fun tv(text: String, size: Float, color: Int, bold: Boolean = false): TextView {
            val t = TextView(this)
            t.text = text
            t.textSize = size
            t.setTextColor(color)
            if (bold) t.setTypeface(null, Typeface.BOLD)
            t.setPadding(0, pad / 4, 0, pad / 4)
            root.addView(t)
            return t
        }

        fun btn(label: String, primary: Boolean = false, action: () -> Unit) {
            val b = Button(this)
            b.text = label
            b.isAllCaps = false
            b.setTextColor(if (primary) Color.BLACK else gold)
            b.backgroundTintList = android.content.res.ColorStateList.valueOf(
                if (primary) gold else Color.parseColor("#1C1A14"))
            b.setOnClickListener { action() }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = pad / 3
            root.addView(b, lp)
        }

        tv("سرعة جي جي", 24f, gold, true)
        tv("الأرقام دي من المحرك نفسه، آخر رد اتعمل على الموبايل. مش تقديرات.", 13f, dim)

        live = tv("لسه مفيش قياس. ابعت رسالة في الشات وارجع هنا.", 15f, txt)

        tv("الإعدادات الحالية للموديل", 17f, gold, true)
        current = tv("", 14f, txt)

        tv("إعداد جاهز", 17f, gold, true)
        // GG: precision "high" is fp32, which is slower and heavier than the model's own fp16.
        // The fastest preset was asking for the slowest arithmetic.
        btn("أسرع", true) { preset("cpu", bigCores(), ggFastPrecision, "normal", true) }
        btn("متوازن") { preset("cpu", bigCores(), ggFastPrecision, "low", true) }
        btn("أوفر رام") { preset("cpu", 4, "low", "low", true) }

        tv("تغيير بند بند", 17f, gold, true)
        btn("الباكند: بدّل") { cycleBackend() }
        btn("عدد الأنوية: بدّل") { cycleThreads() }
        btn("الدقة: بدّل") { cyclePrecision() }
        btn("وضع الذاكرة: بدّل") { cycleMemory() }
        btn("mmap: بدّل") { toggleMmap() }
        mmapWarn = tv("لو قفلت mmap، وزن الموديل كله لازم يبقى في الرام. لو رام الموبايل مش كفاية، التطبيق هيقفل.", 13f, dim)
        btn("كاش البرومبت: بدّل") { toggleCache() }

        note = tv("", 13f, dim)

        val scroll = ScrollView(this)
        scroll.isFillViewport = true
        scroll.addView(root)
        setContentView(scroll)
        GgInsets.padTopBottom(scroll)

        load()
    }

    override fun onResume() {
        super.onResume()
        handler.post(tick)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
    }

    private fun bigCores(): Int = GgCpu.bigCores()

    private fun load() {
        modelId = GgSpeed.modelId
        val id = modelId
        if (id.isNullOrEmpty()) {
            current.text = "افتح الشات الأول مرة واحدة، وبعد كده الشاشة دي هتعرف الموديل اللي بيشتغل."
            note.text = ""
            return
        }
        cfg = ModelConfig.loadConfig(id)
        if (cfg == null) {
            current.text = "مش لاقي إعدادات الموديل ($id). نزّله من شاشة المخ الأول."
            note.text = ""
            return
        }
        showCurrent()
        note.text = "أي تغيير هنا بيتحفظ للموديل ده، وبيتطبق لما تقفل الشات وتفتحه تاني."
        refreshLive()
    }

    private fun showCurrent() {
        val c = cfg ?: return
        current.text = "الباكند: ${c.backendType ?: "cpu"}  |  الأنوية: ${c.threadNum ?: bigCores()}\n" +
                "الدقة: ${c.precision ?: "low"}  |  الذاكرة: ${c.memory ?: "low"}\n" +
                "mmap: ${if (mmapOff()) "مقفول (خطر)" else "شغال"}  |  " +
                "كاش البرومبت: ${if (c.promptCache == true) "شغال" else "مقفول"}\n" +
                "أنوية الموبايل السريعة: ${bigCores()}"
    }

    private fun save() {
        val c = cfg ?: return
        val id = modelId ?: return
        val ok = ModelConfig.saveConfig(ModelConfig.getExtraConfigFile(id), c)
        showCurrent()
        note.text = if (ok)
            "اتحفظ. اقفل الشات وافتحه تاني عشان الموديل يتحمل بالإعداد الجديد."
        else
            "مش عارف أحفظ الإعدادات. جرّب تاني."
    }

    private fun preset(backend: String, threads: Int, precision: String, memory: String, cache: Boolean) {
        val c = cfg ?: return
        c.backendType = backend
        c.threadNum = threads
        c.precision = precision
        c.memory = memory
        // No preset ever turns mmap off. It is the one setting that can close the app on its own.
        c.useMmap = true
        c.promptCache = cache
        save()
    }

    private fun mmapOff(): Boolean =
        getSharedPreferences("gg_speed", Context.MODE_PRIVATE).getBoolean("mmap_off", false)

    private fun toggleMmap() {
        val nowOff = !mmapOff()
        getSharedPreferences("gg_speed", Context.MODE_PRIVATE).edit()
            .putBoolean("mmap_off", nowOff).apply()
        val c = cfg
        if (c != null) {
            c.useMmap = !nowOff
            save()
        } else {
            showCurrent()
        }
        note.text = if (nowOff)
            "mmap مقفول. ده ممكن يقفل التطبيق لو رام الموبايل مش كفاية. لو حصل، ارجع شغّله."
        else
            "mmap شغال تاني. اقفل الشات وافتحه عشان يتحمل بالإعداد ده."
    }

    private fun cycleBackend() {
        val c = cfg ?: return
        val i = backends.indexOf(c.backendType ?: "cpu")
        c.backendType = backends[(if (i < 0) 0 else i + 1) % backends.size]
        save()
    }

    private fun cycleThreads() {
        val c = cfg ?: return
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(4)
        val now = c.threadNum ?: 4
        c.threadNum = when {
            now < 4 -> 4
            now < 6 -> 6
            now < 8 -> 8
            else -> 2.coerceAtMost(cores)
        }
        save()
    }

    private fun cyclePrecision() {
        val c = cfg ?: return
        val i = precisions.indexOf(c.precision ?: "low")
        c.precision = precisions[(if (i < 0) 0 else i + 1) % precisions.size]
        save()
    }

    private fun cycleMemory() {
        val c = cfg ?: return
        val i = memories.indexOf(c.memory ?: "low")
        c.memory = memories[(if (i < 0) 0 else i + 1) % memories.size]
        save()
    }

    private fun toggleCache() {
        val c = cfg ?: return
        c.promptCache = c.promptCache != true
        save()
    }

    private fun refreshLive() {
        if (!GgSpeed.hasNumbers()) {
            live.text = "لسه مفيش قياس. ابعت رسالة في الشات وارجع هنا."
            return
        }
        val at = SimpleDateFormat("HH:mm", Locale.US).format(Date(GgSpeed.lastAt))
        live.text = String.format(
            Locale.US,
            "آخر رد الساعة %s\n" +
                "البريفيل: %d توكن في %.1f ثانية = %.2f توكن/ثانية\n" +
                "التوليد: %d توكن في %.1f ثانية = %.2f توكن/ثانية",
            at, GgSpeed.promptTokens, GgSpeed.prefillSeconds, GgSpeed.prefillTokS,
            GgSpeed.decodeTokens, GgSpeed.decodeSeconds, GgSpeed.decodeTokS)
    }
}
