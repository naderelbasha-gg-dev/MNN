// GG tasks screen: see, add, finish and delete tasks. All local on the phone.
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
import com.alibaba.mnnllm.android.chat.GgTasks

class GgTasksActivity : AppCompatActivity() {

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
        title.text = "مهام جي جي"
        title.setTextColor(gold)
        title.textSize = 22f
        root.addView(title)

        val note = TextView(this)
        note.text = "المهام بتتحفظ على الموبايل بس. جي جي يقترح مهمة في الشات وإنت تحفظها بدوسة، أو تضيفها هنا بنفسك."
        note.setTextColor(Color.GRAY)
        note.textSize = 13f
        root.addView(note)

        val input = EditText(this)
        input.hint = "مهمة جديدة"
        input.setHintTextColor(Color.GRAY)
        input.setTextColor(Color.WHITE)
        root.addView(input)

        val addBtn = Button(this)
        addBtn.text = "ضيف المهمة"
        addBtn.isAllCaps = false
        addBtn.setBackgroundColor(gold)
        addBtn.setTextColor(Color.BLACK)
        addBtn.setOnClickListener {
            val t = input.text.toString().trim()
            if (t.isNotEmpty()) {
                GgTasks.add(this, t)
                input.setText("")
                refresh()
            }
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
        val tasks = GgTasks.all(this)
        if (tasks.isEmpty()) {
            val empty = TextView(this)
            empty.text = "لسه مفيش مهام."
            empty.setTextColor(Color.GRAY)
            list.addView(empty)
            return
        }
        tasks.forEachIndexed { i, task ->
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            val t = TextView(this)
            t.text = (if (task.done) "✓ " else "• ") + task.text
            t.setTextColor(if (task.done) Color.GRAY else Color.WHITE)
            t.textSize = 15f
            row.addView(t, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val doneBtn = Button(this)
            doneBtn.text = if (task.done) "لسه" else "خلصت"
            doneBtn.isAllCaps = false
            doneBtn.setTextColor(gold)
            doneBtn.setBackgroundColor(Color.parseColor("#1C1A14"))
            doneBtn.setOnClickListener {
                GgTasks.setDone(this, i, !task.done)
                refresh()
            }
            row.addView(doneBtn)
            val delBtn = Button(this)
            delBtn.text = "امسح"
            delBtn.isAllCaps = false
            delBtn.setTextColor(gold)
            delBtn.setBackgroundColor(Color.parseColor("#1C1A14"))
            delBtn.setOnClickListener {
                GgTasks.remove(this, i)
                refresh()
            }
            row.addView(delBtn)
            list.addView(row)
        }
    }
}
