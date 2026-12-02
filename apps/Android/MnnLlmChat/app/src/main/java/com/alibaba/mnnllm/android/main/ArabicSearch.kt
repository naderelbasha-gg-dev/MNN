package com.alibaba.mnnllm.android.main

import kotlin.math.ln

/** Arabic-aware text normalization and a small BM25 ranker. Runs fully on the phone. */
object ArabicSearch {
    fun normalize(s: String): String {
        val sb = StringBuilder()
        for (ch in s.lowercase()) {
            val c = when {
                ch in '\u064B'..'\u065F' || ch == '\u0670' || ch == '\u0640' -> null
                ch == 'أ' || ch == 'إ' || ch == 'آ' || ch == 'ٱ' -> 'ا'
                ch == 'ى' -> 'ي'
                ch == 'ة' -> 'ه'
                ch in '\u0660'..'\u0669' -> ('0' + (ch - '\u0660'))
                ch in '\u06F0'..'\u06F9' -> ('0' + (ch - '\u06F0'))
                else -> ch
            }
            if (c != null) sb.append(c)
        }
        return sb.toString()
    }

    fun tokens(s: String): List<String> =
        normalize(s).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 }.map { stem(it) }

    /** Very light stemming: drop a leading definite article or common one-letter prefix on long words. */
    private fun stem(w: String): String {
        var x = w
        for (p in listOf("وال", "بال", "كال", "فال", "لل", "ال")) {
            if (x.startsWith(p) && x.length - p.length >= 3) { x = x.substring(p.length); break }
        }
        return x
    }

    data class Hit(val index: Int, val score: Double)

    fun rank(docs: List<String>, query: String, top: Int = 5): List<Hit> {
        val q = tokens(query).distinct()
        if (q.isEmpty() || docs.isEmpty()) return emptyList()
        val toks = docs.map { tokens(it) }
        val avg = toks.map { it.size }.average().coerceAtLeast(1.0)
        val n = docs.size
        val k1 = 1.5; val b = 0.75
        val hits = ArrayList<Hit>()
        for ((i, t) in toks.withIndex()) {
            var score = 0.0
            val tf = t.groupingBy { it }.eachCount()
            for (term in q) {
                val f = tf[term] ?: continue
                val df = toks.count { term in it }
                val idf = ln(1 + (n - df + 0.5) / (df + 0.5))
                score += idf * (f * (k1 + 1)) / (f + k1 * (1 - b + b * t.size / avg))
            }
            if (score > 0) hits.add(Hit(i, score))
        }
        return hits.sortedByDescending { it.score }.take(top)
    }
}
