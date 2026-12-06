//    Copyright 2025 GG modification authors (Apache 2.0)
//    GG security screen: ready-made checks for the user's own devices and
//    network only. Every check starts on his tap and runs through the Termux
//    helper's own blocklist. Nothing runs by itself.
package com.alibaba.mnnllm.android.main

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class GgSecurityActivity : AppCompatActivity() {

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

        bar.addView(label("أدوات الأمان دي على أجهزتك وشبكتك إنت بس. كل فحص بيشتغل بدوسة منك، ونتيجته بترجع للشات يشرحهالك جي جي."))

        val prefs = getSharedPreferences("gg_safety", Context.MODE_PRIVATE)
        val protect = android.widget.Switch(this)
        protect.text = "حماية الموبايل من أوامر المسح والفورمات"
        protect.setTextColor(gold)
        protect.isChecked = prefs.getBoolean("protect_phone", true)
        var silent = false
        protect.setOnCheckedChangeListener { _, on ->
            if (silent) return@setOnCheckedChangeListener
            if (on) {
                prefs.edit().putBoolean("protect_phone", true).apply()
            } else {
                silent = true
                protect.isChecked = true
                silent = false
                android.app.AlertDialog.Builder(this)
                    .setTitle("تحذير")
                    .setMessage("لو قفلت الحماية، أوامر زي rm -rf أو mkfs أو dd هتشتغل لو دوست تشغيل، وممكن تمسح ملفات الموبايل أو بياناته نهائي. أدوات الاختراق وفحص الشبكات برا شبكتك هتفضل ممنوعة. متأكد؟")
                    .setPositiveButton("اقفلها") { _, _ ->
                        prefs.edit().putBoolean("protect_phone", false).apply()
                        silent = true
                        protect.isChecked = false
                        silent = false
                    }
                    .setNegativeButton("سيبها شغالة", null)
                    .show()
            }
        }
        bar.addView(protect)
        bar.addView(note2("الحماية شغالة لحد ما تقفلها إنت. مفتاحها بيأثر على أوامر الضرر على الموبايل بس."))

        bar.addView(label("الفحوص الجاهزة"))
        // Own device / own network only. Simple read-only commands.
        btn("شوف الأجهزة المتصلة بشبكتك", false) {
            runCheck("ip neigh show")
        }
        btn("شوف المنافذ المفتوحة على موبايلك", false) {
            runCheck("netstat -tuln 2>/dev/null || ss -tuln")
        }
        btn("شوف حالة الواي فاي بتاعك", false) {
            runCheck("ip addr show wlan0 2>/dev/null || ip addr")
        }
        btn("فحص التسريبات لإيميلك", false) {
            startActivity(Intent(this, LeakCheckActivity::class.java))
        }
        btn("فحص حالة الجهاز", false) {
            startActivity(Intent(this, DeviceCheckActivity::class.java))
        }

        bar.addView(label("أدوات كالي (Nmap) على شبكتك إنت بس"))
        bar.addView(note2("لو Nmap مش متسطب في تيرمكس، ابدأ بزرار التنصيب. كل فحص بيشتغل بدوسة منك، والتطبيق بيرفض أي فحص على عنوان مش بتاعك."))
        btn("نزّل Nmap في تيرمكس", false) {
            runCheck("pkg install -y nmap")
        }
        btn("افحص مين متصل بشبكتك (Nmap)", false) {
            runCheck("S=\$(ip -4 route show | grep -v default | head -n 1 | cut -d' ' -f1); echo \"\$S\"; nmap -sn \"\$S\"")
        }
        btn("افحص الخدمات على الراوتر بتاعك (Nmap)", false) {
            runCheck("G=\$(ip route show default | head -n 1 | cut -d' ' -f3); echo \"\$G\"; nmap -sV \"\$G\"")
        }

        val note = note2("لو عايز فحص أعمق، اسأل خبير الأمن السيبراني في وكلاء جي جي وهو يجهّزلك الأمر، وبرضه بيشتغل بدوسة منك.")
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.topMargin = pad
        bar.addView(note, lp)

        val scroll = ScrollView(this)
        scroll.addView(bar)
        setContentView(scroll)
        GgInsets.padTopBottom(scroll)
    }

    private fun note2(text: String): TextView {
        val t = TextView(this)
        t.text = text
        t.setTextColor(Color.GRAY)
        t.textSize = 13f
        return t
    }

    private fun runCheck(cmd: String) {
        try {
            val i = Intent(this, TermuxHelperActivity::class.java)
            // The tap on this button is the approval, so the helper runs the
            // command right away. Its own blocklist still applies.
            i.putExtra("gg_cmd", cmd)
            i.putExtra("gg_autorun", true)
            startActivity(i)
        } catch (e: Exception) {
            Toast.makeText(this, "Could not open: ${e.javaClass.simpleName}", Toast.LENGTH_SHORT).show()
        }
    }
}
