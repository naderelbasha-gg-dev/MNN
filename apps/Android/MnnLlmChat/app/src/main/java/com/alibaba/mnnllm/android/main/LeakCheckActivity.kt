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
        tv("When you tap Check, this email address is sent to api.xposedornot.com (XposedOrNot, free service). Nothing else is sent. Free limits: about 25 checks an hour and 100 a day, counted per internet address (IP), so on shared mobile data other people can use them up. If that service says it is busy, the app asks a second free service (leakcheck.io) using only a 24-character scrambled fingerprint of the address, never the address itself. A result you already got is kept on the phone for 10 minutes so a second tap does not use another request.", 12f, dim)
        btn("Check this email", true) { check() }
        btn("Forget the saved email", false) { prefs().edit().clear().apply(); email.setText(""); out.text = "Forgotten." }
        // Opened from a GG button: the tap was the approval, so if an email is
        // already saved start the check right away.
        if (intent.getBooleanExtra("gg_autorun", false) && email.text.toString().isNotBlank()) {
            check()
        }
        out = tv("", 14f, txt)
        tv("Phone number", 18f, gold, true)
        tv("No free service can tell you whether a phone number was leaked, so this app does not pretend to check one. " +
            "Treat the number as already public. Useful steps: ask your carrier for a SIM lock or port-out PIN, move account logins from text-message codes to an authenticator app, and be careful with unexpected texts and calls.", 13f, txt)
        tv("A result of \"not found\" only means the address is not in this one list. It does not prove it was never leaked.", 12f, dim)
        val sv = ScrollView(this); sv.addView(root); setContentView(sv)
        GgInsets.padTopBottom(sv)
    }

    private var busy = false

    private fun fingerprint(e: String): String {
        val md = java.security.MessageDigest.getInstance("SHA-256").digest(e.trim().lowercase().toByteArray())
        return md.joinToString("") { "%02x".format(it) }.take(24)
    }

    private fun get(u: String): Pair<Int, String>? = try {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 20000
        c.setRequestProperty("Accept", "application/json")
        c.setRequestProperty("User-Agent", "GG-LeakCheck/1.0 (user checks own email)")
        val code = c.responseCode
        val body = (if (code in 200..299) c.inputStream else c.errorStream)
            ?.use { it.readBytes().take(300_000).toByteArray().toString(Charsets.UTF_8) } ?: ""
        c.disconnect()
        code to body
    } catch (ex: Exception) { null }

    private fun check() {
        if (busy) return
        val e = email.text.toString().trim()
        if (!Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(e)) { out.text = "Type a valid email address first."; return }
        prefs().edit().putString("email", e).apply()
        val fp = fingerprint(e)
        val cachedAt = prefs().getLong("c_t_$fp", 0L)
        val cached = prefs().getString("c_m_$fp", null)
        if (cached != null && System.currentTimeMillis() - cachedAt < 10 * 60_000L) {
            out.text = "Shown from this phone (checked ${(System.currentTimeMillis() - cachedAt) / 60000} min ago, no new request):\n\n" + cached
            return
        }
        busy = true
        out.text = "Checking..."
        thread {
            val sb = StringBuilder()
            var msg: String? = null
            val r1 = get("https://api.xposedornot.com/v1/check-email/" + URLEncoder.encode(e, "UTF-8"))
            if (r1 != null && r1.first != 429 && r1.first !in 500..599) {
                msg = describe(r1.first, r1.second)
            } else {
                sb.append(if (r1 == null) "First service (XposedOrNot): could not be reached.\n" else "First service (XposedOrNot): busy, HTTP ${r1.first}. This app sent only one request. The free limit is counted per internet address, and mobile data often shares one address between many people.\n")
                val r2 = get("https://leakcheck.io/api/public?check=" + fp)
                if (r2 == null) {
                    sb.append("Second service (leakcheck.io): could not be reached either. Nothing was found or ruled out. Try again on Wi-Fi or in a few minutes.")
                    msg = sb.toString()
                } else {
                    val o = runCatching { JSONObject(r2.second) }.getOrNull()
                    if (o == null || r2.first == 429 || (r2.first !in 200..299 && !o.has("error"))) {
                        sb.append("Second service (leakcheck.io): busy or unusual answer (HTTP ${r2.first}). Nothing was found or ruled out. Try again on Wi-Fi or in a few minutes.")
                        msg = sb.toString()
                    } else if (o.optBoolean("success", false) && o.optInt("found", 0) > 0) {
                        val src = o.optJSONArray("sources"); val names = mutableListOf<String>()
                        if (src != null) for (k in 0 until src.length()) names.add(src.optJSONObject(k)?.optString("name") ?: "")
                        val f = o.optJSONArray("fields"); val fl = mutableListOf<String>()
                        if (f != null) for (k in 0 until f.length()) fl.add(f.optString(k))
                        feed("Email in ${o.optInt("found")} breaches", (35 + names.size.coerceAtMost(12) * 5).coerceAtMost(95), names.take(8).joinToString(", "))
                        msg = sb.toString() + "Answered by the second service (leakcheck.io), asked with a fingerprint only.\nFound in ${o.optInt("found")} known breach sources:\n" + names.filter { it.isNotBlank() }.take(200).joinToString(", ") +
                            (if (fl.isNotEmpty()) "\n\nKinds of data that were exposed somewhere in them: " + fl.joinToString(", ") else "") +
                            "\n\nThis shows names and kinds of data, never the values. Consider changing the password on those services and turning on two-step login."
                    } else {
                        feed("Email: no breach listed", 5, "Not in the second service's list either. Does not prove it was never leaked.")
                        msg = sb.toString() + "Second service (leakcheck.io): not found. This does not prove it was never leaked."
                    }
                }
            }
            val shown = msg ?: ""
            if (!shown.contains("could not be reached") && !shown.contains("busy")) {
                prefs().edit().putString("c_m_$fp", shown).putLong("c_t_$fp", System.currentTimeMillis()).apply()
            }
            runOnUiThread { busy = false; out.text = shown }
        }
    }

    /** Post one result to the shared Radar layer. The email address itself is never posted or logged. */
    private fun feed(label: String, risk: Int, detail: String) {
        RadarFeed.replace(this, "leak check", listOf(RadarResult(label, "leak", risk, detail)))
        RadarLog.add(this, "Leak check result", "Leak Check screen", "XposedOrNot", 1, listOf(label), RadarLog.shortHash(label + detail))
    }

    private fun describe(code: Int, body: String): String {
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
