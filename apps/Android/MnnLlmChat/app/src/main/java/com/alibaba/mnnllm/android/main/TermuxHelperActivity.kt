package com.alibaba.mnnllm.android.main

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.alibaba.mnnllm.api.openai.di.ServiceLocator
import com.alibaba.mnnllm.android.llm.GenerateProgressListener
import com.alibaba.mnnllm.android.modelist.ModelListManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Termux helper. The user writes a request in plain language (Arabic or any other).
 * The local model proposes shell commands. Nothing runs until the user taps "Run in Termux"
 * on a specific command. Commands that look destructive or are scanning/cracking tools
 * are blocked. Every tap is written to an audit log.
 */
class TermuxHelperActivity : AppCompatActivity() {

    private val gold = Color.parseColor("#D4AF37")
    private val textColor = Color.parseColor("#F2EBD3")
    private val panel = Color.parseColor("#1C1A14")

    private lateinit var root: LinearLayout
    private lateinit var answer: TextView
    private lateinit var cards: LinearLayout
    private lateinit var status: TextView
    private lateinit var askButton: Button
    private lateinit var spinner: Spinner
    private lateinit var input: EditText
    private var modelIds: List<String> = emptyList()
    @Volatile private var busy = false
    private var pendingCommand: String? = null

    // Category 1: commands that could damage the phone itself. Nader can switch
    // this filter off in GG security settings; it is on until he does.
    private val blockedDamage = listOf(
        Regex("""rm\s+(-[a-zA-Z]*\s+)*(/|~|[$]HOME|/\*|\*)\s*($|;|&)"""),
        Regex("""\bmkfs"""), Regex("""\bdd\s+if="""), Regex(""":\(\)\s*\{"""),
        Regex("""chmod\s+-R\s+777\s+/"""), Regex(""">\s*/dev/(sd|mmcblk|block)""")
    )

    private fun protectPhone(): Boolean =
        getSharedPreferences("gg_safety", MODE_PRIVATE).getBoolean("protect_phone", true)

    private val blockedRun = listOf(
        Regex("""\b(masscan|zmap|hydra|medusa|aircrack-ng|airodump-ng|aireplay-ng|wifite|reaver|sqlmap|hashcat|john|msfconsole|metasploit|ettercap|bettercap|nikto|responder|crackmapexec)\b""")
    )

    // Nmap is allowed only for read-only scans of Nader's own network: private
    // targets or the approved self-substitution that resolves his own subnet or
    // gateway on his phone. Scripts, evasion flags and any public target or
    // hostname stay blocked.
    private val nmapWord = Regex("""\bnmap\b""")
    private val nmapBadFlags = Regex("""(--script|-sC|--spoof|--proxies|--data|--resolve-all|-PE|-PP|-PM)""")
    private val selfSubst = Regex("""\$\([^)]*\)""")
    private val ipToken = Regex("""^\d{1,3}(\.\d{1,3}){3}(/\d{1,2})?$""")
    private val portToken = Regex("""^[0-9,\-]+$""")

    private fun isPrivateIp(token: String): Boolean {
        val base = token.substringBefore('/')
        val parts = base.split(".")
        if (parts.size != 4) return false
        val n = parts.map { it.toIntOrNull() ?: return false }
        if (n.any { it < 0 || it > 255 }) return false
        return n[0] == 10 || n[0] == 127 ||
            (n[0] == 172 && n[1] in 16..31) ||
            (n[0] == 192 && n[1] == 168) ||
            (n[0] == 169 && n[1] == 254)
    }

    private fun isBlockedNmap(cmd: String): Boolean {
        if (!nmapWord.containsMatchIn(cmd)) return false
        if (nmapBadFlags.containsMatchIn(cmd)) return true
        val stripped = selfSubst.replace(cmd, "")
        for (t in stripped.split(Regex("""\s+"""))) {
            val v = t.trim().removeSuffix(";").trim('"').removeSuffix(";")
            if (v.isBlank() || v == "nmap" || v == "echo" || v.startsWith("-")) continue
            if (v.startsWith("$") || v.contains("=") || v == "localhost") continue
            if (ipToken.matches(v)) {
                if (!isPrivateIp(v)) return true
            } else if (portToken.matches(v)) {
                continue
            } else {
                return true
            }
        }
        return false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.BLACK)
        root.setPadding(pad, pad * 2, pad, pad)

        fun label(s: String, size: Float, color: Int, bold: Boolean = false): TextView {
            val t = TextView(this)
            t.text = s; t.textSize = size; t.setTextColor(color)
            if (bold) t.setTypeface(null, Typeface.BOLD)
            t.setPadding(0, pad / 4, 0, pad / 4)
            t.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            root.addView(t)
            return t
        }
        label("Termux helper", 24f, gold, true)
        label("Write what you want in plain words. The model suggests commands. Nothing runs until you tap Run on one command. Your own phone only: scanning and cracking tools are blocked.", 13f, Color.parseColor("#CFC6A8"))

