package com.alibaba.mnnllm.android.main

import android.app.ActivityManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.StatFs
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.PreferenceManager
import com.alibaba.mls.api.download.ModelDownloadManager
import com.alibaba.mnnllm.android.mainsettings.MainSettings

/**
 * First-run device check. Reads RAM, free storage and CPU, runs a short CPU test,
 * and recommends an official Qwen3 MNN model size. Nothing is downloaded until
 * the user taps the download button.
 */
class DeviceCheckActivity : AppCompatActivity() {

    private data class Option(val name: String, val sizeBytes: Long, val minRamGb: Double, val note: String)

    private val options = listOf(
        Option("Qwen3-0.6B-MNN", 454473462L, 0.0, "Smallest. Fast, but weak answers."),
        Option("Qwen3-1.7B-MNN", 1235523319L, 4.0, "Small. Good for simple tasks."),
        Option("Qwen3-4B-MNN", 2713766604L, 7.0, "Balanced. Best fit for most 8 to 12 GB phones."),
        Option("Qwen3-8B-MNN", 5510449914L, 11.0, "Biggest. Slower and hotter, needs 12 GB or more.")
    )

    private val gold = Color.parseColor("#D4AF37")
    private val text = Color.parseColor("#F2EBD3")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val ramGb = mi.totalMem / 1073741824.0
        val availGb = mi.availMem / 1073741824.0
        val stat = StatFs(filesDir.absolutePath)
        val freeBytes = stat.availableBytes
        val freeGb = freeBytes / 1073741824.0
        val cores = Runtime.getRuntime().availableProcessors()
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.BLACK)
        val pad = (20 * resources.displayMetrics.density).toInt()
        root.setPadding(pad, pad * 2, pad, pad)

        fun tv(s: String, size: Float, color: Int, bold: Boolean = false): TextView {
            val t = TextView(this)
            t.text = s
            t.textSize = size
            t.setTextColor(color)
            if (bold) t.setTypeface(null, Typeface.BOLD)
            t.setPadding(0, pad / 3, 0, pad / 3)
            root.addView(t)
            return t
        }

        tv("Device check", 26f, gold, true)
        tv("RAM: %.1f GB total, %.1f GB free now".format(ramGb, availGb), 16f, text)
        tv("Free storage: %.1f GB".format(freeGb), 16f, text)
        tv("CPU: $cores cores, $abi", 16f, text)
        val speedView = tv("Speed test: running...", 16f, text)

        // Recommendation: biggest option that fits RAM and storage (size + 30% room).
        var rec = options[0]
        for (o in options) {
            if (ramGb >= o.minRamGb && freeBytes > (o.sizeBytes * 1.3).toLong()) rec = o
        }
        // Prefer 4B over 8B as the default; 8B is only offered as a note.
        if (rec.name == "Qwen3-8B-MNN") rec = options[2]

        tv("Recommended: ${rec.name}", 20f, gold, true)
        tv("Download size: %.2f GB. %s".format(rec.sizeBytes / 1073741824.0, rec.note), 15f, text)
        if (ramGb >= 11.0 && freeBytes > (options[3].sizeBytes * 1.3).toLong()) {
            tv("Your phone could also try Qwen3-8B-MNN (5.5 GB). It will be slower and hotter. Choose it later in the Models tab if you want it.", 14f, Color.parseColor("#CFC6A8"))
        }
        tv("The speed number above is only a rough CPU test, not model speed. Real tokens per second can only be measured after a model is downloaded, using the app's own benchmark.", 13f, Color.parseColor("#CFC6A8"))

        val download = Button(this)
        download.text = "Download ${rec.name}"
        download.setTextColor(Color.BLACK)
        download.setBackgroundColor(gold)
        download.setOnClickListener {
            download.isEnabled = false
            val provider = MainSettings.getDownloadProviderString(this)
            val repo = if (provider == "HuggingFace") "taobao-mnn/${rec.name}" else "MNN/${rec.name}"
            try {
                ModelDownloadManager.getInstance(this).startDownload("$provider/$repo")
                markDone()
                download.text = "Download started. Progress is in the Models tab."
            } catch (e: Exception) {
                download.isEnabled = true
                download.text = "Could not start: ${e.message}. Try the Models tab."
            }
        }
        // Extra: the all-round brain (text + images). Added on top; the buttons above stay as they were.
        val vlName = "Qwen3-VL-4B-Instruct-MNN"
        val vlBytes = 2958468736L
        val vlFits = ramGb >= 7.0 && freeBytes > (vlBytes * 1.3).toLong()
        tv("All-round brain: $vlName", 18f, gold, true)
        tv("Download size: %.2f GB. Reads images and text, handles code and many languages including Arabic. It is a 4-billion-parameter model squeezed to 4 bits, so it is clearly weaker than big cloud models, and replies on a phone are slow (a few words per second is normal). It needs about 7 GB or more of RAM.".format(vlBytes / 1073741824.0), 14f, Color.parseColor("#CFC6A8"))
        val vl = Button(this)
        vl.text = if (vlFits) "Download $vlName" else "Not enough RAM or storage for $vlName"
        vl.isEnabled = vlFits
        vl.setTextColor(Color.BLACK)
        vl.setBackgroundColor(gold)
        vl.setOnClickListener {
            vl.isEnabled = false
            val provider = MainSettings.getDownloadProviderString(this)
            val repo = if (provider == "HuggingFace") "taobao-mnn/$vlName" else "MNN/$vlName"
            try {
                ModelDownloadManager.getInstance(this).startDownload("$provider/$repo")
                markDone()
                vl.text = "Download started. Progress is in the Models tab."
            } catch (e: Exception) {
                vl.isEnabled = true
                vl.text = "Could not start: ${e.message}. Try the Models tab."
            }
        }
        val skip = Button(this)
        skip.text = "Skip, I will choose a model myself"
        skip.setTextColor(gold)
        skip.setBackgroundColor(Color.parseColor("#1C1A14"))
        skip.setOnClickListener { markDone(); finish() }
        val close = Button(this)
        close.text = "Done"
        close.setTextColor(gold)
        close.setBackgroundColor(Color.parseColor("#1C1A14"))
        close.setOnClickListener { markDone(); finish() }
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.topMargin = pad
        root.addView(download, lp)
        root.addView(vl, lp)
        root.addView(skip, lp)
        root.addView(close, lp)

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Color.BLACK)
        scroll.addView(root)
        setContentView(scroll)

        // Short CPU test on a background thread (about 1.5 seconds, single thread).
        Thread {
            val end = System.nanoTime() + 1_500_000_000L
            var n = 0L
            var x = 1.0001
            while (System.nanoTime() < end) {
                for (i in 0 until 100000) { x = x * 1.0000001 + 0.0000001; if (x > 1e6) x = 1.0001 }
                n += 100000
            }
            val mops = n / 1.5 / 1_000_000.0
            runOnUiThread { speedView.text = "Speed test: %.0f million simple ops per second (one core, rough)".format(mops) }
        }.start()
    }

    private fun markDone() {
        PreferenceManager.getDefaultSharedPreferences(this).edit().putBoolean(PREF_DONE, true).apply()
    }

    companion object {
        const val PREF_DONE = "device_check_done"
    }
}
