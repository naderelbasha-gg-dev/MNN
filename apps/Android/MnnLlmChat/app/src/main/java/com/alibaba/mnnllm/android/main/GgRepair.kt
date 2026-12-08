// GG: a model bundle is not always complete. Some HuggingFace bundles ship an llm_config.json
// that leaves out settings MNN needs, and then the model either refuses to open or answers with
// nothing, with no word about why. This checks the files that are really on the phone, fills in
// the one setting that is missing in the wild (the layer count, counted from the graph itself),
// and otherwise says in Arabic exactly which file is missing or short.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.main

import java.io.File

object GgRepair {

    /**
     * Make a model folder ready to open. Returns null when it looks usable, or one Arabic line
     * that names the problem, so the screen can show it instead of a bare "load failed".
     */
    fun prepare(dir: File?): String? {
        if (dir == null || !dir.exists() || !dir.isDirectory) {
            return "مجلد الموديل مش موجود على الموبايل. نزّل الموديل تاني من قائمة الموديلات."
        }
        val weight = File(dir, "llm.mnn.weight")
        if (weight.exists()) {
            val want = GgPick.expectedWeight(dir.name)
            if (want > 0L && weight.length() < want * 99L / 100L) {
                return "التنزيل ناقص: ملف الوزن " + GgFit.gb(weight.length()) + " جيجا والمفروض " +
                        GgFit.gb(want) + " جيجا. كمّل التنزيل أو نزّله تاني."
            }
        } else {
            val parts = dir.listFiles { f -> f.name.startsWith("llm.mnn.weight.") }
            if (parts == null || parts.isEmpty()) {
                return "ملف الوزن llm.mnn.weight مش موجود في الموديل. نزّله تاني."
            }
        }
        if (!File(dir, "llm.mnn").exists()) {
            return "ملف الرسم llm.mnn مش موجود في الموديل. نزّله تاني."
        }
        val graph = File(dir, "llm.mnn.json")
        if (!graph.exists() || graph.length() == 0L) {
            return "ملف llm.mnn.json مش موجود في الموديل. نزّله تاني."
        }
        val cfg = File(dir, "llm_config.json")
        if (!cfg.exists() || cfg.length() == 0L) {
            return "ملف llm_config.json مش موجود في الموديل. نزّله تاني."
        }
        if (!File(dir, "tokenizer.txt").exists() && !File(dir, "tokenizer.mtok").exists()) {
            return "ملف التوكنيزر مش موجود في الموديل. نزّله تاني."
        }
        return fixLayerNums(graph, cfg)
    }

    /**
     * MNN reads the layer count from llm_config.json and falls back to 32 when it is absent.
     * A 36-layer model then sets up its cache for 32 layers and does not work. The graph knows
     * the real number, so count it there and write it in, leaving everything else untouched.
     */
    private fun fixLayerNums(graph: File, cfg: File): String? {
        val text = try {
            cfg.readText()
        } catch (t: Throwable) {
            return "ملف llm_config.json مش مقروء. نزّل الموديل تاني."
        }
        if (text.contains("\"layer_nums\"")) return null
        val layers = countLayers(graph)
        if (layers <= 0) return null
        val body = text.trimEnd()
        if (!body.endsWith("}")) return null
        val patched = body.dropLast(1).trimEnd() + ",\n    \"layer_nums\": " + layers + "\n}\n"
        return try {
            val backup = File(cfg.parentFile, "llm_config.json.ggbak")
            if (!backup.exists()) cfg.copyTo(backup, overwrite = true)
            cfg.writeText(patched)
            null
        } catch (t: Throwable) {
            "مش قادر أصلّح إعداد الموديل: " + (t.message ?: t.javaClass.simpleName)
        }
    }

    /** How many transformer layers the graph really has, counted from its own tensor names. */
    fun countLayers(graph: File): Int {
        if (!graph.exists()) return 0
        var max = -1
        try {
            graph.bufferedReader().use { r ->
                var line = r.readLine()
                while (line != null) {
                    var i = line.indexOf("layers.")
                    while (i >= 0) {
                        var j = i + 7
                        var n = 0
                        var digits = 0
                        while (j < line.length && line[j].isDigit()) {
                            n = n * 10 + (line[j] - '0')
                            j++
                            digits++
                        }
                        if (digits > 0 && j < line.length && (line[j] == '/' || line[j] == '.')) {
                            if (n > max) max = n
                        }
                        i = line.indexOf("layers.", i + 7)
                    }
                    line = r.readLine()
                }
            }
        } catch (t: Throwable) {
            return 0
        }
        return max + 1
    }
}
