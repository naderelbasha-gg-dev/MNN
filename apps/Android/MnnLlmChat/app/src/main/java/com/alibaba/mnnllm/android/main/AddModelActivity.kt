package com.alibaba.mnnllm.android.main

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.io.FileOutputStream

/**
 * Add your own model. The user picks a folder that already holds an MNN model
 * (config.json plus the .mnn weights). The app copies it into its own storage and the
 * model then shows in the model list. Nothing is downloaded and nothing is sent anywhere.
 * The app does not check what the model is or what it will say.
 */
class AddModelActivity : AppCompatActivity() {

    private val gold = Color.parseColor("#D4AF37")
    private val text = Color.parseColor("#F2EBD3")
    private lateinit var status: TextView
    private lateinit var pick: Button

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) copyTree(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (20 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.BLACK)
        root.setPadding(pad, pad * 2, pad, pad)

        fun tv(s: String, size: Float, color: Int, bold: Boolean = false): TextView {
            val t = TextView(this)
            t.text = s; t.textSize = size; t.setTextColor(color)
            if (bold) t.setTypeface(null, Typeface.BOLD)
            t.setPadding(0, pad / 3, 0, pad / 3)
            root.addView(t)
            return t
        }
        tv("Add your own model", 24f, gold, true)
        tv("Pick a folder that holds an MNN model: config.json and the .mnn weight files. " +
            "The app copies it into its own storage (it needs free space about the size of the folder). " +
            "Only MNN format works. The app does not check the model's content.", 15f, text)
        pick = Button(this)
        pick.text = "Choose model folder"
        pick.isAllCaps = false
        pick.setTextColor(Color.BLACK)
        pick.setBackgroundColor(gold)
        pick.setOnClickListener { picker.launch(null) }
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.topMargin = pad
        root.addView(pick, lp)
        status = tv("", 14f, text)
        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)
        GgInsets.padTopBottom(scroll)
    }

    private fun copyTree(tree: Uri) {
        pick.isEnabled = false
        status.text = "Reading folder..."
        Thread {
            try {
                val rootDocId = DocumentsContract.getTreeDocumentId(tree)
                val name = (rootDocId.substringAfterLast('/').substringAfterLast(':')).ifBlank { "model" }
                    .replace(Regex("[^A-Za-z0-9._-]"), "_")
                val dest = File(File(filesDir, "own_models"), name)
                dest.mkdirs()
                var files = 0
                var bytes = 0L
                fun walk(docId: String, outDir: File) {
                    val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
                    contentResolver.query(children, arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)?.use { c ->
                        while (c.moveToNext()) {
                            val id = c.getString(0)
                            val n = c.getString(1).replace("/", "_")
                            val mime = c.getString(2)
                            if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                                val d = File(outDir, n); d.mkdirs(); walk(id, d)
                            } else {
                                val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                                contentResolver.openInputStream(uri)?.use { input ->
                                    FileOutputStream(File(outDir, n)).use { out ->
                                        val buf = ByteArray(1 shl 16)
                                        while (true) {
                                            val r = input.read(buf)
                                            if (r < 0) break
                                            out.write(buf, 0, r)
                                            bytes += r
                                        }
                                    }
                                }
                                files++
                                val f = files; val b = bytes
                                runOnUiThread { status.text = "Copying... $f files, %.2f GB".format(b / 1073741824.0) }
                            }
                        }
                    }
                }
                walk(rootDocId, dest)
                val ok = File(dest, "config.json").exists() && dest.walkTopDown().any { it.name.endsWith(".mnn") }
                runOnUiThread {
                    pick.isEnabled = true
                    if (ok) {
                        status.text = "Done: $name ($files files). It now shows in the model list. Open Chat and look under your models."
                    } else {
                        dest.deleteRecursively()
                        status.text = "That folder is not an MNN model (no config.json or no .mnn file). Nothing was kept."
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    pick.isEnabled = true
                    status.text = "Could not copy: ${e.message}"
                }
            }
        }.start()
    }
}
