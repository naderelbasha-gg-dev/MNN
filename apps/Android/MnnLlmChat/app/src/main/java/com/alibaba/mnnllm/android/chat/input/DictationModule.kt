// Push-to-talk dictation for text models: speech becomes text in the input box.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.chat.input

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.EditText
import android.widget.ImageView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.alibaba.mnnllm.android.chat.ChatActivity
import com.alibaba.mnnllm.android.utils.Permissions.REQUEST_RECORD_AUDIO_PERMISSION

/**
 * Lets Nader talk to GG in Egyptian Arabic with any text model: tap the mic, speak,
 * and the recognized words land in the input box for him to review and send.
 * Uses the phone's built-in speech service (ar-EG). Nothing is sent on its own.
 */
class DictationModule(private val activity: ChatActivity) {

    private val gold = Color.parseColor("#D4AF37")

    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var editText: EditText? = null
    private var micView: ImageView? = null
    var onFinal: (() -> Unit)? = null

    fun setup(editText: EditText, micView: ImageView) {
        this.editText = editText
        this.micView = micView
        micView.setOnClickListener { toggle() }
    }

    /** Start listening if not already (used by the conversation loop). */
    fun startNow() { if (!listening) toggle() }

    private fun toggle() {
        if (listening) {
            stop()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(activity)) {
            Toast.makeText(activity, "Voice typing is not available on this phone", Toast.LENGTH_SHORT).show()
            return
        }
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                activity,
                arrayOf(Manifest.permission.RECORD_AUDIO),
                REQUEST_RECORD_AUDIO_PERMISSION
            )
            return
        }
        start()
    }

    private fun start() {
        val r = SpeechRecognizer.createSpeechRecognizer(activity)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onError(error: Int) {
                finish()
                if (error == SpeechRecognizer.ERROR_NO_MATCH
                    || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                ) {
                    Toast.makeText(activity, "مسمعتش حاجة، جرب تاني", Toast.LENGTH_SHORT).show()
                }
            }
            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!matches.isNullOrEmpty()) {
                    appendText(matches[0])
                    onFinal?.invoke()
                }
                finish()
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-EG")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-EG")
            putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, "ar-EG")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            r.startListening(intent)
            listening = true
            micView?.setColorFilter(gold)
            Toast.makeText(activity, "اتكلم…", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            finish()
            Toast.makeText(activity, "Voice typing failed to start", Toast.LENGTH_SHORT).show()
        }
    }

    private fun appendText(text: String) {
        val et = editText ?: return
        val current = et.text.toString()
        et.setText(if (current.isEmpty()) text else "$current $text")
        et.setSelection(et.text.length)
    }

    private fun stop() {
        try {
            recognizer?.stopListening()
        } catch (e: Exception) {
            // ignored
        }
        finish()
    }

    fun finish() {
        listening = false
        micView?.clearColorFilter()
        try {
            recognizer?.destroy()
        } catch (e: Exception) {
            // ignored
        }
        recognizer = null
    }
}
