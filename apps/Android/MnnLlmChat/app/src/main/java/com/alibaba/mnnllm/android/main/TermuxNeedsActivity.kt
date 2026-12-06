package com.alibaba.mnnllm.android.main

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Termux needs list. A fixed list of optional tools with the exact install command, what each is for and a risk note.
 * Nothing runs unless the user taps "Run in Termux" on one item. "Done" ticks are his own notes, stored on this phone;
 * the app cannot read Termux, so it cannot know what is installed. Every tap is added to the Termux audit log.
 * These commands only INSTALL tools. They do not run anything against an email, number or network.
 */
class TermuxNeedsActivity : AppCompatActivity() {
    private val gold = Color.parseColor("#D4AF37")
    private val txt = Color.parseColor("#F2EBD3")
    private val dim = Color.parseColor("#CFC6A8")
    private val panel = Color.parseColor("#1C1A14")
    private lateinit var status: TextView
    private var pending: String? = null

    private data class Need(val id: String, val title: String, val why: String, val cmd: String, val risk: String)

    private val needs = listOf(
        Need("base", "Update Termux packages", "Keeps Termux's package list current. Do this first.",
            "pkg update -y && pkg upgrade -y",
            "Changes installed packages inside Termux only. Can take several minutes."),
        Need("core", "Python, git and curl", "Needed by most of the tools below.",
            "pkg install -y python git curl",
            "Installs from the Termux package repository."),
        Need("tor", "Tor (SOCKS proxy)", "Optional. Lets Termux tools send traffic through Tor. Not needed for the app's Leak check or Page reader.",
            "pkg install -y tor",
            "Slower connections. Some sites block Tor. Using it is not an anonymity guarantee."),
        Need("holehe", "Holehe", "Shows which sites have an account with your own email. Install only; you run it yourself.",
            "pip install holehe",
            "Installs from PyPI. When you later run it, it contacts 120+ sites with the email you give it. Not tested here."),
        Need("h8mail", "h8mail", "Email breach search. Free only against breach files you already have; other sources need paid keys.",
            "pip install h8mail",
            "Installs from PyPI. Do not feed it stolen dumps. Not tested here."),
        Need("torbot", "TorBot", "Crawls onion pages you choose and maps their links. Needs Python 3.11 or newer.",
            "pip install torbot",
            "Installs from PyPI. Opens untrusted pages when run. Whether it installs cleanly in Termux is not verified."),
        Need("strix", "Strix (info only, runs on a PC)", "Open-source AI security tester (Apache-2.0). Use it only on apps and systems you own. It needs Docker and an LLM (your own API key or a local model), so it does not run in Termux on a phone. On your own PC the docs say: pipx install strix-agent, then strix --target ./your-app. Source: https://docs.strix.ai/quickstart",
            "",
            "Nothing runs from this app. Docker and an LLM are required, and an API key you pay for may be needed. Scanning anything that is not yours is illegal."),
        Need("cai", "CAI, Cybersecurity AI (info only, run on a PC)", "Open-source AI security framework by Alias Robotics (PyPI: cai-framework, MIT plus a proprietary edition; free for research). Use it only on systems you own. It needs an LLM (your own API key or a local model) and is built for a PC, not Termux on a phone. Not installed or tested by this app. Source: https://pypi.org/project/cai-framework/",
            "",
            "Needs a model or paid API key of your own. Scanning anything that is not yours is illegal. Commercial use needs their license."),
        Need("openai-agents", "OpenAI Agents SDK (info only)", "OpenAI's open-source Python library for building agents (PyPI: openai-agents; CAI is built on it). The library is free, but its normal use calls OpenAI's paid API with your own key. In Termux you can try: pip install openai-agents. Not tested here. Source: https://github.com/openai/openai-agents-python",
            "",
            "Calls cost money on your own OpenAI account. This app never spends and never stores a key for it."),
        Need("artex", "ARTEX (info only, not installable)", "An AI hacking tool the FBI warned about in a public alert. The developer removed the repository, and it needs outside LLMs. This app does not install it and will not run it. Reading: https://www.ic3.gov/CSA/2026/261113.Pdf",
            "",
            "Used in real attacks according to the FBI. Not offered here.")
    )

    private val blocked = listOf(
        Regex("""\b(nmap|masscan|zmap|hydra|medusa|aircrack-ng|wifite|reaver|sqlmap|hashcat|john|msfconsole|metasploit|ettercap|bettercap|nikto|responder|crackmapexec)\b""")
    )

