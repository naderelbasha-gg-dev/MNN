// GG safe actions screen: pick a named action, fill typed values, see the exact command, then run.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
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
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.alibaba.mnnllm.android.chat.GgBridgeRegistry
import com.alibaba.mnnllm.android.chat.GgBridgeRunner

/**
 * The named-action way into Termux. GG can only ask for an action that is on this list, and it
 * fills in values that are checked here before anything is shown. The card under each action
 * shows the exact arguments that will run, and nothing runs until Nader taps "شغّل".
 */
class GgBridgeActivity : AppCompatActivity() {

    private val gold = Color.parseColor("#D4AF37")
    private val text = Color.parseColor("#F2EBD3")
    private val panel = Color.parseColor("#1C1A14")

    private lateinit var status: TextView
    private lateinit var output: TextView
    private val inputs = HashMap<String, EditText>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#05070A"))
        root.setPadding(pad, pad * 2, pad, pad)

        fun tv(s: String, size: Float, color: Int, bold: Boolean = false, mono: Boolean = false): TextView {
            val t = TextView(this)
            t.text = s
            t.textSize = size
            t.setTextColor(color)
            if (bold) t.setTypeface(null, Typeface.BOLD)
            if (mono) t.typeface = Typeface.MONOSPACE
            t.setTextIsSelectable(true)
            root.addView(t)
            return t
        }

        fun button(label: String, primary: Boolean, action: () -> Unit): Button {
            val b = Button(this)
            b.text = label
            b.isAllCaps = false
            b.setTextColor(if (primary) Color.BLACK else gold)
            b.setBackgroundColor(if (primary) gold else panel)
            b.setOnClickListener { action() }
            root.addView(b)
            return b
        }

        tv("الأوامر الآمنة", 22f, gold, bold = true)
        tv(
            "جي جي مش بيكتب أوامر. بيختار أمر من القايمة دي، والقيم بتتفحص في الكود قبل أي حاجة. " +
                "كل أمر بيتعرض بالحرف قبل التنفيذ، ومفيش شيل في أي خطوة. المسارات محصورة في مجلد GG بس.",
            13f, Color.GRAY
        )
        tv("مجلد الشغل: " + GgBridgeRegistry.WORK_DIR, 12f, gold, mono = true)

        status = tv("", 12f, Color.GRAY)
        button("ثبّت السكربتات الثابتة في تيرمكس", true) {
            val err = GgBridgeRunner.install(this) { r -> runOnUiThread { status.text = r.take(1200) } }
            status.text = err ?: "بيثبّت..."
        }

        tv("الأوامر", 18f, gold, bold = true)
        for (a in GgBridgeRegistry.actions()) {
            tv(a.label + "  (" + a.id + ")", 16f, text, bold = true)
            tv(a.desc, 12f, Color.GRAY)
            for (p in a.params) {
                val e = EditText(this)
                e.hint = if (p.required) p.name + " (مطلوب)" else p.name + " (اختياري)"
                e.setTextColor(text)
                e.setHintTextColor(Color.GRAY)
                e.textSize = 13f
                e.setSingleLine(true)
                if (p.kind == GgBridgeRegistry.Kind.INT || p.kind == GgBridgeRegistry.Kind.PORT) {
                    e.inputType = InputType.TYPE_CLASS_TEXT
                }
                if (p.def != null) e.text = p.def
                inputs[a.id + "/" + p.name] = e
                root.addView(e)
            }
            button("راجع الأمر: " + a.label, false) { review(a) }
        }

        tv("آخر نتيجة", 18f, gold, bold = true)
        output = tv("", 12f, text, mono = true)

        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)

        val body = intent.getStringExtra("gg_bridge_body")
        if (!body.isNullOrBlank()) {
            when (val built = GgBridgeRegistry.parseProposal(body)) {
                is GgBridgeRegistry.Result.Err -> status.text = built.message
                is GgBridgeRegistry.Result.Ok -> confirm(built)
            }
        }
    }

    /** Build the action from what is on screen, then show the card. Nothing runs before the tap. */
    private fun review(a: GgBridgeRegistry.Action) {
        val raw = HashMap<String, String>()
        for (p in a.params) {
            val v = inputs[a.id + "/" + p.name]?.text?.toString()?.trim().orEmpty()
            if (v.isNotEmpty()) raw[p.name] = v
        }
        when (val built = GgBridgeRegistry.build(a.id, raw)) {
            is GgBridgeRegistry.Result.Err -> {
                status.text = built.message
                output.text = ""
            }
            is GgBridgeRegistry.Result.Ok -> confirm(built)
        }
    }

    private fun confirm(ok: GgBridgeRegistry.Result.Ok) {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val view = TextView(this)
        view.setPadding(pad, pad, pad, pad)
        view.typeface = Typeface.MONOSPACE
        view.setTextIsSelectable(true)
        view.setTextColor(text)
        view.textSize = 13f
        view.text = GgBridgeRegistry.card(ok)
        AlertDialog.Builder(this)
            .setTitle("تأكيد: " + ok.action.label)
            .setView(view)
            .setPositiveButton("شغّل") { _, _ -> start(ok) }
            .setNegativeButton("إلغاء") { _, _ -> status.text = "اتلغى، مفيش حاجة اتنفذت." }
            .show()
    }

    private fun start(ok: GgBridgeRegistry.Result.Ok) {
        val err = GgBridgeRunner.run(this, ok, "safe-actions") { r ->
            runOnUiThread {
                output.text = r
                status.text = "خلص. النتيجة تحت، ودي بيانات بس."
            }
        }
        if (err != null) {
            status.text = err
            output.text = ""
        } else {
            status.text = "بيشتغل..."
            output.text = ""
        }
    }
}
