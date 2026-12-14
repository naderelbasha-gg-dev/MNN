// Created by ruoyi.sjd on 2024/12/25.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.chat

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import com.alibaba.mls.api.ApplicationProvider
import com.alibaba.mnnllm.android.llm.ChatSession
import com.alibaba.mnnllm.android.R
import com.alibaba.mnnllm.android.BuildConfig
import com.alibaba.mnnllm.android.audio.AudioChunksPlayer
import com.alibaba.mnnllm.android.benchmark.BenchmarkModule
import com.alibaba.mnnllm.android.modelist.ModelListManager
import com.alibaba.mnnllm.android.utils.WavFileWriter
import com.alibaba.mnnllm.android.utils.FileUtils
import com.alibaba.mnnllm.android.chat.chatlist.ChatListComponent
import com.alibaba.mnnllm.android.chat.chatlist.ChatViewHolders
import com.alibaba.mnnllm.android.chat.input.ChatInputComponent
import com.alibaba.mnnllm.android.cloud.GgCloud
import com.alibaba.mnnllm.android.chat.model.ChatDataItem
import com.alibaba.mnnllm.android.databinding.ActivityChatBinding
import com.alibaba.mnnllm.android.llm.AudioDataListener
import com.alibaba.mnnllm.android.llm.LlmSession
import com.alibaba.mnnllm.android.mainsettings.MainSettings.isApiServiceEnabled
import com.alibaba.mnnllm.android.modelsettings.SettingsBottomSheetFragment
import com.alibaba.mnnllm.android.modelsettings.DiffusionSettingsBottomSheetFragment
import com.alibaba.mnnllm.api.openai.ui.ApiSettingsBottomSheetFragment
import com.alibaba.mnnllm.api.openai.ui.ApiConsoleBottomSheetFragment
import com.alibaba.mnnllm.android.utils.AudioPlayService
import com.alibaba.mnnllm.android.model.ModelTypeUtils
import com.alibaba.mnnllm.android.model.ModelUtils
import com.alibaba.mnnllm.android.utils.PreferenceUtils
import com.alibaba.mnnllm.api.openai.manager.ApiServiceManager
import com.alibaba.mnnllm.android.chat.voice.VoiceChatFragment
import com.alibaba.mnnllm.android.chat.voice.VoiceModelsChecker
import com.alibaba.mnnllm.android.chat.voice.VoiceModelMarketBottomSheet
import com.alibaba.mnnllm.android.modelist.ModelItemWrapper
import com.alibaba.mnnllm.android.utils.CrashReportContext
import com.alibaba.mnnllm.android.utils.ConfigInfoDialog
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * @description:
 * lifecycle:
 * setupView
 * setupSession
 * sessionLoaded
 */
class ChatActivity : AppCompatActivity() {
    var isGenerating: Boolean
        get() = _isGenerating.value
        set(value) {
            _isGenerating.value = value
        }
    var dateFormat: DateFormat? = null
    var sessionId: String? = null
        private set
    var isLoading = false
    var isAudioModel = false
    var isDiffusion = false
    var chatSession: ChatSession? = null

    private val _isGenerating = MutableStateFlow(false)
    private var autoCloud = 0
    private var layoutModelLoading: View? = null
    var modelName: String = ""
    var modelId: String? = null
    private var currentUserMessage: ChatDataItem? = null
    private var sessionName: String? = null
    private var useDiffusionWaitHint: Boolean = false
    private var hasMeaningfulDiffusionProgress: Boolean = false
    private var showDiffusionPercentWhenZero: Boolean = false

    // GG: redraw the answer bubble at most every 200 ms instead of once per token, so the main
    // thread is not re-rendering markdown while the model generates. The item itself always holds
    // the full text, so stopping or finishing still shows the whole answer.
    // GG: repaint more often while the local model is still writing. Same total time, but the
    // words show up as they arrive, which is what makes a slow model feel slow.
    private val ggRenderIntervalMs = 80L
    private var ggLastRenderAt = 0L

    // GG: a turn that stops producing tokens must never lock the screen. If nothing arrives for
    // this long the turn is stopped and the bubble says so, instead of a spinner that never ends
    // and a send button that can only stop a generation which is not coming back.
    private val ggStallMs = 150000L
    private val ggWatchdog = android.os.Handler(android.os.Looper.getMainLooper())
    private var ggLastProgressAt = 0L
    private val ggWatchdogTask = object : Runnable {
        override fun run() {
            if (!isGenerating) return
            val idle = android.os.SystemClock.uptimeMillis() - ggLastProgressAt
            if (idle >= ggStallMs) ggForceStopStalled() else ggWatchdog.postDelayed(this, 5000L)
        }
    }
    private lateinit var binding: ActivityChatBinding
    private var audioPlayer: AudioChunksPlayer? = null
    private lateinit var chatPresenter: ChatPresenter
    private var chatInputModule: ChatInputComponent? = null
    lateinit var chatListComponent: ChatListComponent

    // Real-time audio playback settings
    private var isRealTimePlayback = true
    private var wavFileWriter: WavFileWriter? = null
    private var bufferedAudioFilePath: String? = null

    private var benchmarkModule: BenchmarkModule = BenchmarkModule(activity = this)
    private lateinit var voiceModelsChecker: VoiceModelsChecker
    private var isMockStreamSession: Boolean = false
    private val mockStreamHandler = Handler(Looper.getMainLooper())
    private var mockStreamRunnable: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityChatBinding.inflate(layoutInflater)
        setContentView(binding.root)
        val toolbar = binding.toolbar
        setSupportActionBar(toolbar)

