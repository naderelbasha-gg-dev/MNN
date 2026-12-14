// GG command runner: runs a command Nader typed in the chat, in Termux, with no shell.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.chat

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.alibaba.mnnllm.android.main.TermuxResultReceiver
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A command Nader types in the chat (starting with a dollar sign or /run) is his own
 * authorization, so it runs right away. A command GG proposes shows one run button
 * and runs on that tap. Both go through the same path: the command is split into an
 * argument array and handed to Termux with an absolute program path. There is no shell,
 * so pipes, semicolons and command substitution do not work. Cracking tools and
 * scans of networks or devices that are not his stay blocked. Every command is logged
 * on the phone, and one lock blocks all new runs.
 */
object GgCmdRunner {

    private const val PREFS = "gg_cmd"
    private const val BIN = "/data/data/com.termux/files/usr/bin/"
    private const val LOG_FILE = "gg_cmd_log.jsonl"

    /** Set by the open chat screen so a GG run button goes through the same path. */
    @Volatile
    var buttonHook: ((String) -> Unit)? = null

    fun parseTyped(text: String?): String? {
        val t = text?.trim() ?: return null
        val cmd = when {
            t.startsWith("/run ") -> t.removePrefix("/run ").trim()
            t.startsWith('$') -> t.substring(1).trim()
            else -> return null
        }
        return if (cmd.isEmpty()) null else cmd
    }

    private val BAD_CHARS = setOf(';', '|', '&', '<', '>', '`', '$', '(', ')')

    /** Split into arguments. Quotes group words. Returns null when a shell operator shows up. */
    fun tokenize(cmd: String): List<String>? {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var quote = '\u0000'
        var has = false
        for (c in cmd) {
            if (quote != '\u0000') {
                if (c == quote) quote = '\u0000' else cur.append(c)
            } else if (c == '"' || c == '\'') {
                quote = c
                has = true
            } else if (c.isWhitespace()) {
                if (cur.isNotEmpty() || has) {
                    out.add(cur.toString())
                    cur.setLength(0)
                    has = false
                }
            } else if (c in BAD_CHARS) {
                return null
            } else {
                cur.append(c)
            }
        }
        if (quote != '\u0000') return null
        if (cur.isNotEmpty() || has) out.add(cur.toString())
        return out
    }

    // ----- blocked categories -----

    private val cracking = Regex("""\b(masscan|zmap|hydra|medusa|aircrack-ng|airodump-ng|aireplay-ng|wifite|reaver|sqlmap|hashcat|john|msfconsole|metasploit|ettercap|bettercap|nikto|responder|crackmapexec)\b""")
    private val damage = listOf(
        Regex("""rm\s+(-[a-zA-Z]*\s+)*(/|~|[$]HOME|/\*|\*)\s*($|;|&)"""),
        Regex("""\bmkfs"""), Regex("""\bdd\s+if="""),
        Regex("""chmod\s+-R\s+777\s+/"""), Regex(""">\s*/dev/(sd|mmcblk|block)""")
    )
    private val shells = setOf("sh", "bash", "dash", "zsh", "ash", "ksh", "fish", "eval", "exec")
    private val nmapWord = Regex("""\bnmap\b""")
    private val nmapBadFlags = Regex("""^(--script|-sC|--spoof|--proxies|--data|--resolve-all|-PE|-PP|-PM)""")
    private val ipToken = Regex("""^\d{1,3}(\.\d{1,3}){3}(/\d{1,2})?$""")
    private val portToken = Regex("""^[0-9,\-]+$""")

    private fun isPrivateIp(token: String): Boolean {
        val parts = token.substringBefore('/').split(".")
        if (parts.size != 4) return false
        val n = parts.map { it.toIntOrNull() ?: return false }
        if (n.any { it < 0 || it > 255 }) return false
        return n[0] == 10 || n[0] == 127 ||
            (n[0] == 172 && n[1] in 16..31) ||
            (n[0] == 192 && n[1] == 168) ||
            (n[0] == 169 && n[1] == 254)
    }

    private fun nmapNotHis(tokens: List<String>): Boolean {
        for (t in tokens) {
            if (t.contains("nmap") || t.isBlank()) continue
            if (nmapBadFlags.containsMatchIn(t)) return true
            if (t.startsWith("-") || t == "localhost" || portToken.matches(t)) continue
            if (ipToken.matches(t)) {
                if (!isPrivateIp(t)) return true
            } else {
                return true
            }
        }
        return false
    }

    fun protectPhone(c: Context): Boolean =
        c.getSharedPreferences("gg_safety", Context.MODE_PRIVATE).getBoolean("protect_phone", true)

    fun locked(c: Context): Boolean = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("locked", false)

