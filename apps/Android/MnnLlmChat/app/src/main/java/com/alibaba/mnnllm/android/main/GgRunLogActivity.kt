// GG command log: what ran and when, the stop lock, and an optional disable list.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.main

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.alibaba.mnnllm.android.chat.GgCmdRunner

class GgRunLogActivity : AppCompatActivity() {

    private val gold = Color.parseColor("#D4AF37")
    private lateinit var list: LinearLayout
    private lateinit var lockBtn: Button
    private var filter = "all"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (20 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#05070A"))
        root.setPadding(pad, pad, pad, pad)

        fun tv(text: String, size: Float, color: Int): TextView {
            val t = TextView(this)
            t.text = text
            t.setTextColor(color)
            t.textSize = size
            return t
        }
        fun btn(text: String, primary: Boolean, action: () -> Unit): Button {
            val b = Button(this)
            b.text = text
            b.isAllCaps = false
            b.setTextColor(if (primary) Color.BLACK else gold)
            b.setBackgroundColor(if (primary) gold else Color.parseColor("#1C1A14"))
            b.setOnClickListener { action() }
            root.addView(b)
            return b
        }

        root.addView(tv("سجل الأوامر", 22f, gold))
        root.addView(tv("اكتب في الشات \$ وبعدها الأمر (أو /run ثم الأمر) وهيتنفذ في Termux فورا من غير شيل. كل أمر بيتسجل هنا على الموبايل بس. أدوات الكراك والاختراق وفحص شبكات مش بتاعتك ممنوعة.", 13f, Color.GRAY))

        lockBtn = btn("", true) {
            GgCmdRunner.setLocked(this, !GgCmdRunner.locked(this))
            com.alibaba.mnnllm.android.chat.GgSpeaker.stop()
            com.alibaba.mnnllm.android.chat.GgTools.cancelAll()
            refreshLock()
        }
        root.addView(tv("زرار الإيقاف بيمنع أي أمر جديد. أمر شغال بالفعل في Termux بيقف لوحده بعد 5 دقايق كحد أقصى.", 12f, Color.GRAY))

        root.addView(tv("أدوات عايز تقفلها (اختياري، بفاصلة): مثال ping,curl", 13f, gold))
        val dis = EditText(this)
        dis.setTextColor(Color.WHITE)
        dis.setHintTextColor(Color.GRAY)
        dis.hint = "مفيش أدوات مقفولة"
        dis.setText(GgCmdRunner.disabledTools(this))
        root.addView(dis)
        btn("احفظ القائمة", false) {
            GgCmdRunner.setDisabledTools(this, dis.text.toString())
            Toast.makeText(this, "اتحفظت", Toast.LENGTH_SHORT).show()
        }

        btn("الكل", false) { filter = "all"; refresh() }
        btn("اللي اتنفذ", false) { filter = "run"; refresh() }
        btn("اللي اترفض", false) { filter = "refused"; refresh() }
        btn("انسخ السجل", false) {
            val sb = StringBuilder()
            for (e in GgCmdRunner.readLog(this)) {
                sb.append(e.optString("time")).append(" | ").append(e.optString("decision"))
                    .append(" | ").append(e.optString("cmd")).append('\n')
            }
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("gg-log", sb.toString()))
            Toast.makeText(this, "اتنسخ", Toast.LENGTH_SHORT).show()
        }
        btn("امسح السجل", false) { GgCmdRunner.clearLog(this); refresh() }

        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        root.addView(list)

        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)
        GgInsets.padTopBottom(scroll)
        refreshLock()
        refresh()
    }

    private fun refreshLock() {
        lockBtn.text = if (GgCmdRunner.locked(this)) "التنفيذ مقفول، دوس عشان تفتحه" else "وقف كل حاجة (قفل التنفيذ)"
    }

    private fun refresh() {
        list.removeAllViews()
        val entries = GgCmdRunner.readLog(this).filter {
            val d = it.optString("decision")
            when (filter) {
                "run" -> d == "sent" || d == "result"
                "refused" -> d.startsWith("refused") || d.startsWith("failed")
                else -> true
            }
        }
        if (entries.isEmpty()) {
            list.addView(tv0("مفيش سجل."))
            return
        }
        for (e in entries.take(100)) {
            val t = TextView(this)
            t.typeface = Typeface.MONOSPACE
            t.setTextColor(Color.WHITE)
            t.textSize = 12f
            val exit = e.optString("exit")
            t.text = e.optString("time") + "  [" + e.optString("source") + "]  " + e.optString("decision") +
                (if (exit.isNotEmpty()) "  exit " + exit else "") +
                "\n\$ " + e.optString("cmd") +
                (if (e.optInt("size") > 0) "\n" + e.optString("output").take(1500) else "") + "\n"
            list.addView(t)
        }
    }

    private fun tv0(s: String): TextView {
        val t = TextView(this)
        t.text = s
        t.setTextColor(Color.GRAY)
        return t
    }
}
