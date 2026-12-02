package com.alibaba.mnnllm.android.main

import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread

/**
 * Leak check for the user's OWN email. Text only. One request, on tap, to the free XposedOrNot API
 * (api.xposedornot.com, no key). Only the typed email address is sent. No files are downloaded, nothing
 * is opened or run, nothing is posted. The address is kept in private app storage until the user taps Forget.
 */
class LeakCheckActivity : AppCompatActivity() {
    private val gold = Color.parseColor("#D4AF37")
    private val txt = Color.parseColor("#F2EBD3")
    private val dim = Color.parseColor("#CFC6A8")
    private lateinit var out: TextView
    private lateinit var email: EditText

    private fun prefs() = getSharedPreferences("leak_check", Context.MODE_PRIVATE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        val pad = (20 * d).toInt()
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#05070A"))
        root.setPadding(pad, pad * 2, pad, pad)
        fun tv(s: String, size: Float, color: Int, bold: Boolean = false): TextView {
            val t = TextView(this); t.text = s; t.textSize = size; t.setTextColor(color)
            if (bold) t.setTypeface(null, android.graphics.Typeface.BOLD)
            t.setPadding(0, pad / 4, 0, pad / 4); root.addView(t); return t
        }
        fun btn(label: String, primary: Boolean, a: () -> Unit) {
            val b = Button(this); b.text = label; b.isAllCaps = false
            b.setTextColor(if (primary) Color.BLACK else gold)
            b.setBackgroundColor(if (primary) gold else Color.parseColor("#1C1A14"))
            b.setOnClickListener { a() }
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = pad / 4; root.addView(b, lp)
        }
        tv("Leak check", 24f, gold, true)
        tv("Checks your own email against a free list of known public data breaches. It shows breach names only, never passwords.", 13f, dim)
        email = EditText(this)
        email.hint = "your email"
        email.setTextColor(txt); email.setHintTextColor(dim)
        email.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        email.setText(prefs().getString("email", "") ?: "")
        root.addView(email)
        tv("When you tap Check, this email address is sent to api.xposedornot.com (XposedOrNot, free service). Nothing else is sent. Free limits: about 25 checks an hour and 100 a day.", 12f, dim)
        btn("Check this email", true) { check() }
        btn("Forget the saved email", false) { prefs().edit().remove("email").apply(); email.setText(""); out.text = "Forgotten." }
        out = tv("", 14f, txt)
        tv("Phone number", 18f, gold, true)
        tv("No free service can tell you whether a phone number was leaked, so this app does not pretend to check one. " +
            "Treat the number as already public. Useful steps: ask your carrier for a SIM lock or port-out PIN, move account logins from text-message codes to an authenticator app, and be careful with unexpected texts and calls.", 13f, txt)
        tv("A result of \"not found\" only means the address is not in this one list. It does not prove it was never leaked.", 12f, dim)
        val sv = ScrollView(this); sv.addView(root); setContentView(sv)
    }

    private fun check() {
        val e = email.text.toString().trim()
        if (!Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(e)) { out.text = "Type a valid email address first."; return }
        prefs().edit().putString("email", e).apply()
        out.text = "Checking..."
        thread {
            val msg = try {
                val url = URL("https://api.xposedornot.com/v1/check-email/" + URLEncoder.encode(e, "UTF-8"))
                val c = url.openConnection() as HttpURLConnection
                c.connectTimeout = 15000; c.readTimeout = 20000
                c.setRequestProperty("Accept", "application/json")
                val code = c.responseCode
                val body = (if (code in 200..299) c.inputStream else c.errorStream)
                    ?.use { it.readBytes().take(300_000).toByteArray().toString(Charsets.UTF_8) } ?: ""
                c.disconnect()
                describe(code, body)
            } catch (ex: Exception) {
                "Could not reach the service (${ex.javaClass.simpleName}). Check the internet connection and try again. Nothing was found or ruled out."
            }
            runOnUiThread { out.text = msg }
        }
    }

    /** Post one result to the shared Radar layer. The email address itself is never posted or logged. */
    private fun feed(label: String, risk: Int, detail: String) {
        RadarFeed.replace(this, "leak check", listOf(RadarResult(label, "leak", risk, detail)))
        RadarLog.add(this, "Leak check result", "Leak Check screen", "XposedOrNot", 1, listOf(label), RadarLog.shortHash(label + detail))
    }

    private fun describe(code: Int, body: String): String {
        if (code == 429) return "Rate limit reached (free service). Wait and try again later."
        val o = runCatching { JSONObject(body) }.getOrNull()
            ?: return "Unexpected answer from the service (HTTP $code). Nothing was found or ruled out."
        val names = mutableListOf<String>()
        val b: JSONArray? = o.optJSONArray("breaches")
        if (b != null) {
            for (i in 0 until b.length()) {
                val x = b.opt(i)
                if (x is JSONArray) for (j in 0 until x.length()) names.add(x.optString(j))
                else if (x != null) names.add(x.toString())
            }
        }
        if (names.isNotEmpty()) {
            feed("Email in ${names.size} breaches", (35 + names.size * 5).coerceAtMost(95), names.take(8).joinToString(", "))
            return "Found in ${names.size} known breaches:\n" + names.take(200).joinToString(", ") +
                "\n\nThis is a list of breach names. Consider changing the password on those services and turning on two-step login."
        }
        if (o.has("Error") || code == 404) { feed("Email: no breach listed", 5, "Not in XposedOrNot list. Does not prove it was never leaked."); return "Not found in XposedOrNot's list of known breaches. This does not prove it was never leaked." }
        return "No breaches listed for this address (HTTP $code)."
    }
}
