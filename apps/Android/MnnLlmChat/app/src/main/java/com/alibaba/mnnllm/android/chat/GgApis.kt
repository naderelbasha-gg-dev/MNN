// GG APIs: Nader's own API keys, stored on the phone only, called on his tap.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.chat

import android.content.Context
import com.alibaba.mnnllm.android.modelsettings.ModelConfig
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.File

/**
 * Saved APIs live in one JSON file on the phone (filesDir/gg_apis.json).
 * Keys never leave the device except in a request to their own API, and that
 * request starts only when Nader taps the run button. GG's prompt sees the API
 * names and base URLs only, never the keys.
 */
object GgApis {

    /** auth: "bearer" -> Authorization: Bearer KEY, "x-api-key" -> x-api-key: KEY, "none". */
    data class ApiEntry(
        var name: String,
        var baseUrl: String,
        var key: String,
        var auth: String
    )

    private const val FILE_NAME = "gg_apis.json"
    private val gson = Gson()

    private fun file(context: Context) = File(context.filesDir, FILE_NAME)

    @Synchronized
    fun all(context: Context): MutableList<ApiEntry> {
        return try {
            val f = file(context)
            if (!f.exists()) {
                mutableListOf()
            } else {
                val type = object : TypeToken<MutableList<ApiEntry>>() {}.type
                gson.fromJson<MutableList<ApiEntry>>(f.readText(), type) ?: mutableListOf()
            }
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    fun find(context: Context, name: String): ApiEntry? =
        all(context).firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }

    @Synchronized
    fun put(context: Context, entry: ApiEntry) {
        entry.name = entry.name.trim()
        if (entry.name.isEmpty()) return
        val l = all(context)
        val i = l.indexOfFirst { it.name.equals(entry.name, ignoreCase = true) }
        if (i >= 0) l[i] = entry else l.add(entry)
        write(context, l)
    }

    @Synchronized
    fun remove(context: Context, name: String) {
        val l = all(context)
        l.removeAll { it.name.equals(name.trim(), ignoreCase = true) }
        write(context, l)
    }

    private fun write(context: Context, l: List<ApiEntry>) {
        try {
            file(context).writeText(gson.toJson(l))
        } catch (e: Exception) {
            // ignored: best-effort, never blocks the chat
        }
    }

    /** Names and base URLs only for the prompt, so GG can plan calls. Never keys. */
    fun appendToPrompt(context: Context, config: ModelConfig) {
        val l = all(context)
        if (l.isEmpty()) return
        val sb = StringBuilder("\n\nواجهات API محفوظة عند نادر تقدر تستخدمها (المفاتيح عند التطبيق، مش عندك):\n")
        for (a in l) {
            sb.append("- ").append(a.name).append(": ").append(a.baseUrl).append('\n')
        }
        sb.append("لما تحتاج تنده واحدة منهم، حط في آخر الرد تاج زي ده على سطر لوحده: [[API:الاسم|GET|/المسار|]] أو مع body للPOST: [[API:الاسم|POST|/المسار|{\"k\":\"v\"}]]. المسار والbody من غير الحرفين | و ]. هيظهر لنادر زرار يشغّل الطلب بنفسه، والنتيجة هترجعلك في الشات. متقولش إنك نفذت الطلب قبل ما النتيجة ترجع.")
        config.systemPrompt = (config.systemPrompt ?: "") + sb.toString()
    }
}
