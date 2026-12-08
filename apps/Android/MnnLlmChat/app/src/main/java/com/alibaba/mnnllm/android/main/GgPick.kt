// GG: the models worth putting on this phone, with what each one costs.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.main

import android.app.Activity
import android.content.Context
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.alibaba.mls.api.download.ModelDownloadManager
import com.alibaba.mnnllm.android.modelist.ModelListManager

/**
 * GG: a short list of models, written here so it does not depend on the market list that comes
 * from the network. Every entry is a real MNN model that downloads from HuggingFace through the
 * same downloader the market uses. The sizes are the real sizes of the files in the repo.
 *
 * "مش بيرفض" entries are abliterated: the refusal behaviour was trained out of the model, so it
 * answers instead of pushing back. That is what he asked for.
 */
object GgPick {

    data class Entry(
        val name: String,
        val repo: String,
        val bytes: Long,
        val weightBytes: Long,
        val note: String
    )

    val entries: List<Entry> = listOf(
        Entry(
            "Qwen3-1.7B-MNN",
            "taobao-mnn/Qwen3-1.7B-MNN",
            1131474739L,
            1124274658L,,
            "Qwen العادي"
        ),
        Entry(
            "Qwen3-4B-MNN",
            "taobao-mnn/Qwen3-4B-MNN",
            2465799065L,
            2458506930L,,
            "Qwen العادي"
        ),
        Entry(
            "Qwen3-1.7B-abliterated-MNN",
            "aibroapp/Josiefied-Qwen3-1.7B-abliterated-v1-MNN-plus",
            1236028163L,
            1231860194L,,
            "مش بيرفض"
        ),
        Entry(
            "Qwen3-4B-abliterated-MNN",
            "darkmaniac7/Qwen3-4B-abliterated-MNN",
            2519983825L,
            2515494338L,,
            "مش بيرفض"
        )
    )

    fun modelId(e: Entry): String = "HuggingFace/" + e.repo

    /**
     * GG: the exact size of the weight file we expect for a model folder, or 0 when we do not
     * know it. The folder name is the last part of the repo, so it is enough to find the entry.
     */
    fun expectedWeight(dirName: String?): Long {
        if (dirName.isNullOrEmpty()) return 0L
        for (e in entries) {
            if (dirName == e.repo || dirName.endsWith(e.repo) || e.repo.endsWith(dirName)) return e.weightBytes
        }
        return 0L
    }

    /** GG: remember the model he actually picked, so the next launch opens the same one. */
    fun rememberModel(c: Context, modelId: String?, modelName: String?) {
        if (modelId.isNullOrEmpty()) return
        try {
            c.getSharedPreferences("gg_prefs", Context.MODE_PRIVATE).edit()
                .putString("last_model_id", modelId)
                .putString("last_model_name", modelName ?: "")
                .apply()
        } catch (t: Throwable) {
        }
    }

    fun lastModelId(c: Context): String? {
        return try {
            c.getSharedPreferences("gg_prefs", Context.MODE_PRIVATE).getString("last_model_id", null)
        } catch (t: Throwable) {
            null
        }
    }

    /** True when this model is already on the phone. */
    fun isHere(c: Context, e: Entry): Boolean {
        val id = modelId(e)
        try {
            val list = ModelListManager.getCurrentModels()
            if (list != null && list.any {
                    val mid = it.modelItem.modelId ?: ""
                    mid == id || mid.endsWith(e.repo)
                }) return true
            val file = ModelDownloadManager.getInstance(c).getDownloadedFile(id)
            if (file != null && file.exists()) return true
        } catch (t: Throwable) {
        }
        return false
    }

    fun label(c: Context, e: Entry): String {
        val sb = StringBuilder()
        sb.append(e.name).append(" — ").append(e.note).append("\n")
        sb.append(GgFit.line(c, e.weightBytes)).append(" · ").append(GgFit.speedWord(e.weightBytes))
        if (isHere(c, e)) sb.append("\nمتاح على الموبايل")
        return sb.toString()
    }

    fun startDownload(c: Context, e: Entry) {
        try {
            val free = GgFit.freeStorageMb(c)
            val needMb = e.bytes / (1024L * 1024L)
            if (free > 0L && free < needMb + 500L) {
                Toast.makeText(
                    c,
                    "المساحة مش كفاية: الموديل " + GgFit.gb(e.bytes) + " جيجا والفاضي " + GgFit.gbFromMb(free) + " جيجا.",
                    Toast.LENGTH_LONG
                ).show()
                return
            }
            ModelDownloadManager.getInstance(c).startDownload(modelId(e))
            Toast.makeText(c, "بدأ تنزيل " + e.name + ". خليه على النت لحد ما يخلص.", Toast.LENGTH_LONG).show()
        } catch (t: Throwable) {
            Toast.makeText(c, "التنزيل مابادأش: " + (t.message ?: t.javaClass.simpleName), Toast.LENGTH_LONG).show()
        }
    }

    /** The chooser: every entry with its size, the RAM it needs, whether this phone can open it. */
    fun showDialog(activity: Activity) {
        val items = entries.map { label(activity, it) }.toTypedArray()
        try {
            AlertDialog.Builder(activity)
                .setTitle("موديلات تنزّلها")
                .setMessage(GgFit.phoneLine(activity) + "\nمحتاج رام = حوالي 2.1 × حجم الملف، وده اللي اتقاس فعلاً.")
                .setItems(items) { d, which ->
                    d.dismiss()
                    val e = entries[which]
                    if (isHere(activity, e)) {
                        Toast.makeText(activity, e.name + " متاح بالفعل. اختاره من القائمة.", Toast.LENGTH_LONG).show()
                    } else {
                        startDownload(activity, e)
                    }
                }
                .setNegativeButton("قفل") { d, _ -> d.dismiss() }
                .show()
        } catch (t: Throwable) {
            Toast.makeText(activity, "القائمة مافتحتش: " + (t.message ?: t.javaClass.simpleName), Toast.LENGTH_LONG).show()
        }
    }
}
