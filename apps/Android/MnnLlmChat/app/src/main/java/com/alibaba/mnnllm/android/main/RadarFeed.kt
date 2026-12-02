package com.alibaba.mnnllm.android.main

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * The one shared Radar display layer. Any tool that wants something shown on the Radar posts typed results here:
 *   RadarFeed.replace(context, "wifi", listOf(RadarResult(label, kind, risk 0..100, detail)))
 * "replace" swaps that tool's earlier results, "add" appends. The Radar screen only reads and draws.
 * Display only: posting never runs anything. Stored on this phone only. Callers write their own RadarLog line.
 * Standard result = label (<=60 chars), kind (<=20), risk 0..100 (higher = nearer the centre), detail (<=300), source (tool name).
 */
object RadarFeed {
    private const val MAX = 300
    private fun prefs(c: Context) = c.getSharedPreferences("radar_feed", Context.MODE_PRIVATE)

    @Synchronized
    fun all(c: Context): List<RadarResult> {
        val a = runCatching { JSONArray(prefs(c).getString("items", "[]")) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            RadarResult(o.optString("label"), o.optString("kind"), o.optInt("risk", 50).coerceIn(0, 100), o.optString("detail"), o.optString("source"))
        }
    }

    private fun write(c: Context, list: List<RadarResult>) {
        val a = JSONArray()
        for (r in list.takeLast(MAX)) a.put(JSONObject().put("label", r.label.take(60)).put("kind", r.kind.take(20))
            .put("risk", r.risk.coerceIn(0, 100)).put("detail", r.detail.take(300)).put("source", r.source.take(20)))
        prefs(c).edit().putString("items", a.toString()).apply()
    }

    @Synchronized
    fun replace(c: Context, source: String, items: List<RadarResult>) {
        write(c, all(c).filter { it.source != source } + items.map { it.copy(source = source) })
    }

    @Synchronized
    fun add(c: Context, source: String, items: List<RadarResult>) {
        write(c, all(c) + items.map { it.copy(source = source) })
    }

    @Synchronized
    fun clear(c: Context) { write(c, emptyList()) }
}
