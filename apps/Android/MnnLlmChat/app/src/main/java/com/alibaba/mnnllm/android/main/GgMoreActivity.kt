// GG "More" screen: every secondary screen lives here now, so the home stays three buttons.
// Nothing was removed: each button opens exactly the screen it opened before.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.main

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class GgMoreActivity : AppCompatActivity() {

    private val gold = Color.parseColor("#D4AF37")
    private val dim = Color.parseColor("#CFC6A8")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = resources.displayMetrics.density
        val pad = (20 * density).toInt()

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#05070A"))
        root.setPadding(pad, pad * 2, pad, pad * 2)

        fun tv(text: String, size: Float, color: Int, bold: Boolean = false) {
            val t = TextView(this)
            t.text = text
            t.textSize = size
            t.setTextColor(color)
            if (bold) t.setTypeface(null, Typeface.BOLD)
            t.setPadding(0, pad / 4, 0, pad / 4)
            root.addView(t)
        }

        fun btn(label: String, action: () -> Unit) {
            val b = Button(this)
            b.text = label
            b.isAllCaps = false
            b.setTextColor(gold)
            b.setBackgroundColor(Color.parseColor("#1C1A14"))
            b.setOnClickListener { action() }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = pad / 3
            root.addView(b, lp)
        }

        tv("المزيد", 24f, gold, true)
        tv("كل الشاشات التانية موجودة هنا. مفيش حاجة اتشالت، كل زرار بيفتح نفس الشاشة زي الأول.", 13f, dim)
        // الشات هو الشاشة الرئيسية. المفتاح ده موجود عشان نادر يقدر يقفله.
        val prefs = getSharedPreferences("gg_prefs", MODE_PRIVATE)
        val chatFirst = Button(this)
        chatFirst.isAllCaps = false
        chatFirst.setTextColor(gold)
        chatFirst.setBackgroundColor(Color.parseColor("#1C1A14"))
        fun refreshChatFirst() {
            chatFirst.text = if (prefs.getBoolean("chat_first", true))
                "الشات أول ما التطبيق يفتح: شغال (دوس تقفله)"
            else
                "الشات أول ما التطبيق يفتح: مقفول (دوس تشغله)"
        }
        refreshChatFirst()
        chatFirst.setOnClickListener {
            prefs.edit().putBoolean("chat_first", !prefs.getBoolean("chat_first", true)).apply()
            refreshChatFirst()
        }
        val cfLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        cfLp.topMargin = pad / 3
        root.addView(chatFirst, cfLp)

        btn("الصفحة الرئيسية (الكور)") { startActivity(Intent(this, CoreHomeActivity::class.java)) }
        btn("إعدادات التطبيق") {
            startActivity(Intent(this, com.alibaba.mnnllm.android.mainsettings.MainSettingsActivity::class.java))
        }

        btn("Termux helper") { startActivity(Intent(this, TermuxHelperActivity::class.java)) }
        btn("Radar") { startActivity(Intent(this, RadarActivity::class.java)) }
        btn("Leak check") { startActivity(Intent(this, LeakCheckActivity::class.java)) }
        btn("GG memory") { startActivity(Intent(this, GgMemoryActivity::class.java)) }
        btn("GG agents") { startActivity(Intent(this, GgAgentsActivity::class.java)) }
        btn("GG social") { startActivity(Intent(this, GgSocialActivity::class.java)) }
        btn("GG security") { startActivity(Intent(this, GgSecurityActivity::class.java)) }
        btn("GG tasks") { startActivity(Intent(this, GgTasksActivity::class.java)) }
        btn("GG APIs") { startActivity(Intent(this, GgApisActivity::class.java)) }
        btn("GG command log") { startActivity(Intent(this, GgRunLogActivity::class.java)) }
        btn("GG setup") { startActivity(Intent(this, GgSetupActivity::class.java)) }
        btn("GG own server") { startActivity(Intent(this, GgServerActivity::class.java)) }
        btn("دليل سيرفري (خطوة بخطوة)") { startActivity(Intent(this, GgServerGuideActivity::class.java)) }
        btn("Tools catalogue") { startActivity(Intent(this, GgToolsCatalogActivity::class.java)) }
        btn("GG team (manager)") { startActivity(Intent(this, GgTeamActivity::class.java)) }
        btn("GG code editor") { startActivity(Intent(this, GgEditorActivity::class.java)) }
        btn("Notes search") { startActivity(Intent(this, NotesSearchActivity::class.java)) }
        btn("Model compare") { startActivity(Intent(this, QuantCompareActivity::class.java)) }
        btn("سرعة جي جي (توكن/ثانية)") { startActivity(Intent(this, GgSpeedActivity::class.java)) }
        btn("Page reader") { startActivity(Intent(this, PageReaderActivity::class.java)) }
        btn("Cloud provider") { startActivity(Intent(this, CloudPickerActivity::class.java)) }
        btn("Add your own model") { startActivity(Intent(this, AddModelActivity::class.java)) }
        btn("Device check") { startActivity(Intent(this, DeviceCheckActivity::class.java)) }

        val scroll = ScrollView(this)
        scroll.isFillViewport = true
        scroll.addView(root)
        setContentView(scroll)
        GgInsets.padTopBottom(scroll)
    }
}
