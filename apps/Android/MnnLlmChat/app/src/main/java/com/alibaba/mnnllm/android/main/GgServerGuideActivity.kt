// GG own-server guide: the exact steps that take him from zero to a free server that answers Arabic.
// Additive screen. It only reads and copies text; it never sends anything and never spends.
package com.alibaba.mnnllm.android.main

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class GgServerGuideActivity : AppCompatActivity() {

    private val gold = Color.parseColor("#D4AF37")
    private val txt = Color.parseColor("#F2EBD3")
    private val dim = Color.parseColor("#CFC6A8")
    private val bg = Color.parseColor("#05070A")

    private val commands = """
sudo apt update && sudo apt install -y build-essential cmake curl git
curl -fsSL https://tailscale.com/install.sh | sh && sudo tailscale up
git clone --depth 1 https://github.com/ggml-org/llama.cpp && cd llama.cpp
cmake -B build -DGGML_NATIVE=ON && cmake --build build -j2 --target llama-server
curl -L -o allam.gguf "https://huggingface.co/Omartificial-Intelligence-Space/ALLaM-7B-Instruct-preview-Q4_K_M-GGUF/resolve/main/allam-7b-instruct-preview-q4_k_m.gguf"
./build/bin/llama-server -m allam.gguf --host 0.0.0.0 --port 8080 -c 2048 -t 2
""".trimIndent()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (20 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(bg)
        root.setPadding(pad, pad * 2, pad, pad * 2)

        fun tv(s: String, size: Float, color: Int, bold: Boolean = false) {
            val t = TextView(this)
            t.text = s
            t.textSize = size
            t.setTextColor(color)
            if (bold) t.setTypeface(null, Typeface.BOLD)
            t.setPadding(0, pad / 3, 0, pad / 3)
            t.setTextIsSelectable(true)
            root.addView(t)
        }

        fun btn(label: String, primary: Boolean, action: () -> Unit) {
            val b = Button(this)
            b.text = label
            b.isAllCaps = false
            b.setTextColor(if (primary) Color.BLACK else gold)
            b.setBackgroundColor(if (primary) gold else Color.parseColor("#1C1A14"))
            b.setOnClickListener { action() }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = pad / 3
            root.addView(b, lp)
        }

        tv("سيرفر جي جي بتاعك", 24f, gold, true)
        tv(
            "الموديل اللي بيرد عربي صح (ALLaM-7B) محتاج حوالي 9 جيجا رام، وده أكبر من إنه يشتغل على الموبايل. " +
                "فبيشتغل على سيرفر صغير مجاني، والموبايل بيبعتله وخلاص. مفيش شركة في النص، ومفيش فلوس.",
            14f, dim
        )

        tv("١. حساب مجاني", 18f, gold, true)
        tv(
            "Oracle Cloud Always Free. بيطلب كارت للتحقق من الهوية بس، ومفيش خصم (بيتشال الـhold بعد أيام). " +
                "مش بيقبلوا كارت prepaid ولا virtual. اختار ريجون قريب: السعودية أو الإمارات.",
            14f, txt
        )

        tv("٢. السيرفر", 18f, gold, true)
        tv(
            "اعمل VM بشكل Ampere A1، اتنين OCPU و12 جيجا رام، نظام Ubuntu. " +
                "لو ظهرت رسالة out of host capacity، جرب availability domain تاني أو استنى شوية — دي حاجة معروفة عند أوراكل.",
            14f, txt
        )

        tv("٣. من غير بورتات ولا شهادة", 18f, gold, true)
        tv(
            "نزّل Tailscale على السيرفر وعلى الموبايل بنفس الحساب. بعد كده عنوان السيرفر بيبقى 100.x.x.x " +
                "والتطبيق بيقبله زي ما هو، ومش محتاج تفتح البورت للإنترنت.",
            14f, txt
        )

        tv("٤. الأوامر على السيرفر", 18f, gold, true)
        tv(commands, 12f, txt)
        btn("انسخ الأوامر", true) {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("GG server commands", commands))
            Toast.makeText(this, "اتنسخت", Toast.LENGTH_SHORT).show()
        }

        tv("٥. اربطه بالتطبيق", 18f, gold, true)
        tv(
            "افتح شاشة GG own server وحط: Base URL = http://100.x.x.x:8080 والموديل = allam. " +
                "دوس Test؛ لو رد، خلاص. واختار Route = all لو عايز كل كلامك يروح للسيرفر.",
            14f, txt
        )

        tv("بصراحة", 18f, gold, true)
        tv(
            "على اتنين كور، السرعة المتوقعة 2-4 توكن/ث. بطيء، بس شغال ومجاني وبكلامك انت بس. " +
                "لو حبيت أسرع، السيرفر بيكبر بكورة زيادة بفلوس، والتطبيق مش هيتغير.",
            14f, dim
        )

        btn("افتح شاشة السيرفر", true) {
            startActivity(Intent(this, GgServerActivity::class.java))
        }

        val scroll = ScrollView(this)
        scroll.isFillViewport = true
        scroll.addView(root)
        setContentView(scroll)
        GgInsets.padTopBottom(scroll)
    }
}
