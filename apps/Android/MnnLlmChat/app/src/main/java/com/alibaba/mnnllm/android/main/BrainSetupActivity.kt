package com.alibaba.mnnllm.android.main

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.alibaba.mls.api.download.DownloadState
import com.alibaba.mls.api.download.ModelDownloadManager
import com.alibaba.mnnllm.android.chat.ChatRouter
import com.alibaba.mnnllm.android.mainsettings.MainSettings
import com.alibaba.mls.api.source.ModelSources

/**
 * One flow for the on-phone brain: pick it, tap Download (nothing downloads before that tap), watch progress,
 * then tap Start chatting. Uses the app's own download manager and chat launcher. No model is bundled.
 */
class BrainSetupActivity : AppCompatActivity() {
    private data class Brain(val name: String, val bytes: Long, val line: String, val repo: String? = null)

    private val brains = listOf(
        Brain("Qwen3-VL-4B-Instruct-MNN", 2958468736L, "All-round: text and images, code, many languages. Needs about 7 GB of RAM."),
        Brain("Qwen3-1.7B-MNN", 1235523319L, "Lighter and faster, text only, weaker answers."),
        Brain("Qwen3-4B-abliterated-MNN", 2520637577L,
            "UNRESTRICTED community model (darkmaniac7 on Hugging Face, made from huihui-ai's abliterated Qwen3-4B, Apache-2.0). Text only. " +
            "Weaker than the all-round brain: it hallucinates more and has had its refusals removed, so it will answer things the others refuse and nothing guarantees it is right. " +
            "Not an official model. Needs about 8 GB of RAM. Always downloaded from Hugging Face, whatever the source button says.",
            "darkmaniac7/Qwen3-4B-abliterated-MNN"),
        Brain("Qwen2.5-Coder-1.5B-Instruct-MNN", 877574832L, "Official Alibaba coding model, small and fast, text only. Good for code help and Termux commands, weak at everything else. Apache-2.0."),
        Brain("Qwen2.5-Coder-7B-Instruct-MNN", 5516669176L, "Official Alibaba coding model, much stronger at code and scripts. Text only. Big: needs about 8 to 10 GB of free RAM and 5.5 GB of storage. Apache-2.0.")
    )
    private var sel = 0
    private val gold = Color.parseColor("#D4AF37")
    private val txt = Color.parseColor("#F2EBD3")
    private val dim = Color.parseColor("#CFC6A8")
    private lateinit var info: TextView
    private lateinit var detail: TextView
    private lateinit var status: TextView
    private lateinit var bar: ProgressBar
    private lateinit var go: Button
    private lateinit var start: Button
    private val handler = Handler(Looper.getMainLooper())
    private var started = false
    private var holdUntil = 0L

