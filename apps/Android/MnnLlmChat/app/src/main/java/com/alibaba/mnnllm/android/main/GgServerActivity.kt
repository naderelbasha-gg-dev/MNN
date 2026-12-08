package com.alibaba.mnnllm.android.main

import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** Settings for his own OpenAI-compatible server. Nothing is sent until he taps Test or sends a chat message routed to it. */
class GgServerActivity : AppCompatActivity() {
    private val gold = Color.parseColor("#D4AF37")
    private val txt = Color.parseColor("#F2EBD3")
    private val dim = Color.parseColor("#CFC6A8")
    private lateinit var urlBox: EditText
    private lateinit var modelBox: EditText
    private lateinit var keyBox: EditText
    private lateinit var status: TextView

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
        fun field(hint: String, value: String): EditText {
            val e = EditText(this); e.setTextColor(txt); e.setHintTextColor(dim); e.hint = hint; e.setText(value)
            e.isSingleLine = true; e.setBackgroundColor(Color.parseColor("#0B0E12")); root.addView(e); return e
        }
        fun btn(label: String, primary: Boolean, a: () -> Unit) {
            val b = Button(this); b.text = label; b.isAllCaps = false
            b.setTextColor(if (primary) Color.BLACK else gold)
            b.setBackgroundColor(if (primary) gold else Color.parseColor("#1C1A14"))
            b.setOnClickListener { a() }
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = pad / 4; root.addView(b, lp)
        }
        tv("GG own server", 24f, gold, true)
        tv("Point GG at your own Ollama, llama.cpp, vLLM or LM Studio server (any OpenAI-style API). The phone brain stays the default. GG adds no filter of its own on this route: what the server's model does is up to it.", 13f, dim)
        tv("Base URL (for Ollama: http://PC-address:11434)", 12f, dim)
        urlBox = field("http://192.168.1.10:11434", GgServer.url(this))
        tv("Model name (for Ollama, the name from 'ollama list')", 12f, dim)
        modelBox = field("qwen2.5:14b", GgServer.model(this))
        tv("API key (optional, leave empty for Ollama)" + if (GgServer.hasKey(this)) " - a key is saved" else "", 12f, dim)
        keyBox = field("key", "")
        keyBox.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        btn("Save", true) { save(null); status.text = "Saved." }
        btn("Test the server", false) { test() }
        btn("Remove saved key", false) { GgServer.clearKey(this); status.text = "Key removed." }
        tv("Which messages go to the server", 14f, gold, true)
        btn("Phone brain only (default)", false) { save("off"); status.text = "Route: phone brain only." }
        btn("Heavy work only: long messages and code", false) { save("heavy"); status.text = "Route: long messages (over 300 characters) and code go to your server, the rest stay on the phone." }
        btn("Everything to my server", false) { save("all"); status.text = "Route: every chat message goes to your server." }
        btn("Forget server chat history", false) { GgServer.clearHistory(); status.text = "Cleared." }
        status = tv("Route now: " + GgServer.route(this), 13f, txt)
        tv("Typed commands (/run, /search and the others) still run on the phone and are not sent to the server. The existing Local/Cloud toggle in the chat menu is unchanged. Plain http is allowed for your own network, so use it only on a network you trust.", 11f, dim)
        val sv = ScrollView(this); sv.addView(root); setContentView(sv)
        GgInsets.padTopBottom(sv)
    }

    private fun save(route: String?) {
        GgServer.save(this, urlBox.text.toString(), modelBox.text.toString(), route ?: GgServer.route(this), keyBox.text.toString())
        keyBox.setText("")
    }

    private fun test() {
        save(null)
        status.text = "Testing (up to a few minutes if the model must load)..."
        Thread {
            val r = GgServer.ask(this, "Reply with the single word: ok", "Be brief.", keepHistory = false)
            val ms = GgServer.lastMs
            val tk = GgServer.lastTokens
            val speed = if (tk > 0 && ms > 0) "، سرعة %.1f توكن/ث".format(tk * 1000.0 / ms) else ""
            runOnUiThread { status.text = "رد في %.1f ثانية%s:\n".format(ms / 1000.0, speed) + r.take(500) }
        }.start()
    }
}
