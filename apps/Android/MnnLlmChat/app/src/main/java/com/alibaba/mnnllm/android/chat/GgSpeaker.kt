// GG speaker: read replies aloud with the phone's own text-to-speech. Free and on-device.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.chat

import android.content.Context
import android.speech.tts.TextToSpeech
import android.widget.Toast
import java.util.Locale

/**
 * Uses Android's built-in TextToSpeech (free, on the phone). Starts on Nader's
 * tap only. Arabic (Egypt) voice when the phone has one, otherwise the default.
 */
object GgSpeaker {

    private var tts: TextToSpeech? = null
    @Volatile private var ready = false
    @Volatile private var pending: String? = null
    /** Called on the main thread when a reply has been read to the end (not when stopped). */
    @Volatile var onDone: (() -> Unit)? = null
    private fun attach(e: TextToSpeech?) {
        e?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onError(id: String?) {}
            override fun onDone(id: String?) {
                if (id == "gg-reply") android.os.Handler(android.os.Looper.getMainLooper()).post { this@GgSpeaker.onDone?.invoke() }
            }
        })
    }

    @Synchronized
    fun speak(context: Context, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val app = context.applicationContext
        val engine = tts
        if (engine == null) {
            pending = clean
            tts = TextToSpeech(app) { status ->
                ready = status == TextToSpeech.SUCCESS
                attach(tts)
                if (ready) {
                    val ar = Locale("ar", "EG")
                    val avail = tts?.isLanguageAvailable(ar) ?: TextToSpeech.LANG_MISSING_DATA
                    if (avail >= TextToSpeech.LANG_AVAILABLE) {
                        tts?.language = ar
                    }
                    pending?.let { tts?.speak(it.take(3500), TextToSpeech.QUEUE_FLUSH, null, "gg-reply"); pending = null }
                }
            }
            return
        }
        if (!ready) {
            Toast.makeText(app, "الصوت لسه بيجهز", Toast.LENGTH_SHORT).show()
            return
        }
        engine.stop()
        engine.speak(clean.take(3500), TextToSpeech.QUEUE_FLUSH, null, "gg-reply")
    }

    @Synchronized
    fun stop() {
        tts?.stop()
    }
}
