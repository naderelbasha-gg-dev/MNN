// GG: keeps the engine's own speed numbers from the last reply, so the speed screen can show
// what the phone actually did instead of a guess.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.chat

object GgSpeed {

    /** Model that produced the last numbers, so the speed screen edits the right config. */
    @Volatile
    var modelId: String? = null

    @Volatile
    var lastAt: Long = 0L

    @Volatile
    var promptTokens: Long = 0L

    @Volatile
    var decodeTokens: Long = 0L

    @Volatile
    var prefillSeconds: Double = 0.0

    @Volatile
    var decodeSeconds: Double = 0.0

    @Volatile
    var prefillTokS: Double = 0.0

    @Volatile
    var decodeTokS: Double = 0.0

    /**
     * Take the metrics the native side returns from one reply. On the second turn of a chat the
     * prompt token count should drop to roughly the length of the new message: that is the prompt
     * cache working. If it stays near the size of the system prompt, the cache is not being used.
     */
    fun record(model: String?, metrics: HashMap<String, Any>) {
        if (metrics.containsKey("total_timeus")) return // image generation, not tokens
        this.modelId = model ?: this.modelId
        val prompt = (metrics["prompt_len"] as? Long) ?: 0L
        val decoded = (metrics["decode_len"] as? Long) ?: 0L
        var prefillUs = (metrics["prefill_time"] as? Long) ?: 0L
        prefillUs += (metrics["vision_time"] as? Long) ?: 0L
        prefillUs += (metrics["audio_time"] as? Long) ?: 0L
        val decodeUs = (metrics["decode_time"] as? Long) ?: 0L
        promptTokens = prompt
        decodeTokens = decoded
        prefillSeconds = prefillUs / 1000000.0
        decodeSeconds = decodeUs / 1000000.0
        prefillTokS = if (prefillUs > 0) prompt / (prefillUs / 1000000.0) else 0.0
        decodeTokS = if (decodeUs > 0) decoded / (decodeUs / 1000000.0) else 0.0
        lastAt = System.currentTimeMillis()
    }

    fun hasNumbers(): Boolean = lastAt > 0L
}