    fun setLocked(c: Context, v: Boolean) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("locked", v).apply()
    }

    fun disabledTools(c: Context): String =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("disabled", "") ?: ""

    fun setDisabledTools(c: Context, v: String) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("disabled", v).apply()
    }

    /** Returns the reason a command must not run, or null when it may. */
    private fun why(c: Context, cmd: String, tokens: List<String>): String? {
        val tool = tokens[0].substringAfterLast('/').lowercase(Locale.US)
        // A step-up segment could leave the folder the run is pinned to, so it is refused here too.
        if (tokens.any { GgPathGuard.hasStepUp(it) }) return "المسار فيه .. وده ممنوع. المسارات جوه مجلد GG بس."
        if (tool in shells) return "الأمر ده بيفتح شيل. التنفيذ هنا من غير شيل: اكتب الأمر نفسه."
        val disabled = disabledTools(c).split(",").map { it.trim().lowercase(Locale.US) }.filter { it.isNotEmpty() }
        if (tool in disabled) return "الأداة $tool مقفولة من شاشة سجل الأوامر."
        if (cracking.containsMatchIn(cmd)) return "أدوات الكراك والاختراق مش متضمنة في التطبيق."
        if (nmapWord.containsMatchIn(cmd) && nmapNotHis(tokens)) {
            return "Nmap بيشتغل على شبكتك إنت بس (عناوين خاصة). الهدف ده مرفوض."
        }
        if (protectPhone(c) && damage.any { it.containsMatchIn(cmd) }) {
            return "حماية الموبايل شغالة وبتمنع الأمر ده. تقدر تقفلها من شاشة GG security."
        }
        return null
    }

    /**
     * Run a command now. Returns an Arabic message when it did not start, or null when it
     * was sent to Termux. onDone gets the output text when Termux answers.
     */
    fun run(act: Activity, cmd: String, source: String, onDone: (String) -> Unit): String? {
        if (locked(act)) {
            log(act, source, cmd, "refused: locked")
            return "التنفيذ مقفول. افتحه من شاشة سجل الأوامر."
        }
        val tokens = tokenize(cmd)
        if (tokens == null || tokens.isEmpty()) {
            log(act, source, cmd, "refused: shell operators")
            return "من غير ; | & > < ` $ وأقواس: أمر واحد في الرسالة. التنفيذ من غير شيل."
        }
        val reason = why(act, cmd, tokens)
        if (reason != null) {
            log(act, source, cmd, "refused: $reason")
            return reason
        }
        val perm = "com.termux.permission.RUN_COMMAND"
        if (ContextCompat.checkSelfPermission(act, perm) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(act, arrayOf(perm), 78)
            return "أندرويد هيسألك إذن تشغيل أوامر في Termux. اسمح وابعت الأمر تاني."
        }
        return try {
            val exe = if (tokens[0].contains('/')) tokens[0] else BIN + tokens[0]
            val rest = tokens.drop(1)
            val intent = Intent("com.termux.RUN_COMMAND")
            intent.setClassName("com.termux", "com.termux.app.RunCommandService")
            // timeout caps a run at 5 minutes; no shell is involved anywhere.
            intent.putExtra("com.termux.RUN_COMMAND_PATH", BIN + "timeout")
            intent.putExtra("com.termux.RUN_COMMAND_ARGUMENTS", (listOf("300", exe) + rest).toTypedArray())
            intent.putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home")
            intent.putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
            intent.putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
            intent.putExtra("com.termux.RUN_COMMAND_COMMAND_LABEL", "GG: " + tokens[0])
            intent.putExtra("com.termux.RUN_COMMAND_COMMAND_DESCRIPTION", cmd.take(200))
            val ri = Intent(act, TermuxResultReceiver::class.java)
            val flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                (if (android.os.Build.VERSION.SDK_INT >= 31) android.app.PendingIntent.FLAG_MUTABLE else 0)
            intent.putExtra("com.termux.RUN_COMMAND_PENDING_INTENT",
                android.app.PendingIntent.getBroadcast(act, 7, ri, flags))
            val app = act.applicationContext
            TermuxResultReceiver.listener = { text ->
                val exit = Regex("exit code (-?\\d+)").find(text)?.groupValues?.get(1) ?: "?"
                log(app, source, cmd, "result", exit, text)
                onDone(text)
            }
            act.startService(intent)
            log(act, source, cmd, "sent")
            null
        } catch (e: Throwable) {
            log(act, source, cmd, "failed: " + (e.message ?: e.javaClass.simpleName))
            "مقدرتش أشغّل: " + (e.message ?: e.javaClass.simpleName) +
                ". في Termux فعّل allow-external-apps=true في ~/.termux/termux.properties وأعد تشغيله."
        }
    }

    /** Chat text for a finished command: the command, exit code only when not zero, the output. */
    fun formatForChat(cmd: String, result: String): String {
        val exit = Regex("exit code (-?\\d+)").find(result)?.groupValues?.get(1)
        val body = result.replaceFirst(Regex("^exit code 0\\n"), "").trim()
        val head = if (exit != null && exit != "0") "\$ $cmd\n(exit code $exit)" else "\$ $cmd"
        return head + "\n" + body.take(6000) + "\n\nاشرح النتيجة باختصار."
    }

    // ----- log (on the phone only) -----

    @Synchronized
    fun log(c: Context, source: String, cmd: String, decision: String, exit: String = "", output: String = "") {
        try {
            val o = JSONObject()
            o.put("time", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
            o.put("source", source)
            o.put("cmd", cmd.take(500))
            o.put("decision", decision.take(300))
            o.put("exit", exit)
            o.put("size", output.length)
            o.put("output", output.take(20000))
            val f = File(c.filesDir, LOG_FILE)
            val lines = (if (f.exists()) f.readLines() else emptyList()) + o.toString()
            f.writeText(lines.takeLast(300).joinToString("\n") + "\n")
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun readLog(c: Context): List<JSONObject> {
        val f = File(c.filesDir, LOG_FILE)
        return (if (f.exists()) f.readLines() else emptyList())
            .mapNotNull { runCatching { JSONObject(it) }.getOrNull() }.reversed()
    }

    @Synchronized
    fun clearLog(c: Context) {
        File(c.filesDir, LOG_FILE).delete()
    }
}
