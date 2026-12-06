// GG memory screen: view, add and delete the facts GG remembers. Local only.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.main

import android.graphics.Color
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.alibaba.mnnllm.android.chat.GgMemory

/** Black and gold list of everything GG remembers, with add and delete. All on the phone. */
class GgMemoryActivity : AppCompatActivity() {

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

        val title = TextView(this)
        title.text = "ذاكرة جي جي"
        title.textSize = 22f
        title.setTextColor(gold)
        root.addView(title)

        val hint = TextView(this)
        hint.text = "كل حاجة جي جي فاكرها عنك. احذف اللي مش عايزه. مفيش حاجة بتساب الموبايل."
        hint.textSize = 14f
        hint.setTextColor(Color.LTGRAY)
        root.addView(hint)

        val scroll = ScrollView(this)
        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val keyEdit = EditText(this)
        keyEdit.hint = "الحاجة (مثال: المدينة)"
        keyEdit.setHintTextColor(Color.GRAY)
        keyEdit.setTextColor(Color.WHITE)
        root.addView(keyEdit)

        val valueEdit = EditText(this)
        valueEdit.hint = "قيمتها (مثال: طنطا)"
        valueEdit.setHintTextColor(Color.GRAY)
        valueEdit.setTextColor(Color.WHITE)
        root.addView(valueEdit)

        val addBtn = Button(this)
        addBtn.text = "ضيف للذاكرة"
        addBtn.isAllCaps = false
        addBtn.setTextColor(Color.BLACK)
        addBtn.setBackgroundColor(gold)
        addBtn.setOnClickListener {
            val k = keyEdit.text.toString().trim()
            val v = valueEdit.text.toString().trim()
            if (k.isEmpty() || v.isEmpty()) {
                Toast.makeText(this, "اكتب الحاجة وقيمتها", Toast.LENGTH_SHORT).show()
            } else {
                GgMemory.put(this, k, v)
                keyEdit.setText("")
                valueEdit.setText("")
                refresh()
                Toast.makeText(this, "اتحفظت", Toast.LENGTH_SHORT).show()
            }
        }
        root.addView(addBtn)

        setContentView(root)
        GgInsets.padTopBottom(root)
        refresh()
    }

    private fun refresh() {
        list.removeAllViews()
        val entries = GgMemory.all(this)
        if (entries.isEmpty()) {
            val empty = TextView(this)
            empty.text = "الذاكرة فاضية لسه."
            empty.setTextColor(Color.GRAY)
            list.addView(empty)
            return
        }
        for ((k, v) in entries) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            val t = TextView(this)
            t.text = "$k: $v"
            t.textSize = 16f
            t.setTextColor(Color.WHITE)
            row.addView(t, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val del = Button(this)
            del.text = "احذف"
            del.isAllCaps = false
            del.setTextColor(gold)
            del.setBackgroundColor(Color.parseColor("#1C1A14"))
            del.setOnClickListener {
                GgMemory.remove(this, k)
                refresh()
            }
            row.addView(del)
            list.addView(row)
        }
    }
}
