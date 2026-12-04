package com.alibaba.mnnllm.android.chat

import android.content.Context

/** Hands-free voice: a message that came from the mic gets its reply read aloud with the phone's own TTS. On by default. */
object GgVoice {
    @Volatile var voiceTurn = false
    private fun p(c: Context) = c.getSharedPreferences("gg_voice", Context.MODE_PRIVATE)
    fun handsfree(c: Context): Boolean = p(c).getBoolean("handsfree", true)
    fun setHandsfree(c: Context, v: Boolean) { p(c).edit().putBoolean("handsfree", v).apply() }
    /** Read every reply aloud, typed or spoken. Off by default. */
    fun speakAll(c: Context): Boolean = p(c).getBoolean("speak_all", false)
    fun setSpeakAll(c: Context, v: Boolean) { p(c).edit().putBoolean("speak_all", v).apply() }
    /** After a spoken reply ends, start listening again (a back-and-forth conversation). Off by default. */
    fun loop(c: Context): Boolean = p(c).getBoolean("loop", false)
    fun setLoop(c: Context, v: Boolean) { p(c).edit().putBoolean("loop", v).apply() }

    fun maybeSpeak(c: Context, text: String?) {
        if (!voiceTurn && !speakAll(c)) return
        voiceTurn = false
        if (text.isNullOrBlank()) return
        if (!handsfree(c) && !speakAll(c)) return
        val plain = GgActions.stripTags(text)
            .replace(Regex("[*#`_>]+"), " ")
        if (plain.isNotBlank()) GgSpeaker.speak(c, plain)
    }
}
