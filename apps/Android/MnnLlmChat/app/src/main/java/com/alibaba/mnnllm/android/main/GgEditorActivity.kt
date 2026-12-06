// GG code editor: open, edit, highlight, save, run in Termux, ask the coding brain.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.main

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.alibaba.mnnllm.android.chat.GgCmdRunner

/**
 * A small code editor, not VS Code. It opens and saves text files you pick, colours the code,
 * runs Python or JavaScript in Termux through the same runner, log and stop lock as the chat
 * commands, and can send the code to the coding brain (copy to the chat) or to your own cloud
 * provider through the data wall. Nothing is sent anywhere unless you tap a button for it.
 */
class GgEditorActivity : AppCompatActivity() {

    private val gold = Color.parseColor("#D4AF37")
    private val txt = Color.parseColor("#F2EBD3")
    private val dim = Color.parseColor("#CFC6A8")
    private lateinit var editor: EditText
    private lateinit var status: TextView
    private lateinit var output: TextView
    private lateinit var cmdBox: EditText
    private var uri: Uri? = null
    private var name = "untitled.py"
    private var dirty = false
    private val handler = Handler(Looper.getMainLooper())
    private val hl = Runnable { highlight() }

    private val openLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) load(u)
    }
    private val saveAsLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { u ->
        if (u != null) { uri = u; name = displayName(u) ?: name; writeTo(u) }
    }

    private fun lang(): String = when (name.substringAfterLast('.', "").lowercase()) {
        "py" -> "py"
        "js", "mjs", "ts" -> "js"
        "kt", "java", "c", "cpp", "h", "go", "rs" -> "kt"
        "sh", "bash" -> "sh"
        "json" -> "json"
        "html", "xml", "htm" -> "html"
        else -> "txt"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (14 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#05070A"))
        root.setPadding(pad, pad * 2, pad, pad)

        fun tv(s: String, size: Float, color: Int, bold: Boolean = false): TextView {
            val t = TextView(this); t.text = s; t.textSize = size; t.setTextColor(color)
            if (bold) t.setTypeface(null, Typeface.BOLD)
            root.addView(t); return t
        }
        fun row(): LinearLayout {
            val r = LinearLayout(this); r.orientation = LinearLayout.HORIZONTAL
            root.addView(r, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            return r
        }
        fun btn(r: LinearLayout, label: String, primary: Boolean, a: () -> Unit) {
            val b = Button(this); b.text = label; b.isAllCaps = false; b.textSize = 12f
            b.setTextColor(if (primary) Color.BLACK else gold)
            b.setBackgroundColor(if (primary) gold else Color.parseColor("#1C1A14"))
            b.setOnClickListener { a() }
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            lp.setMargins(2, 2, 2, 2); r.addView(b, lp)
        }

        tv("GG code editor", 22f, gold, true)
        status = tv("", 12f, dim)

        val r1 = row()
        btn(r1, "New", false) { newFile() }
        btn(r1, "Open", false) { openLauncher.launch(arrayOf("*/*")) }
        btn(r1, "Save", true) { save() }
        btn(r1, "Save as", false) { saveAsLauncher.launch(name) }

        editor = EditText(this)
        editor.setTextColor(txt)
        editor.setHintTextColor(dim)
        editor.hint = "Write or open code here"
        editor.typeface = Typeface.MONOSPACE
        editor.textSize = 13f
        editor.gravity = android.view.Gravity.TOP
        editor.minLines = 14
        editor.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        editor.setBackgroundColor(Color.parseColor("#0B0E12"))
        editor.setText("print(\"hello from GG\")\n")
        editor.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                dirty = true
                handler.removeCallbacks(hl)
                handler.postDelayed(hl, 350)
                updateStatus()
            }
        })
        root.addView(editor, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val r2 = row()
        btn(r2, "Run in Termux", true) { runCode() }
        btn(r2, "Copy for GG chat", false) { copyForChat() }
        btn(r2, "Ask cloud AI", false) { askCloud() }

        tv("Termux command (runs at once, same log and lock as the chat)", 12f, dim)
        cmdBox = EditText(this)
        cmdBox.setTextColor(txt); cmdBox.setHintTextColor(dim); cmdBox.hint = "python --version"
        cmdBox.typeface = Typeface.MONOSPACE; cmdBox.isSingleLine = true
        root.addView(cmdBox)
        val r3 = row()
        btn(r3, "Run command", false) { runCommand() }
        btn(r3, "Clear output", false) { output.text = "" }

        output = tv("", 12f, txt)
        output.typeface = Typeface.MONOSPACE
        output.setTextIsSelectable(true)
        tv("Not VS Code: no line numbers, no completion. Run supports Python and JavaScript (needs python or node installed in Termux). Files are the ones you pick with Open. Nothing is sent anywhere unless you tap a button.", 11f, dim)

        val sv = ScrollView(this); sv.addView(root); setContentView(sv)
        GgInsets.padTopBottom(sv)
        handler.post(hl)
        updateStatus()
    }

    private fun updateStatus() {
        val t = editor.text
        val lines = t.count { it == '\n' } + 1
        status.text = name + (if (dirty) " *" else "") + "  |  " + lang() + "  |  " + lines + " lines, " + t.length + " chars"
    }

    private fun displayName(u: Uri): String? = runCatching {
        contentResolver.query(u, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (c.moveToFirst() && i >= 0) c.getString(i) else null
        }
    }.getOrNull()

    private fun newFile() {
        uri = null; name = "untitled.py"
        editor.setText("")
        dirty = false; updateStatus()
    }

    private fun load(u: Uri) {
        try {
            val bytes = contentResolver.openInputStream(u)!!.use { it.readBytes() }
            if (bytes.size > 1_000_000) { Toast.makeText(this, "File is bigger than 1 MB, not opened.", Toast.LENGTH_LONG).show(); return }
            uri = u
            name = displayName(u) ?: "file.txt"
            editor.setText(String(bytes, Charsets.UTF_8))
            dirty = false
            updateStatus()
        } catch (e: Exception) {
            Toast.makeText(this, "Could not open: " + e.javaClass.simpleName, Toast.LENGTH_LONG).show()
        }
    }

    private fun save() {
        val u = uri
        if (u == null) saveAsLauncher.launch(name) else writeTo(u)
    }

    private fun writeTo(u: Uri) {
        try {
            contentResolver.openOutputStream(u, "wt")!!.use { it.write(editor.text.toString().toByteArray(Charsets.UTF_8)) }
            dirty = false
            updateStatus()
            Toast.makeText(this, "Saved " + name, Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Could not save: " + e.javaClass.simpleName + ". Try Save as.", Toast.LENGTH_LONG).show()
        }
    }

    private fun show(s: String) {
        output.text = s
    }

    private fun runCode() {
        val code = editor.text.toString()
        val (interp, flag) = when (lang()) {
            "py" -> "python" to "-c"
            "js" -> "node" to "-e"
            else -> { show("Run supports Python (.py) and JavaScript (.js). For anything else use the Termux command box."); return }
        }
        show("Running in Termux...")
        val q = when {
            !code.contains('\'') -> '\''
            !code.contains('"') -> '"'
            else -> { show("The code uses both ' and \" quotes, so it cannot go through the no-shell runner. Change one kind of quote, or run it from the Termux app."); return }
        }
        val cmd = interp + " " + flag + " " + q + code + q
        val err = GgCmdRunner.run(this, cmd, "editor") { r -> show(r) }
        if (err != null) show(err)
    }

    private fun runCommand() {
        val c = cmdBox.text.toString().trim()
        if (c.isEmpty()) return
        show("Running in Termux...")
        val err = GgCmdRunner.run(this, c, "editor") { r -> show("$ " + c + "\n" + r) }
        if (err != null) show(err)
    }

    private fun copyForChat() {
        val prompt = "Review this " + lang() + " code (" + name + "). Say what is wrong and give the fixed version:\n\n" + editor.text
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("gg-code", prompt))
        Toast.makeText(this, "Copied. Open the chat with the coding brain and paste.", Toast.LENGTH_LONG).show()
    }

    private fun askCloud() {
        val id = CloudProviders.selected(this)
        val p = CloudProviders.byId(id)
        val code = editor.text.toString().take(6000)
        show("Sending this code to " + p.label + " with your own key...")
        Thread {
            val r = CloudProviders.ask(this, id,
                "Review this " + lang() + " code. Say briefly what is wrong and give the fixed version.\n\n" + code,
                "You are a careful coding assistant. Be brief.")
            runOnUiThread { show(r) }
        }.start()
    }

    // ---- syntax colours ----

    private val Q = "\""
    private val STR = Regex(Q + "(?:\\\\.|[^" + Q + "\\\\\\n])*" + Q + "|'(?:\\\\.|[^'\\\\\\n])*'")
    private val NUM = Regex("\\b\\d+(?:\\.\\d+)?\\b")
    private val KW = mapOf(
        "py" to "def class import from return if elif else for while in not and or is None True False try except finally with as lambda pass break continue yield raise global async await del assert print",
        "js" to "const let var function return if else for while class new this import export from async await try catch finally throw switch case break continue typeof null true false undefined of in",
        "kt" to "fun val var class object interface if else when for while return import package null true false is in as try catch finally throw override private public protected data static void int long float double boolean String const final",
        "sh" to "if then else elif fi for do done while case esac function echo export cd ls grep sed awk cat rm cp mv mkdir chmod curl",
        "json" to "true false null"
    ).mapValues { Regex("\\b(?:" + it.value.split(" ").joinToString("|") + ")\\b") }

    private fun highlight() {
        val e = editor.text
        for (s in e.getSpans(0, e.length, ForegroundColorSpan::class.java)) e.removeSpan(s)
        if (e.length > 150000) return
        val s = e.toString()
        val l = lang()
        fun paint(r: Regex, color: Int) {
            for (m in r.findAll(s)) e.setSpan(ForegroundColorSpan(color), m.range.first, m.range.last + 1, Editable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (l == "html") {
            paint(Regex("</?[A-Za-z][^>]*>"), gold)
            paint(STR, Color.parseColor("#9CCC65"))
            paint(Regex("<!--[\\s\\S]*?-->"), Color.parseColor("#7A7A7A"))
            return
        }
        KW[l]?.let { paint(it, gold) }
        paint(NUM, Color.parseColor("#64B5F6"))
        paint(STR, Color.parseColor("#9CCC65"))
        when (l) {
            "py", "sh" -> paint(Regex("#[^\\n]*"), Color.parseColor("#7A7A7A"))
            "js", "kt" -> paint(Regex("//[^\\n]*"), Color.parseColor("#7A7A7A"))
        }
    }
}
