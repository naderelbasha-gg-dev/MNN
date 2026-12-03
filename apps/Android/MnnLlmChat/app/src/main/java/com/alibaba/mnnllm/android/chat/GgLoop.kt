// GG agent loop: bring fresh tool results from the Radar log back into the chat.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.chat

import android.content.Context
import com.alibaba.mnnllm.android.main.RadarLog

/**
 * Tools Nader opens from a GG button already write their results to the Radar log.
 * When he comes back to the chat, GG reads the entries it has not seen yet and
 * explains them. Read-only on the log; the "seen" marker lives in app-private prefs.
 */
object GgLoop {

    private const val PREFS = "gg_loop"
    private const val KEY_LAST_SEEN = "last_seen"

    /**
     * Summarize Radar entries newer than the last one GG saw, newest marked seen.
     * Returns null when there is nothing new. Times are "yyyy-MM-dd HH:mm:ss",
     * so plain string comparison sorts them correctly.
     */
    fun consumeFreshToolResults(context: Context, max: Int = 3): String? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val lastSeen = prefs.getString(KEY_LAST_SEEN, "") ?: ""
        val fresh = RadarLog.read(context).filter { it.optString("time") > lastSeen }
        if (fresh.isEmpty()) return null
        val newest = fresh.first().optString("time")
        val sb = StringBuilder()
        for (e in fresh.take(max).asReversed()) {
            sb.append("- ").append(e.optString("time")).append(": ")
                .append(e.optString("how"))
            val titles = e.optString("titles")
            if (titles.isNotEmpty()) {
                sb.append(" - ").append(titles)
            }
            sb.append('\n')
        }
        prefs.edit().putString(KEY_LAST_SEEN, newest).apply()
        return sb.toString().trim()
    }
}
