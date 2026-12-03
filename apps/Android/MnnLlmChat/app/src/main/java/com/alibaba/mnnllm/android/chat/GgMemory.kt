// GG memory: a small local store of facts GG remembers about Nader.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.chat

import android.content.Context
import com.alibaba.mnnllm.android.modelsettings.ModelConfig
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.File

/**
 * GG's memory lives in one JSON file on the phone (filesDir/gg_memory.json).
 * Nothing leaves the device. Nader sees and edits every entry on the GG memory
 * screen; entries are added only when he taps the save button under a reply.
 */
object GgMemory {

    private const val FILE_NAME = "gg_memory.json"
    private val gson = Gson()

    private fun file(context: Context) = File(context.filesDir, FILE_NAME)

    @Synchronized
    fun all(context: Context): LinkedHashMap<String, String> {
        return try {
            val f = file(context)
            if (!f.exists()) {
                LinkedHashMap()
            } else {
                val type = object : TypeToken<LinkedHashMap<String, String>>() {}.type
                gson.fromJson<LinkedHashMap<String, String>>(f.readText(), type) ?: LinkedHashMap()
            }
        } catch (e: Exception) {
            LinkedHashMap()
        }
    }

    @Synchronized
    fun put(context: Context, key: String, value: String) {
        val k = key.trim()
        if (k.isEmpty()) return
        val m = all(context)
        m[k] = value.trim()
        write(context, m)
    }

    @Synchronized
    fun remove(context: Context, key: String) {
        val m = all(context)
        m.remove(key)
        write(context, m)
    }

    private fun write(context: Context, m: Map<String, String>) {
        try {
            file(context).writeText(gson.toJson(m))
        } catch (e: Exception) {
            // ignored: memory is best-effort, never blocks the chat
        }
    }

    /** The remembered facts as a prompt block, empty when there is nothing saved. */
    fun promptBlock(context: Context): String {
        val m = all(context)
        if (m.isEmpty()) return ""
        val sb = StringBuilder("\n\nحاجات فاكرها عن نادر من ذاكرتك:\n")
        for ((k, v) in m) {
            sb.append("- ").append(k).append(": ").append(v).append('\n')
        }
        return sb.toString()
    }

    /** Append the remembered facts to the session prompt. */
    fun appendToPrompt(context: Context, config: ModelConfig) {
        val block = promptBlock(context)
        if (block.isNotEmpty()) {
            config.systemPrompt = (config.systemPrompt ?: "") + block
        }
    }
}
