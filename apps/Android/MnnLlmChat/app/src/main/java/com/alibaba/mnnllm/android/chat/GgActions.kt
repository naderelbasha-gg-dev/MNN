// GG action tags in assistant replies: parse, strip and render as tap-to-open buttons.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.chat

import android.content.Intent
import android.graphics.Color
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import com.alibaba.mnnllm.android.main.BrainSetupActivity
import com.alibaba.mnnllm.android.main.DeviceCheckActivity
import com.alibaba.mnnllm.android.main.GgMemoryActivity
import com.alibaba.mnnllm.android.main.LeakCheckActivity
import com.alibaba.mnnllm.android.main.NotesSearchActivity
import com.alibaba.mnnllm.android.main.PageReaderActivity
import com.alibaba.mnnllm.android.main.RadarActivity
import com.alibaba.mnnllm.android.main.TermuxHelperActivity
import com.alibaba.mnnllm.android.main.TermuxNeedsActivity
import com.google.android.material.button.MaterialButton

/**
 * When GG's reply contains a tag like [[ACTION:LEAK_CHECK]], the tag text is hidden
 * from the message and a gold button appears under it. The button only opens the
 * tool's screen; nothing runs by itself, so every action stays on Nader's tap.
 */
object GgActions {

    private val gold = Color.parseColor("#D4AF37")

    data class GgAction(val tag: String, val label: String, val target: Class<*>)

    private val ACTIONS = listOf(
        GgAction("BRAIN", "تحميل المخ", BrainSetupActivity::class.java),
        GgAction("LEAK_CHECK", "فحص التسريبات", LeakCheckActivity::class.java),
        GgAction("RADAR", "الرادار", RadarActivity::class.java),
        GgAction("TERMUX", "أوامر تيرمكس", TermuxHelperActivity::class.java),
        GgAction("NEEDS", "أدوات الأمان", TermuxNeedsActivity::class.java),
        GgAction("PAGE_READER", "قارئ الصفحات", PageReaderActivity::class.java),
        GgAction("NOTES", "الملاحظات", NotesSearchActivity::class.java),
        GgAction("DEVICE", "فحص الجهاز", DeviceCheckActivity::class.java),
        GgAction("MEMORY", "ذاكرة جي جي", GgMemoryActivity::class.java)
    )

    private val TAG_REGEX = Regex("\\[\\[ACTION:([A-Z_]+)]]")
    private val REMEMBER_REGEX = Regex("\\[\\[REMEMBER:([^]=]+)=([^]]+)]]")

    fun parseRemember(text: String?): List<Pair<String, String>> {
        if (text.isNullOrEmpty()) return emptyList()
        return REMEMBER_REGEX.findAll(text)
            .map { m -> m.groupValues[1].trim() to m.groupValues[2].trim() }
            .filter { it.first.isNotEmpty() && it.second.isNotEmpty() }
            .distinct()
            .toList()
    }

    fun parse(text: String?): List<GgAction> {
        if (text.isNullOrEmpty()) return emptyList()
        return TAG_REGEX.findAll(text)
            .mapNotNull { m -> ACTIONS.firstOrNull { it.tag == m.groupValues[1] } }
            .distinctBy { it.tag }
            .toList()
    }

    /** Remove the action and remember tags so they never show as raw text in the message. */
    fun stripTags(text: String?): String {
        if (text.isNullOrEmpty()) return ""
        return REMEMBER_REGEX.replace(TAG_REGEX.replace(text, ""), "").trim()
    }

    /** Rebuild the GG action and remember buttons under an assistant message. */
    fun bind(container: LinearLayout, text: String?, loading: Boolean) {
        container.removeAllViews()
        val actions = if (loading) emptyList() else parse(text)
        val remembers = if (loading) emptyList() else parseRemember(text)
        container.visibility = if (actions.isEmpty() && remembers.isEmpty()) View.GONE else View.VISIBLE
        val ctx = container.context
        for (action in actions) {
            val b = MaterialButton(ctx)
            b.text = action.label
            b.isAllCaps = false
            b.setBackgroundColor(gold)
            b.setTextColor(Color.BLACK)
            b.setOnClickListener {
                try {
                    ctx.startActivity(Intent(ctx, action.target))
                } catch (e: Exception) {
                    Toast.makeText(ctx, "Could not open: ${e.javaClass.simpleName}", Toast.LENGTH_SHORT).show()
                }
            }
            container.addView(b)
        }
        for ((key, value) in remembers) {
            val b = MaterialButton(ctx)
            b.text = "احفظ في الذاكرة: $key"
            b.isAllCaps = false
            b.setBackgroundColor(gold)
            b.setTextColor(Color.BLACK)
            b.setOnClickListener {
                GgMemory.put(ctx, key, value)
                b.isEnabled = false
                b.text = "اتحفظت ✓"
                Toast.makeText(ctx, "اتحفظت في ذاكرة جي جي", Toast.LENGTH_SHORT).show()
            }
            container.addView(b)
        }
    }
}
