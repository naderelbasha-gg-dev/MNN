//    Copyright 2025 GG modification authors (Apache 2.0)
//    GG social screen: prepares the Meta AI consultation prompt, hands it to
//    the user to run in Meta AI inside Instagram himself, and takes his pasted
//    answer back to turn into a plan in chat. No automation of Meta's apps,
//    no Instagram scraping.
package com.alibaba.mnnllm.android.main

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.alibaba.mnnllm.android.main.MainActivity
import com.alibaba.mnnllm.android.chat.GgSocial

class GgSocialActivity : AppCompatActivity() {

    private val gold = Color.parseColor("#D4AF37")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = resources.displayMetrics.density
        val pad = (20 * density).toInt()

        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.VERTICAL
        bar.setPadding(pad, pad, pad, pad)
        bar.setBackgroundColor(Color.parseColor("#05070A"))

        fun label(text: String): TextView {
            val t = TextView(this)
            t.text = text
            t.setTextColor(gold)
            t.textSize = 15f
            return t
        }
        fun field(hint: String): EditText {
            val e = EditText(this)
            e.hint = hint
            e.setHintTextColor(Color.GRAY)
            e.setTextColor(Color.WHITE)
            return e
        }
        fun btn(text: String, primary: Boolean, action: () -> Unit) {
            val b = Button(this)
            b.text = text
            b.isAllCaps = false
            b.setTextColor(if (primary) Color.BLACK else gold)
            b.setBackgroundColor(if (primary) gold else Color.parseColor("#1C1A14"))
            b.setOnClickListener { action() }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = pad / 2
            bar.addView(b, lp)
        }

        bar.addView(label("وكيل السوشيال بيستشير ميتا AI. جي جي بيجهّز السؤال، وإنت بتسأله جوه إنستجرام بنفسك، وترجع تلصق الرد هنا. مفيش تشغيل تلقائي لتطبيقات ميتا."))
        val account = field("اسم الحساب، مثال: welad.elbalad")
        val niche = field("المجال، مثال: أكل بلدي")
        val goal = field("الهدف، مثال: ١٠ آلاف متابع")
        bar.addView(account)
        bar.addView(niche)
        bar.addView(goal)

        val question = EditText(this)
        question.setTextColor(Color.WHITE)
        question.setHintTextColor(Color.GRAY)
        question.hint = "السؤال الجاهز لميتا AI هيظهر هنا"
        question.minLines = 6
        question.setTextIsSelectable(true)
        bar.addView(question)

        btn("جهّز السؤال", true) {
            question.setText(GgSocial.buildMetaPrompt(
                account.text.toString(), niche.text.toString(), goal.text.toString()))
        }
        btn("انسخ السؤال", false) {
            val q = question.text.toString()
            if (q.isBlank()) {
                Toast.makeText(this, "جهّز السؤال الأول", Toast.LENGTH_SHORT).show()
            } else {
                copy(q)
                Toast.makeText(this, "اتنسخ. اسأله في ميتا AI جوه إنستجرام", Toast.LENGTH_LONG).show()
            }
        }

        bar.addView(label("بعد ما ميتا AI يرد، الصق رده هنا:"))
        val answer = EditText(this)
        answer.setTextColor(Color.WHITE)
        answer.setHintTextColor(Color.GRAY)
        answer.hint = "رد ميتا AI"
        answer.minLines = 5
        bar.addView(answer)

        btn("حوّل الرد لخطة في الشات", true) {
            val a = answer.text.toString().trim()
            if (a.isEmpty()) {
                Toast.makeText(this, "الصق رد ميتا AI الأول", Toast.LENGTH_SHORT).show()
            } else {
                copy(GgSocial.buildPlanRequest(a))
                Toast.makeText(this, "الطلب اتنسخ. الصقه في شات جي جي", Toast.LENGTH_LONG).show()
                startActivity(Intent(this, MainActivity::class.java))
            }
        }

        val note = TextView(this)
        note.text = "الأرقام اللي بتيجي من أي نموذج تخمين مش ضمان."
        note.setTextColor(Color.GRAY)
        note.textSize = 13f
        bar.addView(note)

        val scroll = ScrollView(this)
        scroll.addView(bar)
        setContentView(scroll)
        GgInsets.padTopBottom(scroll)
    }

    private fun copy(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("gg", text))
    }
}
