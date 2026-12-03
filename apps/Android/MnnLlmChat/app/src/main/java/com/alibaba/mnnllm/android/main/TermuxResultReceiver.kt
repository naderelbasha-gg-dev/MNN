package com.alibaba.mnnllm.android.main

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Receives the output of a command GG ran in Termux (background mode) and hands it to the open screen. */
class TermuxResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val b = intent.getBundleExtra("result")
        val out = b?.getString("stdout") ?: ""
        val err = b?.getString("stderr") ?: ""
        val code = if (b != null && b.containsKey("exitCode")) b.getInt("exitCode") else -999
        val errMsg = b?.getString("errmsg") ?: ""
        val text = StringBuilder()
        if (b == null) text.append("Termux returned no result. It may be older than 0.109.\n")
        if (errMsg.isNotBlank()) text.append("Termux error: ").append(errMsg.take(500)).append("\n")
        if (code != -999) text.append("exit code ").append(code).append("\n")
        if (out.isNotBlank()) text.append("\n").append(out.takeLast(6000))
        if (err.isNotBlank()) text.append("\n[errors]\n").append(err.takeLast(3000))
        last = text.toString()
        // Log a trimmed copy so the GG agent loop can bring fresh tool output
        // back into the chat for an explanation.
        try {
            RadarLog.add(context, "Termux output: " + last.takeLast(1500), "Termux", "", 0, emptyList(), "")
        } catch (_: Exception) {
        }
        listener?.invoke(last)
    }

    companion object {
        @Volatile var last: String = ""
        @Volatile var listener: ((String) -> Unit)? = null
    }
}