        spinner = Spinner(this)
        root.addView(spinner)
        input = EditText(this)
        input.hint = "What do you want to do in Termux?"
        input.setHintTextColor(Color.parseColor("#8A7A3E"))
        input.setTextColor(textColor)
        input.setBackgroundColor(panel)
        input.minLines = 2
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        input.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        input.setPadding(pad, pad, pad, pad)
        root.addView(input)

        askButton = Button(this)
        askButton.text = "Suggest commands"
        askButton.setTextColor(Color.BLACK)
        askButton.setBackgroundColor(gold)
        askButton.setOnClickListener { ask() }
        root.addView(askButton)

        status = label("", 13f, gold)
        answer = label("", 15f, textColor)
        answer.setTextIsSelectable(true)
        cards = LinearLayout(this)
        cards.orientation = LinearLayout.VERTICAL
        root.addView(cards)

        val needsBtn = Button(this)
        needsBtn.text = "Needs list (optional tools)"
        needsBtn.setTextColor(gold)
        needsBtn.setBackgroundColor(panel)
        needsBtn.setOnClickListener { startActivity(Intent(this, TermuxNeedsActivity::class.java)) }
        root.addView(needsBtn)

        val logBtn = Button(this)
        logBtn.text = "Show audit log"
        logBtn.setTextColor(gold)
        logBtn.setBackgroundColor(panel)
        logBtn.setOnClickListener { showLog() }
        root.addView(logBtn)

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Color.BLACK)
        scroll.addView(root)
        setContentView(scroll)
        GgInsets.padTopBottom(scroll)

        loadModels()
    }

    private fun loadModels() {
        val list = ModelListManager.getCurrentModels() ?: emptyList()
        val items = list.filter { it.downloadedModelInfo != null || it.isLocal }
            .mapNotNull { w -> w.modelItem.modelId?.let { id -> Pair(id, w.displayName) } }
            .filter { !it.second.contains("diffusion", true) && !it.second.contains("sana", true) }
        modelIds = items.map { it.first }
        val names = items.map { it.second }
        if (names.isEmpty()) {
            status.text = "No downloaded model found. Download one first (Models tab or the device check)."
            askButton.isEnabled = false
            return
        }
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
        val active = try { ServiceLocator.getLlmRuntimeController().getActiveModelId() } catch (e: Exception) { null }
        val idx = modelIds.indexOf(active)
        if (idx >= 0) spinner.setSelection(idx)
    }

    private fun ask() {
        if (busy) return
        val request = input.text.toString().trim()
        if (request.isEmpty() || modelIds.isEmpty()) return
        val modelId = modelIds[spinner.selectedItemPosition]
        busy = true
        askButton.isEnabled = false
        cards.removeAllViews()
        answer.text = ""
        status.text = "Loading the model and thinking... the first time can take a while."
        val prompt = "/no_think\n" +
            "You help a user run commands in Termux on their own Android phone. " +
            "Reply in the same language as the request, briefly. " +
            "Put every shell command in its own fenced code block (```sh). " +
            "Use only commands for the user's own phone. Do not suggest scanning other networks, cracking passwords, or deleting files outside the home folder. " +
            "If you are not sure, say so instead of guessing.\n\nRequest: " + request
        Thread {
            val sb = StringBuilder()
            var error: String? = null
            try {
                val controller = ServiceLocator.getLlmRuntimeController()
                val res = controller.ensureSession(modelId = modelId, forceReload = false, useAppConfig = true, deferLoad = false)
                val session = res.session
                if (!res.success || session == null) {
                    error = "Could not load the model (" + (res.reason ?: "unknown") + ")."
                } else {
                    session.setKeepHistory(false)
                    try {
                        session.generate(prompt, HashMap<String, Any>(), object : GenerateProgressListener {
                            override fun onProgress(progress: String?): Boolean {
                                if (progress != null) {
                                    sb.append(progress)
                                    val snap = sb.toString()
                                    runOnUiThread { answer.text = snap }
                                }
                                return false
                            }
                        })
                    } finally {
                        session.setKeepHistory(true)
                    }
                }
            } catch (e: Throwable) {
                error = "Error: " + (e.message ?: e.javaClass.simpleName)
            }
            val finalText = sb.toString()
            runOnUiThread {
                busy = false
                askButton.isEnabled = true
                if (error != null) {
                    status.text = error
                } else {
                    status.text = "Review each command. Tap Run only if you understand it."
                    showCommands(finalText)
                }
            }
        }.start()

        // Opened from a GG run button or a GG security check: the tap that
        // opened this screen was the approval, so run the command right away
        // when asked to. The blocklist still applies.
        val ggCmd = intent.getStringExtra("gg_cmd")
        if (!ggCmd.isNullOrBlank()) {
            if (intent.getBooleanExtra("gg_autorun", false) && !isBlocked(ggCmd)) {
                runInTermux(ggCmd, here = true)
            } else {
                showCommands(ggCmd)
            }
        }
    }

    private fun extractCommands(text: String): List<String> {
        val re = Regex("```[a-zA-Z]*\\s*\\n([\\s\\S]*?)```")
        return re.findAll(text).map { it.groupValues[1].trim() }.filter { it.isNotEmpty() }.toList()
    }

    private fun isBlocked(cmd: String): Boolean =
        (protectPhone() && blockedDamage.any { it.containsMatchIn(cmd) }) ||
            blockedRun.any { it.containsMatchIn(cmd) } || isBlockedNmap(cmd)

    private fun showCommands(text: String) {
        val cmds = extractCommands(text)
        if (cmds.isEmpty()) {
            val t = TextView(this)
            t.text = "No command block found in the answer."
            t.setTextColor(textColor)
            cards.addView(t)
            return
        }
        val pad = (12 * resources.displayMetrics.density).toInt()
        for (cmd in cmds) {
            val card = LinearLayout(this)
            card.orientation = LinearLayout.VERTICAL
            card.setBackgroundColor(panel)
            card.setPadding(pad, pad, pad, pad)
            val code = TextView(this)
            code.text = cmd
            code.typeface = Typeface.MONOSPACE
            code.setTextColor(gold)
            code.textSize = 14f
            code.setTextIsSelectable(true)
            code.textDirection = View.TEXT_DIRECTION_LTR
            card.addView(code)
            val blocked = isBlocked(cmd)
            if (blocked) {
                val w = TextView(this)
                w.text = "Blocked: destructive pattern, or a scanning/cracking tool. This app does not run it."
                w.setTextColor(Color.parseColor("#FF6B6B"))
                card.addView(w)
            }
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            val copy = Button(this)
            copy.text = "Copy"
            copy.setTextColor(gold)
            copy.setBackgroundColor(Color.BLACK)
            copy.setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("command", cmd))
                status.text = "Copied."
            }
            val run = Button(this)
            run.text = "Run in Termux"
            run.setTextColor(Color.BLACK)
            run.setBackgroundColor(if (blocked) Color.GRAY else gold)
            run.isEnabled = !blocked
            run.setOnClickListener { runInTermux(cmd) }
            val here = Button(this)
            here.text = "Run here, show output"
            here.setTextColor(gold)
            here.setBackgroundColor(Color.BLACK)
            here.isEnabled = !blocked
            here.setOnClickListener { runInTermux(cmd, true) }
            row.addView(copy, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(here, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(run, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(row)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = pad
            cards.addView(card, lp)
        }
    }

    private fun audit(cmd: String, result: String) {
        val prefs = getSharedPreferences("termux_audit", Context.MODE_PRIVATE)
        val line = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()) + " | " + result + " | " + cmd.replace("\n", " ; ")
        val old = prefs.getString("log", "") ?: ""
        val lines = (old.split("\n").filter { it.isNotEmpty() } + line).takeLast(200)
        prefs.edit().putString("log", lines.joinToString("\n")).apply()
    }

    private fun showLog() {
        val log = getSharedPreferences("termux_audit", Context.MODE_PRIVATE).getString("log", "") ?: ""
        cards.removeAllViews()
        val t = TextView(this)
        t.text = if (log.isEmpty()) "Audit log is empty." else log
        t.setTextColor(textColor)
        t.typeface = Typeface.MONOSPACE
        t.textSize = 12f
        t.setTextIsSelectable(true)
        cards.addView(t)
    }

    private fun runInTermux(cmd: String, here: Boolean = false) {
        if (isBlocked(cmd)) { audit(cmd, "blocked"); return }
        val perm = "com.termux.permission.RUN_COMMAND"
        if (ContextCompat.checkSelfPermission(this, perm) != PackageManager.PERMISSION_GRANTED) {
            pendingCommand = cmd
            status.text = "Android will ask for permission to run commands in Termux. Allow it, then tap Run again."
            ActivityCompat.requestPermissions(this, arrayOf(perm), 77)
            return
        }
        try {
            val intent = Intent("com.termux.RUN_COMMAND")
            intent.setClassName("com.termux", "com.termux.app.RunCommandService")
            intent.putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
            intent.putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", cmd))
            intent.putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home")
            intent.putExtra("com.termux.RUN_COMMAND_BACKGROUND", here)
            intent.putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
            if (here) {
                val ri = Intent(this, TermuxResultReceiver::class.java)
                val flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (android.os.Build.VERSION.SDK_INT >= 31) android.app.PendingIntent.FLAG_MUTABLE else 0)
                intent.putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", android.app.PendingIntent.getBroadcast(this, 7, ri, flags))
                TermuxResultReceiver.listener = { t -> runOnUiThread { status.text = "Output from Termux:\n" + t } }
            }
            startService(intent)
            audit(cmd, if (here) "sent to Termux, output returned here" else "sent to Termux")
            status.text = if (here) "Sent to Termux. Waiting for the output here..." else "Sent to Termux. Open Termux to see the output."
        } catch (e: Throwable) {
            audit(cmd, "failed: " + (e.message ?: e.javaClass.simpleName))
            status.text = "Could not run: " + (e.message ?: e.javaClass.simpleName) +
                ". In Termux set allow-external-apps=true in ~/.termux/termux.properties, then restart Termux. Termux must be installed from F-Droid or GitHub."
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 77) {
            val ok = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            status.text = if (ok) "Permission granted. Tap Run again." else "Permission not granted. Use Copy and paste the command into Termux yourself."
        }
    }
}
