// GG tasks: a small local list of things Nader has to do.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.chat

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.File

/**
 * GG's task list lives in one JSON file on the phone (filesDir/gg_tasks.json).
 * Nothing leaves the device. Tasks are added from the chat only when Nader taps
 * the save button under a reply, or by hand on the GG tasks screen.
 */
object GgTasks {

    data class Task(var text: String, var done: Boolean = false)

    private const val FILE_NAME = "gg_tasks.json"
    private val gson = Gson()

    private fun file(context: Context) = File(context.filesDir, FILE_NAME)

    @Synchronized
    fun all(context: Context): MutableList<Task> {
        return try {
            val f = file(context)
            if (!f.exists()) {
                mutableListOf()
            } else {
                val type = object : TypeToken<MutableList<Task>>() {}.type
                gson.fromJson<MutableList<Task>>(f.readText(), type) ?: mutableListOf()
            }
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    @Synchronized
    fun add(context: Context, text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        val l = all(context)
        l.add(Task(t))
        write(context, l)
    }

    @Synchronized
    fun setDone(context: Context, index: Int, done: Boolean) {
        val l = all(context)
        if (index < 0 || index >= l.size) return
        l[index].done = done
        write(context, l)
    }

    @Synchronized
    fun remove(context: Context, index: Int) {
        val l = all(context)
        if (index < 0 || index >= l.size) return
        l.removeAt(index)
        write(context, l)
    }

    private fun write(context: Context, l: List<Task>) {
        try {
            file(context).writeText(gson.toJson(l))
        } catch (e: Exception) {
            // ignored: tasks are best-effort, never block the chat
        }
    }
}
