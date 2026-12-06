package com.alibaba.mnnllm.android.main

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/** Pick a cloud provider, enter your own API key (kept on the phone, encrypted), choose the model, and send a test question. */
class CloudPickerActivity : AppCompatActivity() {
    private val gold = Color.parseColor("#D4AF37")
    private val txt = Color.parseColor("#F2EBD3")
    private val dim = Color.parseColor("#CFC6A8")
    private lateinit var root: LinearLayout
    private var cur = "groq"
    private val pad get() = (20 * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cur = CloudProviders.selected(this)
        render()
    }

    private fun render() {
        val p = CloudProviders.byId(cur)
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.BLACK)
        root.setPadding(pad, pad * 2, pad, pad)
        fun tv(s: String, size: Float, color: Int, bold: Boolean = false): TextView {
            val t = TextView(this); t.text = s; t.textSize = size; t.setTextColor(color)
            if (bold) t.setTypeface(null, Typeface.BOLD); t.setPadding(0, pad / 4, 0, pad / 4); root.addView(t); return t
        }
        fun btn(label: String, primary: Boolean, a: () -> Unit): Button {
            val b = Button(this); b.text = label; b.isAllCaps = false
            b.setTextColor(if (primary) Color.BLACK else gold)
            b.setBackgroundColor(if (primary) gold else Color.parseColor("#1C1A14"))
            b.setOnClickListener { a() }
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = pad / 3; root.addView(b, lp); return b
        }
        fun edit(hint: String, value: String, secret: Boolean = false): EditText {
            val e = EditText(this); e.hint = hint; e.setText(value); e.setTextColor(txt); e.setHintTextColor(dim)
            e.inputType = if (secret) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_CLASS_TEXT
            e.isSingleLine = true; root.addView(e); return e
        }
        fun check(label: String, v: Boolean): CheckBox {
            val c = CheckBox(this); c.text = label; c.isChecked = v; c.setTextColor(txt); root.addView(c); return c
        }

        tv("Cloud provider", 24f, gold, true)
        tv("Your own API key only. It is stored encrypted on this phone. The app never spends on its own: nothing is sent until you tap Send.", 14f, dim)
        btn("Provider: ${p.label}" + if (p.paid) "  (paid)" else "  (free, limited)", false) {
            val names = CloudProviders.all.map { it.label + if (it.paid) " (paid)" else " (free)" }.toTypedArray()
            AlertDialog.Builder(this).setTitle("Choose provider").setItems(names) { _, i ->
                cur = CloudProviders.all[i].id; CloudProviders.select(this, cur); render()
            }.show()
        }
        if (p.experimental) tv("Experimental: this endpoint was read from docs and not tested live.", 13f, dim)
        val urlE = if (p.custom) edit("https://your-provider/v1/chat/completions", CloudProviders.customUrl(this)) else null
        val keyE = edit(if (CloudProviders.hasKey(this, cur)) "API key saved (type to replace)" else "Paste your API key", "", true)
        val modelE = edit("Model name", CloudProviders.model(this, cur))
        tv(p.notice, 13f, dim)
        val acc = check("I read the data notice", CloudProviders.accepted(this, cur))
        val paid = if (p.paid) check("I understand this may charge me, and I pay on the provider's site myself", CloudProviders.paidOk(this, cur)) else null
        btn("Save", true) {
            urlE?.let { CloudProviders.setCustomUrl(this, it.text.toString().trim()) }
            val k = keyE.text.toString().trim()
            if (k.length >= 8 && !k.contains(" ")) CloudProviders.saveKey(this, cur, k)
            CloudProviders.setModel(this, cur, modelE.text.toString().trim())
            CloudProviders.setAccepted(this, cur, acc.isChecked)
            paid?.let { CloudProviders.setPaidOk(this, cur, it.isChecked) }
            CloudProviders.select(this, cur)
            render()
        }
        if (p.keyUrl.isNotEmpty()) btn("Open the provider's key page", false) { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.keyUrl))) }
        if (p.priceUrl.isNotEmpty()) btn("Open the provider's pricing page", false) { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.priceUrl))) }
        btn("Delete my key for this provider", false) { CloudProviders.clear(this, cur); render() }

        tv("Test", 18f, gold, true)
        val q = edit("Ask a general question", "")
        val out = tv("", 14f, txt)
        btn("Send", true) {
            val question = q.text.toString().trim()
            if (question.length < 2) return@btn
            out.text = "Sending..."
            val id = cur
            Thread {
                val r = CloudProviders.ask(this, id, question, "You are a direct and concise assistant. Reply in the user's language.")
                runOnUiThread { out.text = r }
            }.start()
        }
        val sv = ScrollView(this); sv.addView(root); setContentView(sv)
        GgInsets.padTopBottom(sv)
    }
}