        this.modelName = intent.getStringExtra("modelName")?:""
        this.modelId = intent.getStringExtra("modelId")
        if (this.modelName.isEmpty() || this.modelId.isNullOrEmpty()) {
            finish()
            return
        }
        CrashReportContext.setCurrentModel(this.modelId, intent.getStringExtra("chatSessionId"))
        dateFormat = SimpleDateFormat("hh:mm aa", Locale.getDefault())
        layoutModelLoading = findViewById(R.id.layout_model_loading)
        updateActionBar()
        binding.modelSwitcher.setOnClickListener {
            if (!isDiffusion) {
                showModelSelectionDialog()
            }
        }
        setupView(this.modelId!!, this.modelName)
        if (shouldStartMockStream()) {
            isMockStreamSession = true
            chatListComponent.setup(modelName, emptyList())
            startMockStream()
            return
        }
        this.setupSession()
        initializeVoiceModelsChecker()
    }

    private fun setupView(modelId:String, modelName: String) {
        this.modelId = modelId
        this.modelName = modelName
        isDiffusion = ModelTypeUtils.isDiffusionModel(modelName)
        isAudioModel = ModelTypeUtils.isAudioModel(modelId)
        binding.modelSwitcher.text = modelName
        
        // Hide model switcher click functionality for diffusion models
        val dropdownArrow = binding.modelSwitcher.findViewById<View>(R.id.iv_dropdown_arrow)
        if (isDiffusion) {
            binding.modelSwitcher.isClickable = false
            binding.modelSwitcher.isFocusable = false
            binding.modelSwitcher.background = null
            dropdownArrow?.visibility = View.GONE
        } else {
            binding.modelSwitcher.isClickable = true
            binding.modelSwitcher.isFocusable = true
//            binding.modelSwitcher.setBackgroundResource(R.drawable.bg_rounded_dropdown)
            dropdownArrow?.visibility = View.VISIBLE
        }
        
        chatPresenter = ChatPresenter(this, modelName, modelId)
        setChatPresenter(chatPresenter)
        chatInputModule = ChatInputComponent(this, binding, modelId, modelName)
        setupChatListComponent()
        setupInputModule()
        binding.modelSwitcher.text = modelName
    }

    private fun onSessionCreated() {
        val history = chatSession!!.getHistory()
        Log.d(TAG, "onSessionCreated: setting up UI with ${history?.size ?: 0} history items, isDiffusion=$isDiffusion")
        chatListComponent.setup(modelName, history)
    }

    private fun setupChatListComponent() {
        chatListComponent = ChatListComponent(this, this.dateFormat!!, binding)
    }

    private fun updateActionBar() {
        if (supportActionBar != null) {
            supportActionBar!!.setDisplayHomeAsUpEnabled(true)
            supportActionBar!!.setDisplayShowTitleEnabled(false)
        }
    }

    private fun setupInputModule() {
        this.chatInputModule!!.apply {
            setOnThinkingModeChanged {isThinking ->
                Log.d(TAG, "isThinking: $isThinking")
                (chatSession as LlmSession).updateThinking(isThinking)
            }
            setOnAudioOutputModeChanged {
                chatPresenter.setEnableAudioOutput(it)
            }
            setOnSendMessage{
                autoCloud = 0
                val typedCmd = GgCmdRunner.parseTyped(it.text)
                val typedTool = GgTools.parseTyped(it.text)
                if (typedTool != null) {
                    // His own typed tool command runs at once.
                    runGgTool(typedTool.tool, typedTool.arg, "typed")
                } else if (typedCmd == null && com.alibaba.mnnllm.android.main.GgServer.shouldUse(this@ChatActivity, it.text)) {
                    sendViaServer(it)
                } else if (typedCmd == null && cloudModeOn()) {
                    sendViaCloud(it)
                } else if (typedCmd != null) {
                    // His own typed command is his authorization: run it now.
                    runGgCommand(typedCmd, "typed")
                } else {
                    lifecycleScope.launch {
                        this@ChatActivity.handleSendMessage(it)
                    }
                }
            }
            setOnStopGenerating{
                GgSpeaker.stop()
                GgTools.cancelAll()
                GgCloud.requestStop()
                chatPresenter.stopGenerate()
            }
        }
    }

    private fun setupSession() {
        chatSession = chatPresenter.createSession()
        sessionId = chatSession!!.sessionId
        CrashReportContext.setCurrentModel(modelId, sessionId)
        onSessionCreated()
        Log.d(TAG, "current SessionId: $sessionId")
        chatPresenter.load()
    }

    private fun shouldStartMockStream(): Boolean {
        if (!BuildConfig.DEBUG) {
            return false
        }
        return intent.getBooleanExtra(EXTRA_MOCK_STREAM_ENABLE, false)
    }

    private fun startMockStream() {
        val textLength = intent.getIntExtra(
            EXTRA_MOCK_STREAM_TEXT_LENGTH,
            DEFAULT_MOCK_STREAM_TEXT_LENGTH
        ).coerceAtLeast(1)
        val intervalMs = intent.getLongExtra(
            EXTRA_MOCK_STREAM_INTERVAL_MS,
            DEFAULT_MOCK_STREAM_INTERVAL_MS
        ).coerceAtLeast(1L)
        val lineWidth = intent.getIntExtra(
            EXTRA_MOCK_STREAM_LINE_WIDTH,
            DEFAULT_MOCK_STREAM_LINE_WIDTH
        ).coerceAtLeast(1)
        val detachAtChars = intent.getIntExtra(
            EXTRA_MOCK_STREAM_DETACH_AT_CHARS,
            DEFAULT_MOCK_STREAM_DETACH_AT_CHARS
        )
        val pauseOnDetach = intent.getBooleanExtra(
            EXTRA_MOCK_STREAM_PAUSE_ON_DETACH,
            false
        )
        val mockText = resolveMockStreamText(textLength, lineWidth)
        val userData = createUserMessage("mock long stream")
        onGenerateStart(userData)
        val processor = GenerateResultProcessor()
        processor.generateBegin()
        mockStreamRunnable?.let(mockStreamHandler::removeCallbacks)

        var nextIndex = 0
        var didDetachFromBottom = false
        var mockStreamPaused = false
        chatListComponent.setOnResumeAutoScrollListener {
            mockStreamPaused = false
        }
        val streamRunnable = object : Runnable {
            override fun run() {
                if (isDestroyed) {
                    return
                }
                if (mockStreamPaused) {
                    mockStreamHandler.postDelayed(this, intervalMs)
                    return
                }
                if (nextIndex >= mockText.length) {
                    val bench = HashMap<String, Any>().apply {
                        put("response", processor.getRawResult())
                        put("prompt_len", 1L)
                        put("decode_len", mockText.length.toLong())
                        put("prefill_time", 1L)
                        put("decode_time", mockText.length.toLong() * intervalMs * 1000L)
                    }
                    onGenerateFinished(bench)
                    mockStreamRunnable = null
                    return
                }
                val chunk = mockText[nextIndex].toString()
                nextIndex += 1
                processor.process(chunk)
                onLlmGenerateProgress(chunk, processor)
                if (!didDetachFromBottom && detachAtChars > 0 && nextIndex >= detachAtChars) {
                    didDetachFromBottom = true
                    if (pauseOnDetach) {
                        mockStreamPaused = true
                    }
                    chatListComponent.detachFromBottomForTest()
                }
                mockStreamHandler.postDelayed(this, intervalMs)
            }
        }
        mockStreamRunnable = streamRunnable
        mockStreamHandler.post(streamRunnable)
    }

    private fun resolveMockStreamText(textLength: Int, lineWidth: Int): String {
        val inlineContent = intent.getStringExtra(EXTRA_MOCK_STREAM_CONTENT)
        if (!inlineContent.isNullOrEmpty()) {
            return inlineContent
        }

        val contentFile = intent.getStringExtra(EXTRA_MOCK_STREAM_CONTENT_FILE)
        if (!contentFile.isNullOrEmpty()) {
            return try {
                File(contentFile).readText()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to read mock stream content file: $contentFile", e)
                buildMockStreamText(textLength, lineWidth)
            }
        }

        return buildMockStreamText(textLength, lineWidth)
    }

    private fun buildMockStreamText(length: Int, lineWidth: Int): String {
        val base = "mockstreamoutput"
        val builder = StringBuilder(length + 64)
        var sourceIndex = 0
        var currentLineWidth = 0
        while (builder.length < length) {
            if (currentLineWidth >= lineWidth) {
                builder.append("\n\n")
                currentLineWidth = 0
                if (builder.length >= length) {
                    break
                }
            }
            val nextChar = base[sourceIndex]
            builder.append(nextChar)
            sourceIndex = (sourceIndex + 1) % base.length
            currentLineWidth = if (nextChar == '\n') 0 else currentLineWidth + 1
        }
        if (builder.length > length) {
            builder.setLength(length)
        }
        return builder.toString()
    }

    private fun setupOmni() {
        audioPlayer = AudioChunksPlayer()
        audioPlayer!!.sampleRate = 24000  // Use same sample rate as original AudioPlayer
        audioPlayer!!.start()
        
        (chatSession as LlmSession).setAudioDataListener(object : AudioDataListener {
            override fun onAudioData(data: FloatArray, isEnd: Boolean): Boolean {
                this@ChatActivity.lifecycleScope.launch {
                    if (isRealTimePlayback) {
                        // Real-time playback mode: play immediately but also save for replay
                        audioPlayer?.playChunk(data)
                        
                        // Also save audio data for potential replay
                        saveAudioDataForReplay(data, isEnd)
                        
                        if (isEnd) {
                            audioPlayer?.endChunk()
                        }
                    } else {
                        // Buffered playback mode: collect all chunks first
                        handleBufferedAudioData(data, isEnd)
                    }
                }
                return chatPresenter.stopGenerating
            }
        })
    }

    private suspend fun handleBufferedAudioData(data: FloatArray, isEnd: Boolean) {
        // Initialize WAV writer if this is the first chunk
        if (wavFileWriter == null) {
            bufferedAudioFilePath = FileUtils.generateDestAudioFilePath(this, sessionId!!)
            wavFileWriter = WavFileWriter(bufferedAudioFilePath!!, 24000, 1, 16)
            Log.d(TAG, "Initialized WAV writer for buffered playback: $bufferedAudioFilePath")
        }

        // Add audio chunk to WAV writer
        wavFileWriter?.addAudioChunk(data)

        if (isEnd) {
            // Write all chunks to WAV file and play
            val success = wavFileWriter?.writeToFile() ?: false
            if (success && bufferedAudioFilePath != null) {
                Log.d(TAG, "WAV file written successfully, starting playback")
                
                // Update the current chat item with audio info
                val currentItem = chatListComponent.recentItem
                currentItem?.let { item ->
                    item.hasOmniAudio = true
                    item.audioUri = Uri.fromFile(java.io.File(bufferedAudioFilePath!!))
                    chatListComponent.updateAssistantResponse(item)
                }
                
                // Auto-play the audio file
                playWavFile(bufferedAudioFilePath!!)
            } else {
                Log.e(TAG, "Failed to write WAV file")
            }
            
            // Clean up
            wavFileWriter?.clear()
            wavFileWriter = null
            bufferedAudioFilePath = null
        }
    }

    private suspend fun saveAudioDataForReplay(data: FloatArray, isEnd: Boolean) {
        // Initialize WAV writer for replay if this is the first chunk
        if (wavFileWriter == null) {
            bufferedAudioFilePath = FileUtils.generateDestAudioFilePath(this, sessionId!!)
            wavFileWriter = WavFileWriter(bufferedAudioFilePath!!, 24000, 1, 16)
            Log.d(TAG, "Initialized WAV writer for audio replay: $bufferedAudioFilePath")
        }

        // Add audio chunk to WAV writer
        wavFileWriter?.addAudioChunk(data)

        if (isEnd) {
            // Write all chunks to WAV file for later replay
            val success = wavFileWriter?.writeToFile() ?: false
            if (success && bufferedAudioFilePath != null) {
                Log.d(TAG, "Audio saved for replay: $bufferedAudioFilePath")
                
                // Update the current chat item with audio info  
                val currentItem = chatListComponent.recentItem
                currentItem?.let { item ->
                    item.hasOmniAudio = true
                    item.audioUri = Uri.fromFile(java.io.File(bufferedAudioFilePath!!))
                    chatListComponent.updateAssistantResponse(item)
                }
            } else {
                Log.e(TAG, "Failed to save audio for replay")
            }
            
            // Clean up
            wavFileWriter?.clear()
            wavFileWriter = null
            bufferedAudioFilePath = null
        }
    }

    private suspend fun playWavFile(filePath: String) {
        try {
            Log.d(TAG, "playWavFile : $filePath")
            // Reset audio player for file playback
            audioPlayer?.reset()
            withContext(Dispatchers.Main) {
                val audioPlayService = AudioPlayService.instance
                audioPlayService?.playAudio(filePath, object : AudioPlayService.AudioPlayerCallback {
                    override fun onPlayStart() {
                        Log.d(TAG, "Started playing buffered audio file")
                    }

                    override fun onPlayFinish() {
                        Log.d(TAG, "Completed playing buffered audio file")
                    }

                    override fun onPlayError() {
                        Log.e(TAG, "Error playing buffered audio file")
                    }

                    override fun onPlayProgress(progress: Float) {
                        // Not needed for our use case
                    }
                })
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error playing WAV file: $filePath", e)
        }
    }

    fun onLoadingChanged(loading: Boolean) {
        isLoading = loading
        this.chatInputModule!!.onLoadingStatesChanged(loading)
        layoutModelLoading!!.visibility =
            if (loading) View.VISIBLE else View.GONE
        if (loading) startGgLoadTicker() else stopGgLoadTicker()
        if (supportActionBar != null) {
            supportActionBar!!.setDisplayHomeAsUpEnabled(true)
            binding.modelSwitcher.text = modelName
        }
        if (!loading) {
            if (chatSession!!.supportOmni) {
                setupOmni()
            }
            // Check API service settings and start service
            if (isApiServiceEnabled(this)) {
                ApiServiceManager.startApiService(this, modelId)
            }
        }
    }

    // GG: opening a model can take a while, and a bare spinning circle looks like a freeze.
    // This shows the step it is on, a counter that keeps moving, and never spins forever.
    private val ggUi = android.os.Handler(android.os.Looper.getMainLooper())
    private var ggLoadTick: Runnable? = null
    private var ggLoadWarned = false
    private var ggLoadGaveUp = false

    private fun startGgLoadTicker() {
        stopGgLoadTicker()
        ggLoadWarned = false
        ggLoadGaveUp = false
        val stageView = findViewById<android.widget.TextView>(R.id.gg_load_stage)
        val timeView = findViewById<android.widget.TextView>(R.id.gg_load_time)
        val bar = findViewById<android.widget.ProgressBar>(R.id.gg_load_bar)
        val retry = findViewById<android.widget.Button>(R.id.gg_load_retry)
        retry.visibility = View.GONE
        retry.setOnClickListener { recreate() }
        val guide = findViewById<android.widget.Button>(R.id.gg_load_guide)
        guide?.visibility = View.GONE
        guide?.setOnClickListener {
            startActivity(android.content.Intent(this, com.alibaba.mnnllm.android.main.GgServerGuideActivity::class.java))
        }
        val r = object : Runnable {
            override fun run() {
                val secs = if (GgLoad.startedAt > 0L)
                    ((System.currentTimeMillis() - GgLoad.startedAt) / 1000L).toInt() else 0
                stageView.text = if (GgLoad.stage.isBlank()) "بجهّز الموديل" else GgLoad.stage
                val pct = GgLoad.percent
                if (pct >= 0) {
                    bar.visibility = View.VISIBLE
                    bar.progress = pct
                } else {
                    bar.visibility = View.GONE
                }
                val sb = StringBuilder()
                sb.append(secs).append(" ثانية")
                if (pct >= 0) sb.append(" · ").append(pct).append("%")
                if (secs >= 90) {
                    if (!ggLoadWarned) ggLoadWarned = true
                    sb.append("\nلسه بيفتح، مش معلّق")
                }
                timeView.text = sb.toString()
                if (secs >= 300 && !ggLoadGaveUp) {
                    ggLoadGaveUp = true
                    retry.visibility = View.VISIBLE
                    guide?.visibility = View.VISIBLE
                    android.util.Log.w("GG", "model open passed 300s, stage=" + GgLoad.stage)
                    com.alibaba.mnnllm.android.chat.GgCmdRunner.log(
                        this@ChatActivity, "load", "فتح الموديل عدّى 300 ثانية", "warn")
                }
                ggUi.postDelayed(this, 1000L)
            }
        }
        ggLoadTick = r
        ggUi.post(r)
    }

    private fun stopGgLoadTicker() {
        ggLoadTick?.let { ggUi.removeCallbacks(it) }
        ggLoadTick = null
    }

    /**
     * Called when model load fails (e.g. native init returned null). Shows error and finishes.
     */
    fun onModelLoadFailed(errorMessage: String) {
        Log.e(TAG, "Model load failed: $errorMessage")
        // GG: a failed open used to be one English toast and the screen closing under him, which
        // looks like the app is broken. Now the screen stays and says what happened and what to do.
        com.alibaba.mnnllm.android.chat.GgCmdRunner.log(this, "load", "فتح الموديل فشل: " + errorMessage, "error")
        try {
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("الموديل مافتحش")
                .setMessage(
                    errorMessage + "\n\n" +
                    "اللي تعمله: جرّب تاني. لو كرر، افتح قائمة الموديلات ونزّل موديل أصغر (0.5B أو 1B بيفتحوا على طول)، " +
                    "أو اقفل التطبيقات اللي في الخلفية وارجع. ولو عندك سيرفر خاص بك، تقدر ترد منه من «إعدادات جي جي ← سيرفري».")
                .setPositiveButton("جرّب تاني") { d, _ -> d.dismiss(); recreate() }
                .setNeutralButton("قائمة الموديلات") { d, _ ->
                    d.dismiss()
                    startActivity(
                        android.content.Intent(this, com.alibaba.mnnllm.android.main.MainActivity::class.java)
                            .putExtra(
                                com.alibaba.mnnllm.android.main.MainActivity.EXTRA_SELECT_TAB,
                                com.alibaba.mnnllm.android.main.MainActivity.TAB_MODEL_MARKET))
                    finish()
                }
                .setNegativeButton("خروج") { d, _ -> d.dismiss(); finish() }
                .setCancelable(false)
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, errorMessage, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_chat, menu)
        menu.findItem(R.id.show_performance_metrics)
            .setChecked(
                PreferenceUtils.getBoolean(
                    this,
                    PreferenceUtils.KEY_SHOW_PERFORMACE_METRICS,
                    true
                )
            )
        menu.findItem(R.id.menu_item_cloud_mode).isChecked = cloudModeOn()
        showCloudSubtitle()
        menu.findItem(R.id.menu_item_model_settings).isVisible = true
        menu.findItem(R.id.menu_item_benchmark_test).isVisible = benchmarkModule.enabled
        // Voice chat is only available for non-diffusion models
        menu.findItem(R.id.start_voice_chat).isVisible = !isDiffusion
        // Real-time audio playback is only available for Omni models
        val isOmniModel = ModelTypeUtils.isOmni(modelName)
        menu.findItem(R.id.realtime_audio_playback).isVisible = false
        menu.findItem(R.id.realtime_audio_playback).isChecked = false
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == R.id.start_new_chat) {
            handleNewSession()
        } else if (item.itemId == R.id.start_voice_chat) {
            handleVoiceChatClick()
        } else if (item.itemId == R.id.show_performance_metrics) {
            item.setChecked(!item.isChecked)
            chatListComponent.toggleShowPerformanceMetrics(item.isChecked)
        } else if (item.itemId == R.id.realtime_audio_playback) {
            item.setChecked(!item.isChecked)
            setRealTimeAudioPlayback(item.isChecked)
        } else if (item.itemId == R.id.menu_item_gg_hub) {
            startActivity(
                Intent(this, com.alibaba.mnnllm.android.main.GgMoreActivity::class.java)
            )
        } else if (item.itemId == android.R.id.home) {
            finish()
        } else if (item.itemId == R.id.menu_item_model_settings) {
            val session = chatSession
            if (session is LlmSession) {
                SettingsBottomSheetFragment().apply {
                    setModelId(modelId!!)
                    setConfigPath(intent.getStringExtra("configFilePath"))
                    setSession(session)
                    addOnSettingsDoneListener{needRecreate->
                        if (needRecreate) {
                            recreate()
                        }
                    }
                }.show(supportFragmentManager, SettingsBottomSheetFragment.TAG)
            } else {
                // For Sana and other diffusion models
                DiffusionSettingsBottomSheetFragment().apply {
                    setModelId(modelId!!)
                    setConfigPath(intent.getStringExtra("configFilePath"))
                    addOnSettingsDoneListener{needRecreate->
                        if (needRecreate) {
                            recreate()
                        }
                    }
                }.show(supportFragmentManager, DiffusionSettingsBottomSheetFragment.TAG)
            }
            return true
        } else if (item.itemId == R.id.menu_item_cloud_mode) {
            val on = !cloudModeOn()
            getSharedPreferences("cloud_providers", MODE_PRIVATE).edit().putBoolean("chat_cloud", on).apply()
            item.isChecked = on
            showCloudSubtitle()
            val cp = com.alibaba.mnnllm.android.main.CloudProviders
            val pr = cp.byId(cp.selected(this))
            android.widget.Toast.makeText(this, if (on) {
                if (cp.hasKey(this, pr.id) && cp.accepted(this, pr.id)) "Cloud mode ON: messages go to ${pr.label} with your key."
                else "Cloud mode ON, but ${pr.label} has no saved key or accepted notice. Open Cloud provider on the home screen."
            } else "Back to the local model.", android.widget.Toast.LENGTH_LONG).show()
        } else if (item.itemId == R.id.menu_item_benchmark_test) {
            chatSession!!.setKeepHistory(false)
            benchmarkModule.start(waitForLastCompleted = {
                waitForGeneratingFinished()
            }, handleSendMessage = { message ->
                chatSession!!.reset()
                return@start handleSendMessage(createUserMessage(message))
            })
        } else if (item.itemId == R.id.menu_item_api_settings) {
            ApiSettingsBottomSheetFragment().show(supportFragmentManager, "ApiSettingsBottomSheetFragment")
            return true
        } else if (item.itemId == R.id.menu_item_api_console) {
            ApiConsoleBottomSheetFragment.newInstance(this).show(supportFragmentManager, "ApiConsoleBottomSheetFragment")
            return true
        } else if (item.itemId == R.id.menu_item_config_info) {
            showConfigInfo()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun createUserMessage(text:String):ChatDataItem {
        val userMessage = ChatDataItem(ChatViewHolders.USER)
        userMessage.text = text
        userMessage.time = dateFormat!!.format(Date())
        return userMessage
    }

    private suspend fun waitForGeneratingFinished() {
        if (_isGenerating.value) {
            _isGenerating
                .filter { !it }
                .first()
        }
    }



    private fun handleNewSession() {
        if (!isGenerating) {
            currentUserMessage = null
            if (chatListComponent.reset()) {
                Toast.makeText(this, R.string.new_conversation_started, Toast.LENGTH_LONG).show()
            }
            this.sessionName = null
            chatPresenter.reset{newSessionId ->
                sessionId = newSessionId
                CrashReportContext.setCurrentModel(modelId, sessionId)
            }
        } else {
            Toast.makeText(this, "Cannot Create New Session when generating", Toast.LENGTH_LONG).show()
        }
    }

    private fun setIsGenerating(isGenerating: Boolean) {
        this.isGenerating = isGenerating
        this.chatInputModule!!.setIsGenerating(isGenerating)
    }

    @Deprecated("This method has been deprecated in favor of using the Activity Result API\n      which brings increased type safety via an {@link ActivityResultContract} and the prebuilt\n      contracts for common intents available in\n      {@link androidx.activity.result.contract.ActivityResultContracts}, provides hooks for\n      testing, and allow receiving results in separate, testable classes independent from your\n      activity. Use\n      {@link #registerForActivityResult(ActivityResultContract, ActivityResultCallback)}\n      with the appropriate {@link ActivityResultContract} and handling the result in the\n      {@link ActivityResultCallback#onActivityResult(Object) callback}.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        this.chatInputModule!!.handleResult(requestCode, resultCode, data)
    }
    
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // Forward permission results to the attachment picker module
        this.chatInputModule?.let { inputModule ->
            if (inputModule is ChatInputComponent) {
                inputModule.attachmentPickerModule?.onRequestPermissionsResult(requestCode, permissions, grantResults)
            }
        }
    }

    private suspend fun handleSendMessage(userData: ChatDataItem): HashMap<String, Any> {
        return chatPresenter.sendMessage(userData)
    }

    private fun cloudModeOn(): Boolean {
        // GG: the phone brain is the default and the path he uses, because nothing external
        // filters or refuses his words there. Cloud is his own switch in the menu and it stays
        // off unless he turned it on himself: a saved key never switches it on, nothing falls
        // back to a server on its own, and no screen pushes him toward it.
        return com.alibaba.mnnllm.android.main.CloudProviders.chatOn(this)
    }

    private fun showCloudSubtitle() {
        supportActionBar?.subtitle = if (cloudModeOn()) {
            "Cloud: " + com.alibaba.mnnllm.android.main.CloudProviders.byId(
                com.alibaba.mnnllm.android.main.CloudProviders.selected(this)).label +
                " · " + GgCloud.capLine(this)
        } else "محلي"
    }

    /**
     * Cloud mode: the same chat, answered by the free cloud model with his own key. The words stream
     * into the bubble as they arrive, every tool the model calls runs on the phone and shows as a
     * line above the answer, and a destructive command asks once before it runs. With no network,
     * or no key, the same message is answered by the local model and the bubble says so.
     */
    private fun sendViaCloud(userData: ChatDataItem) {
        val cp = com.alibaba.mnnllm.android.main.CloudProviders
        val id = cp.selected(this)
        if (!GgCloud.online(this)) {
            Toast.makeText(this, "مفيش نت، هرد بالموديل المحلي.", Toast.LENGTH_LONG).show()
            lifecycleScope.launch { handleSendMessage(userData) }
            return
        }
        if (!cp.hasKey(this, id) || !cp.accepted(this, id)) {
            Toast.makeText(this, "مفيش مفتاح كلاود محفوظ. حطّه من إعدادات جي جي ← الكلاود. هرد بالمحلي دلوقتي.", Toast.LENGTH_LONG).show()
            lifecycleScope.launch { handleSendMessage(userData) }
            return
        }
        chatListComponent.onStartSendMessage(userData)
        val item = chatListComponent.recentItem
        item?.loading = true
        item?.forceShowLoadingWithText = false
        setIsGenerating(true)

        val logs = StringBuilder()
        val live = StringBuilder()
        var lastPaint = 0L
        fun paint(force: Boolean) {
            val now = android.os.SystemClock.uptimeMillis()
            if (!force && now - lastPaint < 150L) return
            lastPaint = now
            val sb = StringBuilder()
            if (logs.isNotEmpty()) sb.append(logs.toString().trimEnd())
            if (live.isNotEmpty()) {
                if (sb.isNotEmpty()) sb.append("\n\n")
                sb.append(live)
            }
            val body = sb.toString().ifBlank { "…" }
            if (item != null) {
                item.displayText = body
                item.text = body
                chatListComponent.updateAssistantResponse(item)
            }
        }

        val history = chatListComponent.getCurrentChatHistory().mapNotNull { h ->
            val t = h.text ?: h.displayText
            if (t.isNullOrBlank()) null
            else GgCloud.Turn(if (h.type == ChatViewHolders.USER) "user" else "assistant", t)
        }
        val system = GgAssistant.GG_PROMPT + "\n" + GgMemory.promptBlock(this) +
            "\nفي الوضع السحابي عندك أدوات حقيقية بتتنفذ على الموبايل: search_web و search_images و " +
            "search_videos و generate_image و fetch_link و remember و run_termux. استخدمها بدل التاجات لما ينفع. " +
            "الأمر الخطير بيسأل نادر قبل ما يتنفذ، فمتعتمدش عليه قبل ما تشوف نتيجته."

        Thread {
            GgCloud.run(
                this@ChatActivity,
                history,
                system,
                onLog = { line ->
                    runOnUiThread {
                        logs.append(line).append("\n")
                        live.clear()
                        paint(true)
                    }
                },
                onDelta = { piece ->
                    runOnUiThread {
                        live.append(piece)
                        paint(false)
                    }
                },
                onAnswer = { answer ->
                    runOnUiThread {
                        if (item != null) item.loading = false
                        live.clear()
                        logs.append(answer.trimEnd())
                        paint(true)
                        setIsGenerating(false)
                        GgVoice.maybeSpeak(this@ChatActivity, answer)
                    }
                },
                onError = { err ->
                    runOnUiThread {
                        if (item != null) item.loading = false
                        live.clear()
                        logs.append("⚠️ ").append(err).append("\n")
                        paint(true)
                        setIsGenerating(false)
                    }
                })
        }.start()
    }

    /** Own-server route: this message goes to his own server (Ollama, llama.cpp, ...), answer comes back into the chat. */
    private fun sendViaServer(userData: ChatDataItem) {
        val q = userData.text ?: return
        chatListComponent.onStartSendMessage(userData)
        val item = chatListComponent.recentItem
        item?.loading = true
        item?.forceShowLoadingWithText = false
        setIsGenerating(true)
        Thread {
            val r = com.alibaba.mnnllm.android.main.GgServer.ask(
                this, q, "You are a direct and concise assistant. Reply in the user's language.")
            runOnUiThread {
                if (item != null) {
                    item.loading = false
                    item.text = r
                    item.displayText = r
                    chatListComponent.updateAssistantResponse(item)
                }
                setIsGenerating(false)
                GgVoice.maybeSpeak(this@ChatActivity, r)
            }
        }.start()
    }

    /** Run a GG tool (search, images, video, generate, get) and bring the result back into the chat. */
    private fun runGgTool(tool: String, arg: String, source: String) {
        val call = GgTools.ToolCall(tool, arg)
        val err = GgTools.run(this, tool, arg, source) { result ->
            val body = GgTools.formatForChat(call, result)
            lifecycleScope.launch {
                var waited = 0
                while (isGenerating && waited < 60) {
                    kotlinx.coroutines.delay(1000)
                    waited++
                }
                val item = ChatDataItem(ChatViewHolders.USER)
                item.text = body
                item.time = dateFormat?.format(Date())
                handleSendMessage(item)
            }
        }
        if (err != null) {
            android.widget.Toast.makeText(this, err, android.widget.Toast.LENGTH_LONG).show()
        } else {
            android.widget.Toast.makeText(this, "بيشتغل...", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    /** Run a command in Termux (no shell) and bring its output back into the chat. */
    private fun runGgCommand(cmd: String, source: String) {
        val err = GgCmdRunner.run(this, cmd, source) { result ->
            val body = GgCmdRunner.formatForChat(cmd, result)
            // The result is already in the Radar log; mark it seen so it is not sent twice.
            GgLoop.consumeFreshToolResults(this)
            lifecycleScope.launch {
                var waited = 0
                while (isGenerating && waited < 60) {
                    kotlinx.coroutines.delay(1000)
                    waited++
                }
                val item = ChatDataItem(ChatViewHolders.USER)
                item.text = body
                item.time = dateFormat?.format(Date())
                handleSendMessage(item)
            }
        }
        if (err != null) {
            android.widget.Toast.makeText(this, err, android.widget.Toast.LENGTH_LONG).show()
        } else {
            android.widget.Toast.makeText(this, "بيشتغل...", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * A named safe action: show the exact command in a card first, run it only on his tap, and
     * bring the output back as data. The card is the confirmation, so a plan of several steps
     * costs one tap per step and nothing runs ahead of him.
     */
    private fun runGgBridge(body: String, source: String) {
        when (val built = GgBridgeRegistry.parseProposal(body)) {
            is GgBridgeRegistry.Result.Err ->
                android.widget.Toast.makeText(this, built.message, android.widget.Toast.LENGTH_LONG).show()
            is GgBridgeRegistry.Result.Ok -> {
                val pad = (16 * resources.displayMetrics.density).toInt()
                val view = android.widget.TextView(this)
                view.setPadding(pad, pad, pad, pad)
                view.typeface = android.graphics.Typeface.MONOSPACE
                view.setTextIsSelectable(true)
                view.textSize = 13f
                view.text = GgBridgeRegistry.card(built)
                androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("تأكيد الأمر الآمن: " + built.action.label)
                    .setView(view)
                    .setPositiveButton("شغّل") { _, _ -> startGgBridge(built, source) }
                    .setNegativeButton("إلغاء", null)
                    .show()
            }
        }
    }

    private fun startGgBridge(built: GgBridgeRegistry.Result.Ok, source: String) {
        val err = GgBridgeRunner.run(this, built, source) { result ->
            GgLoop.consumeFreshToolResults(this)
            lifecycleScope.launch {
                var waited = 0
                while (isGenerating && waited < 60) {
                    kotlinx.coroutines.delay(1000)
                    waited++
                }
                val item = ChatDataItem(ChatViewHolders.USER)
                item.text = result
                item.time = dateFormat?.format(Date())
                handleSendMessage(item)
            }
        }
        if (err != null) {
            android.widget.Toast.makeText(this, err, android.widget.Toast.LENGTH_LONG).show()
        } else {
            android.widget.Toast.makeText(this, "بيشتغل...", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
        GgCmdRunner.buttonHook = { cmd -> runGgCommand(cmd, "gg-button") }
        GgTools.buttonHook = { tool, arg -> runGgTool(tool, arg, "gg-button") }
        GgBridgeRunner.buttonHook = { body -> runGgBridge(body, "gg-button") }
        GgSpeaker.onDone = {
            if (GgVoice.loop(this) && !isGenerating && !GgCmdRunner.locked(this)) chatInputModule?.listenAgain()
        }
        // GG agent loop: if a tool Nader opened from a GG button wrote fresh results to
        // the Radar log, bring them back into the chat so GG can explain them.
        if (!::chatPresenter.isInitialized || chatSession == null || isGenerating) return
        val summary = GgLoop.consumeFreshToolResults(this) ?: return
        val item = ChatDataItem(ChatViewHolders.USER)
        item.text = "رجعت من أداة فتحتها من زرار جي جي. دي آخر نتايج سجل الرادار:\n$summary\nاشرحها لي باختصار."
        item.time = dateFormat?.format(Date())
        lifecycleScope.launch { handleSendMessage(item) }
    }

    override fun onDestroy() {
        GgCmdRunner.buttonHook = null
        GgTools.buttonHook = null
        GgBridgeRunner.buttonHook = null
        GgSpeaker.onDone = null
        saveInterruptedResponseIfNeeded()
        super.onDestroy()
        mockStreamRunnable?.let(mockStreamHandler::removeCallbacks)
        mockStreamRunnable = null
        audioPlayer?.destroy()
        audioPlayer = null
        
        // Clean up WAV writer resources
        wavFileWriter?.clear()
        wavFileWriter = null
        bufferedAudioFilePath = null
        
        if (::chatPresenter.isInitialized) {
            chatPresenter.destroy()
        }
        MainScope().launch {
            ApiServiceManager.stopApiService(ApplicationProvider.get())
        }
    }

    private fun saveInterruptedResponseIfNeeded() {
        if (!::chatPresenter.isInitialized || !::chatListComponent.isInitialized) {
            return
        }
        val recentItem = chatListComponent.recentItem ?: return
        if (!ChatHistoryPersistencePolicy.shouldSaveInterruptedAssistant(
                isGenerating = isGenerating,
                isMockStreamSession = isMockStreamSession,
                isDiffusion = isDiffusion,
                itemType = recentItem.type,
                text = recentItem.text
            )
        ) {
            return
        }
        recentItem.loading = false
        recentItem.forceShowLoadingWithText = false
        chatPresenter.saveResponseToDatabase(recentItem)
    }

    override fun onStop() {
        super.onStop()
        AudioPlayService.instance!!.destroy()
    }
    fun onGenerateStart(userData: ChatDataItem) {
        chatListComponent.onStartSendMessage(userData)
        setIsGenerating(true)
        ggLastProgressAt = android.os.SystemClock.uptimeMillis()
        ggWatchdog.removeCallbacks(ggWatchdogTask)
        ggWatchdog.postDelayed(ggWatchdogTask, 5000L)
        val recentItem = chatListComponent.recentItem
        recentItem?.loading = true
        recentItem?.forceShowLoadingWithText = false
        useDiffusionWaitHint = DiffusionWaitHintPolicy.shouldShowWaitHint(modelName)
        hasMeaningfulDiffusionProgress = false
        showDiffusionPercentWhenZero = ModelTypeUtils.isSanaModel(modelName)
        if (useDiffusionWaitHint && recentItem != null) {
            recentItem.text = getString(R.string.diffusion_wait_hint_no_progress)
            recentItem.displayText = recentItem.text
            recentItem.forceShowLoadingWithText = true
            chatListComponent.updateAssistantResponse(recentItem)
        }
    }

    /**
     * Set real-time audio playback mode
     * @param realTime true for real-time playback, false for buffered playback
     */
    fun setRealTimeAudioPlayback(realTime: Boolean) {
        Log.d(TAG, "Setting real-time audio playback: $realTime")
        isRealTimePlayback = realTime
        
        // Clean up existing WAV writer if switching modes
        if (!realTime) {
            wavFileWriter?.clear()
            wavFileWriter = null
            bufferedAudioFilePath = null
        }
    }

    /**
     * Get current real-time audio playback mode
     */
    fun isRealTimeAudioPlayback(): Boolean = isRealTimePlayback

    fun onLlmGenerateProgress(progress: String?, generateResultProcessor:GenerateResultProcessor) {
        ggLastProgressAt = android.os.SystemClock.uptimeMillis()
        val chatDataItem = chatListComponent.recentItem!!
        chatDataItem.thinkingText = generateResultProcessor.getThinkingContent()
        chatDataItem.displayText = generateResultProcessor.getNormalOutput()
        chatDataItem.text = generateResultProcessor.getRawResult()
        chatDataItem.thinkingFinishedTime = if (generateResultProcessor.thinkTime > 0) generateResultProcessor.thinkTime else -1
        val ggNow = android.os.SystemClock.uptimeMillis()
        if (ggNow - ggLastRenderAt < ggRenderIntervalMs) return
        ggLastRenderAt = ggNow
        chatListComponent.updateAssistantResponse(chatDataItem)
    }

    fun onDiffusionGenerateProgress(progress: String?, diffusionDestPath: String?) {
        val chatDataItem = chatListComponent.recentItem
        if (chatDataItem == null) {
            Log.e(TAG, "onDiffusionGenerateProgress: recentItem is null")
            return
        }
        
        try {
            // Ensure the item has a proper timestamp if not set
            if (chatDataItem.time.isNullOrEmpty()) {
                chatDataItem.time = dateFormat?.format(java.util.Date())
            }
            
            if ("100" == progress) {
                chatDataItem.text = getString(R.string.diffusion_generated_message)
                chatDataItem.displayText = chatDataItem.text
                chatDataItem.forceShowLoadingWithText = false
                if (!diffusionDestPath.isNullOrEmpty()) {
                    chatDataItem.imageUri = Uri.fromFile(java.io.File(diffusionDestPath))
                    Log.d(TAG, "onDiffusionGenerateProgress: Set imageUri to ${chatDataItem.imageUri}")
                } else {
                    Log.w(TAG, "onDiffusionGenerateProgress: diffusionDestPath is null or empty")
                }
            } else {
                val numericProgress = progress?.toIntOrNull()
                if (DiffusionProgressHintPolicy.isMeaningfulProgress(progress)) {
                    hasMeaningfulDiffusionProgress = true
                }
                chatDataItem.text = if (useDiffusionWaitHint) {
                    val shouldShowPercent = hasMeaningfulDiffusionProgress || (showDiffusionPercentWhenZero && numericProgress != null)
                    if (shouldShowPercent) {
                        getString(R.string.diffusion_opencl_wait_hint, (numericProgress ?: 0).toString())
                    } else {
                        getString(R.string.diffusion_wait_hint_no_progress)
                    }
                } else {
                    getString(R.string.diffusion_generate_progress, progress ?: "0")
                }
                chatDataItem.displayText = chatDataItem.text
                chatDataItem.forceShowLoadingWithText = useDiffusionWaitHint
            }
            chatListComponent.updateAssistantResponse(chatDataItem)
        } catch (e: Exception) {
            Log.e(TAG, "onDiffusionGenerateProgress: Error updating progress", e)
        }
    }

    /**
     * GG: called by the watchdog when a turn produced nothing for [ggStallMs]. It stops the engine,
     * clears the generating state so the send button works again, and tells the truth in the bubble.
     */
    private fun ggForceStopStalled() {
        ggWatchdog.removeCallbacks(ggWatchdogTask)
        Log.w(TAG, "GG watchdog: no tokens for " + ggStallMs + "ms, stopping the turn")
        try {
            chatPresenter.stopGenerate()
        } catch (e: Exception) {
            Log.e(TAG, "GG watchdog: stopGenerate failed", e)
        }
        setIsGenerating(false)
        val item = chatListComponent.recentItem
        if (item != null) {
            item.loading = false
            item.forceShowLoadingWithText = false
            val msg = "الموديل ماردّش في الوقت ده، فوقّفت المحاولة. جرّب سؤال أقصر أو افتح الموديل تاني."
            item.text = msg
            item.displayText = msg
            chatListComponent.updateAssistantResponse(item)
        }
    }

    fun onGenerateFinished(benchMarkResult: HashMap<String, Any>) {
        ggWatchdog.removeCallbacks(ggWatchdogTask)
        setIsGenerating(false)
        val recentItem = chatListComponent.recentItem!!
        recentItem.loading = false
        recentItem.forceShowLoadingWithText = false
        useDiffusionWaitHint = false
        hasMeaningfulDiffusionProgress = false
        showDiffusionPercentWhenZero = false
        
        // Handle error cases
        if (benchMarkResult.containsKey("error") && benchMarkResult["error"] as Boolean) {
            val errorMessage = benchMarkResult["message"] as? String ?: "generation_failed"
            recentItem.text = errorMessage
            recentItem.displayText = errorMessage
            Log.e(TAG, "Generation failed: $errorMessage")
        } else {
            // Normal success case - set response if available
            val response = benchMarkResult["response"] as? String
            if (!response.isNullOrEmpty() && recentItem.text.isNullOrEmpty()) {
                recentItem.text = response
                recentItem.displayText = response
            } else if (response.isNullOrEmpty() && recentItem.text.isNullOrEmpty()) {
                // GG: no words and no error is the worst case, because the bubble just sits there.
                // Say it in Arabic and give him the next step.
                val ggNoReply = "مفيش رد من الموديل. لو انت اللي وقّفت الرد، ده طبيعي. " +
                    "لو لأ: ابعت تاني، أو اقصر الرسالة، أو ابدأ محادثة جديدة."
                recentItem.text = ggNoReply
                recentItem.displayText = ggNoReply
                com.alibaba.mnnllm.android.chat.GgCmdRunner.log(this, "gen", "رد فاضي من الموديل", "warn")
            }
        }
        
        // GG: keep the engine's own numbers so the speed screen can show them.
        GgSpeed.record(modelId, benchMarkResult)
        recentItem.benchmarkInfo = ModelUtils.generateBenchMarkString(benchMarkResult)
        chatListComponent.updateAssistantResponse(recentItem)
        GgVoice.maybeSpeak(this, recentItem.displayText ?: recentItem.text)

        if (isMockStreamSession) {
            return
        }
        
        // Always save to database, even for errors, to maintain conversation history
        try {
            chatPresenter.saveResponseToDatabase(recentItem)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save response to database", e)
        }
    }

    /**
     * Handle generation stop request from voice chat or other components
     * This method triggers the same stop logic as the UI stop button
     */
    fun onStopGenerationRequested() {
        Log.d(TAG, "Stop generation requested from external component")
        if (isGenerating) {
            // Trigger the same stop logic as the UI stop button
            chatPresenter.stopGenerate()
            
            // Update UI state immediately
            setIsGenerating(false)
            val recentItem = chatListComponent.recentItem
            recentItem?.loading = false
            recentItem?.forceShowLoadingWithText = false
            useDiffusionWaitHint = false
            hasMeaningfulDiffusionProgress = false
            showDiffusionPercentWhenZero = false
            
            Log.d(TAG, "Generation stopped by external request")
        } else {
            Log.d(TAG, "No active generation to stop")
        }
    }

    val sessionDebugInfo: String
        get() = chatSession!!.debugInfo

    private fun showConfigInfo() {
        val session = chatSession
        if (session is LlmSession) {
            val configJson = session.dumpConfig()
            ConfigInfoDialog.show(this, configJson)
        } else {
            Toast.makeText(this, "Config info not available for this model type", Toast.LENGTH_SHORT).show()
        }
    }

    private fun initializeVoiceModelsChecker() {
        Log.d(TAG, "Initializing VoiceModelsChecker")
        try {
            voiceModelsChecker = VoiceModelsChecker(this)
            Log.d(TAG, "VoiceModelsChecker initialized successfully")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize VoiceModelsChecker", e)
        }
    }

    private fun handleVoiceChatClick() {
        Log.d(TAG, "handleVoiceChatClick called")
        
        if (isGenerating) {
            Toast.makeText(this, "Cannot start voice chat when generating", Toast.LENGTH_LONG).show()
            return
        }
        
        try {
            // Check if voice chat models are ready
            val isReady = voiceModelsChecker.isVoiceChatReady()
            Log.d(TAG, "Voice models ready: $isReady")
            
            if (isReady) {
                // All voice models are ready, start voice chat
                Log.d(TAG, "Starting voice chat")
                startVoiceChat()
            } else {
                // Models are not ready - show the voice model market to let user manage downloads
                Log.d(TAG, "Models not ready, showing voice model market")
                showVoiceModelMarket()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in handleVoiceChatClick", e)
            Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
    
    private fun showVoiceModelMarket() {
        Log.d(TAG, "showVoiceModelMarket called")
        try {
            val message = getString(R.string.voice_chat_setup_message)
            val bottomSheet = VoiceModelMarketBottomSheet.newInstance(message)
            Log.d(TAG, "Created VoiceModelMarketBottomSheet: $bottomSheet")
            
            // Set callback to check if models are ready after bottom sheet is dismissed
            bottomSheet.setOnDismissCallback {
                Log.d(TAG, "VoiceModelMarketBottomSheet dismissed, checking if models are ready")
                val isReady = voiceModelsChecker.isVoiceChatReady()
                Log.d(TAG, "Voice models ready after dismissal: $isReady")
                
                if (isReady) {
                    Log.d(TAG, "Starting voice chat after successful model setup")
                    startVoiceChat()
                } else {
                    Log.d(TAG, "Voice models still not ready after dismissal")
                    val status = voiceModelsChecker.getVoiceChatStatus()
                    Log.d(TAG, "Voice chat status: $status")
                }
            }
            
            Log.d(TAG, "SupportFragmentManager: $supportFragmentManager")
            bottomSheet.show(supportFragmentManager, VoiceModelMarketBottomSheet.TAG)
            Log.d(TAG, "BottomSheet show() called successfully")
        } catch (e: Exception) {
            Log.e(TAG, "Error showing voice model market", e)
            Toast.makeText(this, "Failed to show voice model market: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
    
    private fun updateVoiceChatButtonState() {
        // Update the voice chat button state in the options menu
        invalidateOptionsMenu()
    }
    


    fun startVoiceChat() {
        // Start a new session for voice chat, similar to handleNewSession
        if (!isGenerating) {
            currentUserMessage = null
            if (chatListComponent.reset()) {
                Toast.makeText(this, R.string.new_conversation_started, Toast.LENGTH_LONG).show()
            }
            this.sessionName = null
            chatPresenter.reset { newSessionId ->
                sessionId = newSessionId
                CrashReportContext.setCurrentModel(modelId, sessionId)
                // Create voice chat fragment with the new session
                val voiceChatFragment = VoiceChatFragment.newInstance(modelName, modelId!!, chatPresenter)
                supportFragmentManager.beginTransaction()
                    .replace(android.R.id.content, voiceChatFragment)
                    .addToBackStack(VoiceChatFragment.TAG)
                    .commit()
            }
        } else {
            Toast.makeText(this, "Cannot start voice chat when generating", Toast.LENGTH_LONG).show()
        }
    }

    
    private fun showModelSelectionDialog() {
        if (isGenerating) {
            Toast.makeText(this, "Please wait for current generation to complete before switching models", Toast.LENGTH_SHORT).show()
            return
        }
        // GG: the sheet opens from the list already in memory, on this thread, with nothing to
        // read or wait for. It used to be built inside a coroutine, which put a hop between the tap
        // and the sheet and gave a frozen-looking screen for however long that hop took.
        val availableModels = ModelListManager.getCurrentModels() ?: emptyList()
        val modelFilter: (ModelItemWrapper) -> Boolean = { modelWrapper ->
            !ModelTypeUtils.isDiffusionModel(modelWrapper.displayName)
        }
        if (availableModels.isEmpty()) {
            Toast.makeText(this, "قائمة الموديلات لسه بتتحمّل، هتظهر هنا كمان لحظة.", Toast.LENGTH_SHORT).show()
        }
        val selectModelFragment = SelectModelFragment.newInstance(availableModels, modelFilter, modelId)
        selectModelFragment.setOnModelSelectedListener { selectedModelWrapper ->
            handleModelSelection(selectedModelWrapper)
        }
        selectModelFragment.show(supportFragmentManager, SelectModelFragment.TAG)
        
    }
    
    private fun getAvailableModels(): List<ModelItemWrapper> {
        // Get current models or wait for them
        return ModelListManager.getCurrentModels()?: emptyList()
    }
    
    private fun handleModelSelection(selectedModelWrapper: ModelItemWrapper) {
        val selectedModelItem = selectedModelWrapper.modelItem
        val selectedModelId = selectedModelItem.modelId
        val selectedModelName = selectedModelWrapper.displayName
        
        if (selectedModelId == modelId) {
            return
        }
        
        if (isGenerating) {
            Toast.makeText(this, "Please wait for current generation to complete before switching models", Toast.LENGTH_SHORT).show()
            return
        }
        val currentChatHistory = chatListComponent.getCurrentChatHistory()

        // GG: the size of the model on disk decides whether this phone can open it. Say that before
        // the switch instead of letting the load fail with an English line and a closing screen.
        val ggBytes = if (selectedModelWrapper.downloadSize > 0L) {
            selectedModelWrapper.downloadSize
        } else {
            com.alibaba.mnnllm.android.main.GgFit.dirBytes(selectedModelItem.localPath)
        }
        if (ggBytes > 0L &&
            com.alibaba.mnnllm.android.main.GgFit.verdict(this, ggBytes) ==
            com.alibaba.mnnllm.android.main.GgFit.Verdict.TOO_BIG) {
            com.alibaba.mnnllm.android.chat.GgCmdRunner.log(
                this, "model", "موديل كبير على الموبايل: " + selectedModelName, "warn")
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("الموديل ده كبير على الموبايل")
                .setMessage(com.alibaba.mnnllm.android.main.GgFit.refusal(selectedModelName, this, ggBytes))
                .setPositiveButton("اختار موديل أصغر") { d, _ -> d.dismiss(); showModelSelectionDialog() }
                .setNeutralButton("موديلات تانية تنزّلها") { d, _ ->
                    d.dismiss()
                    com.alibaba.mnnllm.android.main.GgPick.showDialog(this)
                }
                .setNegativeButton("بعدين") { d, _ -> d.dismiss() }
                .show()
            return
        }

        chatPresenter.switchModel(
            selectedModelItem,
            currentChatHistory,
            onSwitchComplete = { newSession ->
                // GG: only now is the new model the model of this chat. The title used to change
                // before the switch, so a failed switch left the old model answering under the
                // new model's name.
                updateModelInfo(selectedModelId!!, selectedModelName)
                com.alibaba.mnnllm.android.main.GgPick.rememberModel(this, selectedModelId, selectedModelName)
                Toast.makeText(this, "الموديل بقى $selectedModelName", Toast.LENGTH_SHORT).show()
            },
            onSwitchError = { error ->
                Log.e(TAG, "Error switching model", error)
                com.alibaba.mnnllm.android.chat.GgCmdRunner.log(
                    this, "model", "تبديل الموديل فشل: " + selectedModelName + " — " + (error.message ?: ""), "error")
                val body = StringBuilder()
                body.append("«").append(selectedModelName).append("» مافتحش، فالمحادثة رجعت للموديل القديم.")
                if (ggBytes > 0L) body.append("\n").append(com.alibaba.mnnllm.android.main.GgFit.detail(this, ggBytes))
                val reason = error.message
                if (!reason.isNullOrEmpty()) body.append("\nالسبب من المحرّك: ").append(reason)
                body.append("\n\nاللي تعمله: ارجع للمحادثة وجرّب تاني، أو نزّل موديل أصغر أو موديل مش بيرفض.")
                androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("التبديل ماحصلش")
                    .setMessage(body.toString())
                    .setPositiveButton("ارجع للمحادثة") { d, _ -> d.dismiss(); recreate() }
                    .setNeutralButton("موديلات تانية") { d, _ ->
                        d.dismiss()
                        com.alibaba.mnnllm.android.main.GgPick.showDialog(this)
                    }
                    .setNegativeButton("قفل") { d, _ -> d.dismiss() }
                    .show()
            }, onSessionCreated = { newSession ->
                chatSession = newSession
                sessionId = newSession.sessionId
                CrashReportContext.setCurrentModel(modelId, sessionId)
                onSessionCreated()
            }
        )
    }
    
    /**
     * Update model information and refresh UI components without recreating them
     */
    private fun updateModelInfo(selectedModelId: String, selectedModelName: String) {
        this.modelId = selectedModelId
        this.modelName = selectedModelName
        CrashReportContext.setCurrentModel(this.modelId, sessionId)
        isDiffusion = ModelTypeUtils.isDiffusionModel(selectedModelName)
        isAudioModel = ModelTypeUtils.isAudioModel(selectedModelId)
        
        // Update model switcher text
        binding.modelSwitcher.text = selectedModelName
        
        // Update model switcher click functionality for diffusion models
        val dropdownArrow = binding.modelSwitcher.findViewById<View>(R.id.iv_dropdown_arrow)
        if (isDiffusion) {
            binding.modelSwitcher.isClickable = false
            binding.modelSwitcher.isFocusable = false
            binding.modelSwitcher.background = null
            dropdownArrow?.visibility = View.GONE
        } else {
            binding.modelSwitcher.isClickable = true
            binding.modelSwitcher.isFocusable = true
//            binding.modelSwitcher.setBackgroundResource(R.drawable.bg_rounded_dropdown)
            dropdownArrow?.visibility = View.VISIBLE
        }
        chatInputModule?.updateModel(selectedModelId, selectedModelName)
        chatListComponent.updateModel(selectedModelName)
    }

    companion object {
        const val TAG: String = "ChatActivity"
        const val EXTRA_MOCK_STREAM_ENABLE = "mock_stream_enable"
        const val EXTRA_MOCK_STREAM_CONTENT = "mock_stream_content"
        const val EXTRA_MOCK_STREAM_CONTENT_FILE = "mock_stream_content_file"
        const val EXTRA_MOCK_STREAM_TEXT_LENGTH = "mock_stream_text_length"
        const val EXTRA_MOCK_STREAM_INTERVAL_MS = "mock_stream_interval_ms"
        const val EXTRA_MOCK_STREAM_LINE_WIDTH = "mock_stream_line_width"
        const val EXTRA_MOCK_STREAM_DETACH_AT_CHARS = "mock_stream_detach_at_chars"
        const val EXTRA_MOCK_STREAM_PAUSE_ON_DETACH = "mock_stream_pause_on_detach"
        private const val DEFAULT_MOCK_STREAM_TEXT_LENGTH = 2000
        private const val DEFAULT_MOCK_STREAM_INTERVAL_MS = 30L
        private const val DEFAULT_MOCK_STREAM_LINE_WIDTH = 24
        private const val DEFAULT_MOCK_STREAM_DETACH_AT_CHARS = -1
        private var _chatPresenter: ChatPresenter? = null
        fun getChatPresenter(): ChatPresenter? {
            return this._chatPresenter
        }
        fun setChatPresenter(chatPresenter: ChatPresenter?) {
            _chatPresenter = chatPresenter
        }
    }
}
