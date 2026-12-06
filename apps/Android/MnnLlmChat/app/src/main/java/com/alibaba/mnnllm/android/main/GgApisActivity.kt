// GG APIs screen: add, see and delete saved APIs. Keys stay on the phone.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.main

import android.graphics.Color
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.alibaba.mnnllm.android.chat.GgApis

class GgApisActivity : AppCompatActivity() {

    private val gold = Color.parseColor("#D4AF37")
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = resources.displayMetrics.density
        val pad = (20 * density).toInt()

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
        fun edit(hint: String): EditText {
            val e = EditText(this)
            e.hint = hint
            e.setHintTextColor(Color.GRAY)
            e.setTextColor(Color.WHITE)
            return e
        }

        root.addView(tv("واجهات API بتاعة جي جي", 22f, gold))
        root.addView(tv("احفظ مفاتيح الـ API المجانية بتاعتك هنا وجي جي يقدر يندهها من أمر عادي في الشات. المفاتيح بتتحفظ على الموبايل بس، ومفيش طلب بيتبعت غير لما تدوس زرار التشغيل بنفسك. خدمات مجانية بس، وجي جي مبيصرفش فلوس.", 13f, Color.GRAY))

        val name = edit("اسم الواجهة، مثال: weather")
        val base = edit("رابط الأساس، مثال: https://api.openweathermap.org")
        val key = edit("مفتاح الـ API")
        val auth = edit("نوع المفتاح: bearer أو x-api-key أو none")
        root.addView(name)
        root.addView(base)
        root.addView(key)
        root.addView(auth)

        val addBtn = Button(this)
        addBtn.text = "احفظ الواجهة"
        addBtn.isAllCaps = false
        addBtn.setBackgroundColor(gold)
        addBtn.setTextColor(Color.BLACK)
        addBtn.setOnClickListener {
            val n = name.text.toString().trim()
            val b = base.text.toString().trim()
            if (n.isEmpty() || b.isEmpty()) {
                return@setOnClickListener
            }
            var a = auth.text.toString().trim().lowercase()
            if (a != "bearer" && a != "x-api-key") a = "none"
            GgApis.put(this, GgApis.ApiEntry(n, b, key.text.toString().trim(), a))
            name.setText(""); base.setText(""); key.setText(""); auth.setText("")
            refresh()
        }
        root.addView(addBtn)

        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.topMargin = pad
        root.addView(list, lp)

        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)
        GgInsets.padTopBottom(scroll)
        refresh()
    }

    private fun refresh() {
        list.removeAllViews()
        val apis = GgApis.all(this)
        if (apis.isEmpty()) {
            val empty = TextView(this)
            empty.text = "لسه مفيش واجهات محفوظة."
            empty.setTextColor(Color.GRAY)
            list.addView(empty)
            return
        }
        for (a in apis) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            val t = TextView(this)
            t.text = a.name + "  (" + a.baseUrl + ")"
            t.setTextColor(Color.WHITE)
            t.textSize = 15f
            row.addView(t, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val del = Button(this)
            del.text = "امسح"
            del.isAllCaps = false
            del.setTextColor(gold)
            del.setBackgroundColor(Color.parseColor("#1C1A14"))
            del.setOnClickListener {
                GgApis.remove(this, a.name)
                refresh()
            }
            row.addView(del)
            list.addView(row)
        }
    }
}
