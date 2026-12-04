package com.alibaba.mnnllm.android.chat

import android.content.Context

/** Hands-free voice: a message that came from the mic gets its reply read aloud with the phone's own TTS. On by default. */
object GgVoice {
    @Volatile var voiceTurn = false
    private fun p(c: Context) = c.getSharedPreferences("gg_voice", Context.MODE_PRIVATE)
    fun handsfree(c: Context): Boolean = p(c).getBoolean("handsfree", true)
    fun setHandsfree(c: Context, v: Boolean) { p(c).edit().putBoolean("handsfree", v).apply() }

    fun maybeSpeak(c: Context, text: String?) {
        if (!voiceTurn) return
        voiceTurn = false
        if (!handsfree(c) || text.isNullOrBlank()) return
        val plain = GgActions.stripTags(text)
            .replace(Regex("[*#`_>]+"), " ")
        if (plain.isNotBlank()) GgSpeaker.speak(c, plain)
    }
}