    private fun prefs() = getSharedPreferences("termux_needs", Context.MODE_PRIVATE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        val pad = (16 * d).toInt()
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.BLACK)
        root.setPadding(pad, pad * 2, pad, pad)
        fun tv(s: String, size: Float, color: Int, bold: Boolean = false, parent: LinearLayout = root): TextView {
            val t = TextView(this); t.text = s; t.textSize = size; t.setTextColor(color)
            if (bold) t.setTypeface(null, Typeface.BOLD)
            t.setPadding(0, pad / 4, 0, pad / 4)
            t.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            parent.addView(t); return t
        }
        tv("Termux needs", 24f, gold, true)
        tv("Optional tools, with the exact command. Nothing runs unless you tap Run on one item. These commands only install tools. The app cannot see what is installed in Termux, so the tick is your own note.", 13f, dim)
        tv("Termux needs allow-external-apps=true in ~/.termux/termux.properties for the Run button to work. Copy always works.", 12f, dim)
        status = tv("", 13f, gold)
        for (n in needs) {
            val card = LinearLayout(this)
            card.orientation = LinearLayout.VERTICAL
            card.setBackgroundColor(panel)
            card.setPadding(pad, pad, pad, pad)
            tv(n.title, 16f, gold, true, card)
            tv(n.why, 13f, txt, false, card)
            if (n.cmd.isNotEmpty()) {
                val code = tv(n.cmd, 14f, gold, false, card)
                code.typeface = Typeface.MONOSPACE; code.textDirection = View.TEXT_DIRECTION_LTR; code.setTextIsSelectable(true)
            }
            tv("Risk: " + n.risk, 12f, dim, false, card)
            if (n.cmd.isEmpty()) {
                val lp0 = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp0.topMargin = pad
                root.addView(card, lp0)
                continue
            }
            val isBlocked = blocked.any { it.containsMatchIn(n.cmd) }
            val row = LinearLayout(this); row.orientation = LinearLayout.HORIZONTAL
            val copy = Button(this); copy.text = "Copy"; copy.isAllCaps = false
            copy.setTextColor(gold); copy.setBackgroundColor(Color.BLACK)
            copy.setOnClickListener {
                (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("command", n.cmd))
                status.text = "Copied."
            }
            val run = Button(this); run.text = "Run in Termux"; run.isAllCaps = false
            run.setTextColor(Color.BLACK); run.setBackgroundColor(if (isBlocked) Color.GRAY else gold); run.isEnabled = !isBlocked
            run.setOnClickListener { runInTermux(n.cmd) }
            row.addView(copy, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(run, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(row)
            val cb = CheckBox(this); cb.text = "Done (my own note)"; cb.setTextColor(txt)
            cb.isChecked = prefs().getBoolean("done_" + n.id, false)
            cb.setOnCheckedChangeListener { _, v -> prefs().edit().putBoolean("done_" + n.id, v).apply() }
            card.addView(cb)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = pad
            root.addView(card, lp)
        }
        tv("Not listed on purpose: scanning or cracking tools, and Kali. They are blocked in this app.", 12f, dim)
        val sv = ScrollView(this); sv.setBackgroundColor(Color.BLACK); sv.addView(root); setContentView(sv)
        GgInsets.padTopBottom(sv)
    }

    private fun audit(cmd: String, result: String) {
        val p = getSharedPreferences("termux_audit", Context.MODE_PRIVATE)
        val line = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()) + " | needs list: " + result + " | " + cmd.replace("\n", " ; ")
        val old = p.getString("log", "") ?: ""
        p.edit().putString("log", (old.split("\n").filter { it.isNotEmpty() } + line).takeLast(200).joinToString("\n")).apply()
    }

    private fun runInTermux(cmd: String) {
        if (blocked.any { it.containsMatchIn(cmd) }) { audit(cmd, "blocked"); return }
        val perm = "com.termux.permission.RUN_COMMAND"
        if (ContextCompat.checkSelfPermission(this, perm) != PackageManager.PERMISSION_GRANTED) {
            pending = cmd
            status.text = "Android will ask for permission to run commands in Termux. Allow it, then tap Run again."
            ActivityCompat.requestPermissions(this, arrayOf(perm), 78)
            return
        }
        try {
            val intent = Intent("com.termux.RUN_COMMAND")
            intent.setClassName("com.termux", "com.termux.app.RunCommandService")
            intent.putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
            intent.putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", cmd))
            intent.putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home")
            intent.putExtra("com.termux.RUN_COMMAND_BACKGROUND", false)
            intent.putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
            startService(intent)
            audit(cmd, "sent to Termux")
            status.text = "Sent to Termux. Open Termux to watch it run."
        } catch (e: Throwable) {
            audit(cmd, "failed: " + (e.message ?: e.javaClass.simpleName))
            status.text = "Could not run: " + (e.message ?: e.javaClass.simpleName) + ". Use Copy and paste it into Termux yourself."
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 78) {
            val ok = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            status.text = if (ok) "Permission granted. Tap Run again." else "Permission not granted. Use Copy and paste the command into Termux yourself."
        }
    }
}
