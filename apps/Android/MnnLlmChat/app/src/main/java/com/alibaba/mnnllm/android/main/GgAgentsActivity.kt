// GG agents screen: pick the specialist role GG answers new chats with.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.main

import android.graphics.Color
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.alibaba.mnnllm.android.chat.GgAgents

/** Black and gold list of GG's role agents. The picked role applies to new chats. */
class GgAgentsActivity : AppCompatActivity() {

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
        title.text = "وكلاء جي جي"
        title.textSize = 22f
        title.setTextColor(gold)
        root.addView(title)

        val hint = TextView(this)
        hint.text = "اختار تخصص جي جي في الشات الجديد. كل أدواته بتفتح بدوسة منك زي ما هي."
        hint.textSize = 14f
        hint.setTextColor(Color.LTGRAY)
        root.addView(hint)

        val normal = Button(this)
        normal.text = "جي جي العادي (من غير تخصص)"
        normal.isAllCaps = false
        normal.setTextColor(Color.BLACK)
        normal.setBackgroundColor(gold)
        normal.setOnClickListener {
            GgAgents.setActive(this, "")
            Toast.makeText(this, "جي جي العادي شغال", Toast.LENGTH_SHORT).show()
            refresh()
        }
        root.addView(normal)

        val scroll = ScrollView(this)
        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(root)
        GgInsets.padTopBottom(root)
        refresh()
    }

    private fun refresh() {
        list.removeAllViews()
        val activeId = GgAgents.activeId(this)
        for (agent in GgAgents.AGENTS) {
            val isActive = agent.id == activeId
            val name = TextView(this)
            name.text = (if (isActive) "✓ " else "") + agent.name
            name.textSize = 18f
            name.setTextColor(if (isActive) gold else Color.WHITE)
            list.addView(name)

            val desc = TextView(this)
            desc.text = agent.desc
            desc.textSize = 13f
            desc.setTextColor(Color.LTGRAY)
            list.addView(desc)

            if (!isActive) {
                val pick = Button(this)
                pick.text = "شغّل الدور ده"
                pick.isAllCaps = false
                pick.setTextColor(gold)
                pick.setBackgroundColor(Color.parseColor("#1C1A14"))
                pick.setOnClickListener {
                    GgAgents.setActive(this, agent.id)
                    Toast.makeText(this, agent.name + " شغال في الشات الجديد", Toast.LENGTH_SHORT).show()
                    refresh()
                }
                list.addView(pick)
            }
        }
    }
}