    private fun modelId(): String {
        val custom = brains[sel].repo
        if (custom != null) return ModelSources.sourceHuffingFace + "/" + custom
        val provider = MainSettings.getDownloadProviderString(this)
        val repo = if (provider == "HuggingFace") "taobao-mnn/${brains[sel].name}" else "MNN/${brains[sel].name}"
        return "$provider/$repo"
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!(System.currentTimeMillis() < holdUntil && !started)) refresh()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        val pad = (20 * d).toInt()
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#05070A"))
        root.setPadding(pad, pad, pad, pad)
        fun tv(s: String, size: Float, color: Int, bold: Boolean = false): TextView {
            val t = TextView(this); t.text = s; t.textSize = size; t.setTextColor(color)
            if (bold) t.setTypeface(null, android.graphics.Typeface.BOLD)
            t.setPadding(0, pad / 4, 0, pad / 4); root.addView(t); return t
        }
        // A disabled button has to look disabled: "Start chatting" used to look tappable with no model.
        val enabledStates = arrayOf(intArrayOf(android.R.attr.state_enabled), intArrayOf())
        fun btn(label: String, primary: Boolean, a: () -> Unit): Button {
            val b = Button(this); b.text = label; b.isAllCaps = false
            val textOn = if (primary) Color.BLACK else gold
            val textOff = if (primary) Color.parseColor("#4A4020") else Color.parseColor("#5C5340")
            b.setTextColor(ColorStateList(enabledStates, intArrayOf(textOn, textOff)))
            b.setBackgroundColor(if (primary) gold else Color.parseColor("#1C1A14"))
            val bgOn = if (primary) gold else Color.parseColor("#1C1A14")
            val bgOff = if (primary) Color.parseColor("#3A3016") else Color.parseColor("#121110")
            b.backgroundTintList = ColorStateList(enabledStates, intArrayOf(bgOn, bgOff))
            b.setOnClickListener { a() }
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = pad / 4; root.addView(b, lp); return b
        }
        tv("Brain setup", 24f, gold, true)
        tv("Downloads one model once, then runs fully on this phone. Nothing downloads until you tap Download.", 13f, dim)
        info = tv("", 16f, txt)
        btn("Choose: all-round (" + gb(brains[0].bytes) + ")", false) { if (!started) { sel = 0; refresh() } }
        btn("Choose: lighter (" + gb(brains[1].bytes) + ")", false) { if (!started) { sel = 1; refresh() } }
        btn("Choose: unrestricted, weaker (" + gb(brains[2].bytes) + ")", false) { if (!started) { sel = 2; refresh() } }
        btn("Choose: coding, small (" + gb(brains[3].bytes) + ")", false) { if (!started) { sel = 3; refresh() } }
        btn("Choose: coding, strong (" + gb(brains[4].bytes) + ")", false) { if (!started) { sel = 4; refresh() } }
        // The buttons that do something come before the long description, so Download is on screen
        // without scrolling.
        go = btn("Download", true) { startDownload() }
        start = btn("Start chatting with it", true) { startChat() }
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        bar.max = 1000
        root.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        status = tv("", 14f, txt)
        btn("Download source: Hugging Face", false) { MainSettings.setDownloadProvider(this, ModelSources.sourceHuffingFace); status.text = "Source set to Hugging Face. Tap Download."; holdUntil = System.currentTimeMillis() + 20000 }
        btn("Download source: ModelScope", false) { MainSettings.setDownloadProvider(this, ModelSources.sourceModelScope); status.text = "Source set to ModelScope. Tap Download."; holdUntil = System.currentTimeMillis() + 20000 }
        btn("Test connection", false) { testConnection() }
        btn("Pause download", false) { runCatching { ModelDownloadManager.getInstance(this).pauseDownload(modelId()) } }
        detail = tv("", 13f, dim)
        val sv = ScrollView(this); sv.addView(root); setContentView(sv)
        GgInsets.padTopBottom(sv)
        sel = intent.getIntExtra("sel", 0).coerceIn(0, brains.size - 1)
        refresh()
        if (intent.getBooleanExtra("auto", false)) {
            val st = runCatching { ModelDownloadManager.getInstance(this).getDownloadInfo(modelId())?.downloadState }.getOrNull()
            if (st == null || st == DownloadState.NOT_START || st == DownloadState.DOWNLOAD_FAILED || st == DownloadState.DOWNLOAD_PAUSED) startDownload()
        }
    }

    override fun onResume() { super.onResume(); handler.post(tick) }
    override fun onPause() { super.onPause(); handler.removeCallbacks(tick) }

    private fun startDownload() {
        go.isEnabled = false
        started = true
        try {
            ModelDownloadManager.getInstance(this).startDownload(modelId())
            status.text = "Starting the download..."
        } catch (e: Exception) {
            started = false; go.isEnabled = true
            status.text = "Could not start: ${e.javaClass.simpleName}: ${e.message}"
        }
    }

    private fun startChat() {
        try {
            ChatRouter.startRun(this, modelId(), null, null)
        } catch (e: Exception) {
            status.text = "Could not open the chat: ${e.javaClass.simpleName}: ${e.message}"
        }
    }

    private fun testConnection() {
        holdUntil = System.currentTimeMillis() + 60000
        status.text = "Testing the connection (up to 10 seconds each)..."
        val targets = listOf(
            "Hugging Face" to "https://huggingface.co/taobao-mnn/Qwen3-1.7B-MNN/resolve/main/config.json",
            "ModelScope" to "https://modelscope.cn/api/v1/models/MNN/Qwen3-1.7B-MNN",
            "Model list" to "https://meta.alicdn.com/data/mnn/apis/model_market.json"
        )
        Thread {
            val sb = StringBuilder("Source now: ${MainSettings.getDownloadProviderString(this)}\n")
            for ((n, u) in targets) {
                val t0 = System.currentTimeMillis()
                val r = try {
                    val c = java.net.URL(u).openConnection() as java.net.HttpURLConnection
                    c.connectTimeout = 10000; c.readTimeout = 10000; c.instanceFollowRedirects = true
                    c.setRequestProperty("User-Agent", "GG-Android")
                    val code = c.responseCode; c.disconnect()
                    if (code in 200..299) "OK" else "HTTP $code"
                } catch (e: Exception) { "FAILED " + e.javaClass.simpleName + ": " + (e.message ?: "") }
                sb.append("$n: $r (${System.currentTimeMillis() - t0} ms)\n")
            }
            val free = filesDir.usableSpace / 1073741824.0
            sb.append("Free storage: %.1f GB".format(free))
            runOnUiThread { status.text = sb.toString() }
        }.start()
    }

    private fun mb(b: Long) = "%.0f MB".format(b / 1048576.0)

    /** One size format for the whole screen, so a model never shows two different numbers. */
    private fun gb(bytes: Long) = "%.2f GB".format(bytes / 1073741824.0)

    private fun refresh() {
        val b = brains[sel]
        info.text = b.name + "  ·  " + gb(b.bytes)
        detail.text = b.line
        val di = runCatching { ModelDownloadManager.getInstance(this).getDownloadInfo(modelId()) }.getOrNull()
        val st = di?.downloadState ?: DownloadState.NOT_START
        bar.progress = ((di?.progress ?: 0.0) * 1000).toInt().coerceIn(0, 1000)
        start.isEnabled = st == DownloadState.DOWNLOAD_SUCCESS
        when (st) {
            DownloadState.DOWNLOAD_SUCCESS -> { go.isEnabled = false; go.text = "Downloaded"; status.text = "Ready. Tap Start chatting." }
            DownloadState.DOWNLOADING, DownloadState.PREPARING -> {
                started = true; go.isEnabled = false; go.text = "Downloading..."
                status.text = "%.1f%%  %s of %s  %s".format((di?.progress ?: 0.0) * 100, mb(di?.savedSize ?: 0), mb(di?.totalSize ?: b.bytes), di?.speedInfo ?: "")
            }
            DownloadState.DOWNLOAD_FAILED -> {
                started = false; go.isEnabled = true; go.text = "Download again"
                status.text = "Download failed: ${di?.errorMessage ?: di?.errorException?.let { it.javaClass.simpleName + ": " + it.message } ?: "no reason given"}"
            }
            DownloadState.DOWNLOAD_PAUSED -> { started = false; go.isEnabled = true; go.text = "Resume download"; status.text = "Paused at %.1f%%.".format((di?.progress ?: 0.0) * 100) }
            else -> { if (!started) { go.isEnabled = true; go.text = "Download (" + gb(b.bytes) + ")"; status.text = "Not downloaded yet." } }
        }
    }
}
