package com.alibaba.mnnllm.android.main

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.alibaba.mnnllm.android.chat.GgCmdRunner

/**
 * First-run setup in one screen: checks Termux, walks the one step that cannot be automated,
 * tests the Termux bridge, installs Python/git/curl on tap, and recommends a brain for this phone.
 * Every download or install starts only from a button tap. Nothing here runs by itself.
 */
class GgSetupActivity : AppCompatActivity() {
    private val gold = Color.parseColor("#D4AF37")
    private val txt = Color.parseColor("#F2EBD3")
    private val dim = Color.parseColor("#CFC6A8")
    private lateinit var termuxStatus: TextView
    private lateinit var out: TextView
    private lateinit var brainInfo: TextView

    private fun termuxInstalled(): Boolean =
        runCatching { packageManager.getPackageInfo("com.termux", 0); true }.getOrDefault(false)

    private fun permOk(): Boolean =
        ContextCompat.checkSelfPermission(this, "com.termux.permission.RUN_COMMAND") == PackageManager.PERMISSION_GRANTED

    private fun ramGb(): Double {
        val mi = ActivityManager.MemoryInfo()
        (getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        return mi.totalMem / 1073741824.0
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
            if (bold) t.setTypeface(null, Typeface.BOLD)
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

        tv("GG setup", 24f, gold, true)
        tv("Two parts: connect Termux, then pick the brain. Each step starts only when you tap its button.", 13f, dim)

        tv("1. Termux", 18f, gold, true)
        termuxStatus = tv("", 14f, txt)
        btn("Get Termux (F-Droid page)", false) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://f-droid.org/packages/com.termux/")))
        }
        btn("Allow GG to run Termux commands", true) {
            if (permOk()) refresh() else androidx.core.app.ActivityCompat.requestPermissions(this, arrayOf("com.termux.permission.RUN_COMMAND"), 78)
        }
        btn("Copy the one line to paste in Termux", false) {
            val line = "mkdir -p ~/.termux && grep -q '^allow-external-apps=true' ~/.termux/termux.properties 2>/dev/null || echo 'allow-external-apps=true' >> ~/.termux/termux.properties"
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("gg-termux", line))
            out.text = "Copied. Open Termux, paste it, press enter, then close Termux fully and open it again. Android cannot do this step for GG."
        }
        btn("Open Termux", false) {
            val i = packageManager.getLaunchIntentForPackage("com.termux")
            if (i != null) startActivity(i) else out.text = "Termux is not installed."
        }
        btn("Test the Termux link", true) { runTest("echo GG-link-ok", "Termux link") }
        btn("Install Python, git and curl in Termux", false) {
            runTest("pkg install -y python git curl", "Install")
        }
        out = tv("", 12f, txt)
        out.typeface = Typeface.MONOSPACE
        out.setTextIsSelectable(true)

        tv("Voice", 18f, gold, true)
        btn("Voice replies after talking: " + (if (com.alibaba.mnnllm.android.chat.GgVoice.handsfree(this)) "ON (tap to turn off)" else "OFF (tap to turn on)"), false) {
            val v = !com.alibaba.mnnllm.android.chat.GgVoice.handsfree(this)
            com.alibaba.mnnllm.android.chat.GgVoice.setHandsfree(this, v)
            out.text = if (v) "Hands-free on: the mic button sends what you say and the answer is read aloud. Phone's own speech and voice, nothing paid." else "Hands-free off: the mic fills the text box and nothing is read aloud by itself."
        }
        btn("Read every reply aloud (typed too): " + (if (com.alibaba.mnnllm.android.chat.GgVoice.speakAll(this)) "ON" else "OFF") + " (tap to switch)", false) {
            val v = !com.alibaba.mnnllm.android.chat.GgVoice.speakAll(this)
            com.alibaba.mnnllm.android.chat.GgVoice.setSpeakAll(this, v)
            out.text = if (v) "Every reply is read aloud. Stop button silences it." else "Only replies to what you said by voice are read."
        }
        btn("Conversation mode (listen again after each spoken reply): " + (if (com.alibaba.mnnllm.android.chat.GgVoice.loop(this)) "ON" else "OFF") + " (tap to switch)", false) {
            val v = !com.alibaba.mnnllm.android.chat.GgVoice.loop(this)
            com.alibaba.mnnllm.android.chat.GgVoice.setLoop(this, v)
            out.text = if (v) "After GG finishes speaking it listens again until you stay silent or press stop." else "One question per tap on the mic."
        }
        tv("2. Brain", 18f, gold, true)
        brainInfo = tv("", 14f, txt)
        btn("Recommended for this phone: download", true) { openBrain(if (ramGb() >= 10.0) 0 else 1) }
        btn("Coding brain (small, 0.88 GB): download", false) { openBrain(3) }
        btn("Unrestricted brain (2.52 GB, weaker): download", false) { openBrain(2) }
        btn("See all brain choices", false) { startActivity(Intent(this, BrainSetupActivity::class.java)) }
        tv("The unrestricted brain is a community model with refusals removed. It answers more, but is less accurate and not official. GG's own limits (no spending, no scanning other people's networks, no password cracking) stay on whichever brain you pick.", 11f, dim)

        val sv = ScrollView(this); sv.addView(root); setContentView(sv)
        GgInsets.padTopBottom(sv)
        refresh()
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() {
        val ram = ramGb()
        termuxStatus.text = "Termux installed: " + (if (termuxInstalled()) "yes" else "NO") +
            "\nPermission to run commands: " + (if (permOk()) "yes" else "not yet") +
            "\nThen paste the copied line in Termux once (see the button), restart Termux, and test."
        val rec = if (ram >= 10.0) "all-round Qwen3-VL-4B (2.96 GB)" else "lighter Qwen3-1.7B (1.24 GB)"
        val free = filesDir.usableSpace / 1073741824.0
        brainInfo.text = "This phone: %.1f GB RAM, %.1f GB free storage.\nRecommended: %s. Needs Wi-Fi. A tap opens the download screen and starts it.".format(ram, free, rec)
    }

    private fun runTest(cmd: String, label: String) {
        out.text = "Running..."
        val err = GgCmdRunner.run(this, cmd, "setup") { r -> runOnUiThread { out.text = "$label done:\n" + r.take(1500) } }
        if (err != null) out.text = err
    }

    private fun openBrain(idx: Int) {
        val i = Intent(this, BrainSetupActivity::class.java)
        i.putExtra("sel", idx)
        i.putExtra("auto", true)
        startActivity(i)
    }
}
