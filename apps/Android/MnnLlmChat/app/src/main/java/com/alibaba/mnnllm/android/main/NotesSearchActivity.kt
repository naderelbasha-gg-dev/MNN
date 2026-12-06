package com.alibaba.mnnllm.android.main

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray

/**
 * Own notes search. Notes are typed or pasted by him and stay on this phone.
 * Search = Arabic normalization + BM25 (no embedder yet). "Ask with notes" sends only the top notes
 * to the LOCAL model (nothing leaves the phone). Not a client database: client memory belongs in CPT.
 */
class NotesSearchActivity : AppCompatActivity() {
    private val gold = Color.parseColor("#D4AF37")
    private val txt = Color.parseColor("#F2EBD3")
    private val dim = Color.parseColor("#CFC6A8")
    private val panel = Color.parseColor("#1C1A14")
    private lateinit var status: TextView
    private lateinit var results: LinearLayout
    private lateinit var spinner: Spinner
    private var modelIds: List<String> = emptyList()
    private var notes = ArrayList<String>()
    @Volatile private var busy = false

    private fun load() {
        notes = ArrayList()
        val a = JSONArray(getSharedPreferences("gg_notes", Context.MODE_PRIVATE).getString("notes", "[]"))
        for (i in 0 until a.length()) notes.add(a.getString(i))
    }
    private fun save() {
        getSharedPreferences("gg_notes", Context.MODE_PRIVATE).edit().putString("notes", JSONArray(notes).toString()).apply()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        load()
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.BLACK)
        root.setPadding(pad, pad * 2, pad, pad)
        fun tv(s: String, size: Float, color: Int, bold: Boolean = false): TextView {
            val t = TextView(this); t.text = s; t.textSize = size; t.setTextColor(color)
            if (bold) t.setTypeface(null, Typeface.BOLD)
            t.setPadding(0, pad / 4, 0, pad / 4)
            t.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            root.addView(t); return t
        }
        fun edit(hint: String, lines: Int): EditText {
            val e = EditText(this); e.hint = hint; e.setHintTextColor(Color.parseColor("#8A7A3E")); e.setTextColor(txt)
            e.setBackgroundColor(panel); e.minLines = lines; e.setPadding(pad, pad, pad, pad)
            e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            e.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            root.addView(e); return e
        }
        fun button(s: String, primary: Boolean, f: () -> Unit): Button {
            val b = Button(this); b.text = s; b.isAllCaps = false
            b.setTextColor(if (primary) Color.BLACK else gold); b.setBackgroundColor(if (primary) gold else panel)
            b.setOnClickListener { f() }; root.addView(b); return b
        }
        tv("Notes search", 24f, gold, true)
        tv("Your own notes, kept on this phone only. Search ignores Arabic diacritics and spelling variants (أ إ آ، ى ي، ة ه) and ranks with BM25. Works for Egyptian and standard Arabic and English. No semantic (embedding) search yet.", 13f, dim)
        val noteIn = edit("Paste or type a note", 3)
        status = tv("", 13f, gold)
        button("Save note", true) {
            val t = noteIn.text.toString().trim()
            if (t.isNotEmpty()) { notes.add(t); save(); noteIn.setText(""); status.text = "Saved. " + notes.size + " notes." }
        }
        val q = edit("Search or ask", 2)
        button("Search", true) { search(q.text.toString()) }
        spinner = Spinner(this); root.addView(spinner)
        val ms = LocalLlm.models(); modelIds = ms.map { it.first }
        if (ms.isNotEmpty()) spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, ms.map { it.second })
        button("Ask local model with the top notes", false) { ask(q.text.toString()) }
        results = LinearLayout(this); results.orientation = LinearLayout.VERTICAL; root.addView(results)
        status.text = notes.size.toString() + " notes saved."
        val sv = ScrollView(this); sv.setBackgroundColor(Color.BLACK); sv.addView(root); setContentView(sv)
        GgInsets.padTopBottom(sv)
    }

    private fun card(text: String, mono: Boolean = false, onDelete: (() -> Unit)? = null) {
        val c = LinearLayout(this); c.orientation = LinearLayout.VERTICAL; c.setBackgroundColor(panel)
        val p = (12 * resources.displayMetrics.density).toInt(); c.setPadding(p, p, p, p)
        val t = TextView(this); t.text = text; t.setTextColor(txt); t.textSize = 14f; t.setTextIsSelectable(true)
        t.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        c.addView(t)
        if (onDelete != null) {
            val b = Button(this); b.text = "Delete this note"; b.isAllCaps = false; b.setTextColor(gold); b.setBackgroundColor(Color.BLACK)
            b.setOnClickListener { onDelete() }; c.addView(b)
        }
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.topMargin = p; results.addView(c, lp)
    }

    private fun search(query: String) {
        results.removeAllViews()
        val hits = ArabicSearch.rank(notes, query, 5)
        if (hits.isEmpty()) { status.text = "No matching note."; return }
        status.text = hits.size.toString() + " match(es)."
        for (h in hits) card(notes[h.index], onDelete = {
            notes.removeAt(h.index); save(); search(query)
        })
    }

    private fun ask(query: String) {
        if (busy || query.isBlank() || modelIds.isEmpty()) return
        val hits = ArabicSearch.rank(notes, query, 3)
        if (hits.isEmpty()) { status.text = "No matching note to use."; return }
        val ctx = hits.joinToString("\n---\n") { notes[it.index].take(1200) }
        val prompt = "/no_think\nAnswer in the same language as the question, briefly, using only the notes below. If the notes do not answer it, say so.\n\nNotes:\n" +
            ctx + "\n\nQuestion: " + query
        val id = modelIds[spinner.selectedItemPosition]
        busy = true; results.removeAllViews()
        status.text = "Loading the local model... the first time can take a while."
        Thread {
            val r = LocalLlm.run(id, prompt) { s -> runOnUiThread { results.removeAllViews(); card(s) } }
            runOnUiThread {
                busy = false
                status.text = r.second ?: "Answer from the local model using " + hits.size + " note(s). Check it against the notes."
                if (r.second == null) { results.removeAllViews(); card(r.first); for (h in hits) card("Source note:\n" + notes[h.index]) }
            }
        }.start()
    }
}
