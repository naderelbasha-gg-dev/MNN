// Created by ruoyi.sjd on 2025/5/7.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.

package com.alibaba.mnnllm.android.llm;

import android.util.Log
import com.alibaba.mnnllm.android.llm.ChatService.Companion.provide
import com.alibaba.mnnllm.android.chat.model.ChatDataItem
import com.alibaba.mnnllm.android.modelsettings.ModelConfig
import com.alibaba.mnnllm.android.chat.GgAssistant
import com.alibaba.mnnllm.android.chat.GgMemory
import com.alibaba.mnnllm.android.chat.GgAgents
import com.alibaba.mnnllm.android.chat.GgApis
import com.alibaba.mls.api.ApplicationProvider
import com.alibaba.mnnllm.android.model.ModelTypeUtils
import com.alibaba.mnnllm.android.modelsettings.ModelConfig.Companion.getExtraConfigFile
import com.google.gson.Gson
import timber.log.Timber
import java.io.File
import java.util.stream.Collectors
import kotlin.concurrent.Volatile
import android.util.Pair
import com.alibaba.mnnllm.android.utils.MmapUtils
import android.content.Context
import android.app.ActivityManager
import com.alibaba.mnnllm.android.modelsettings.Jinja
import com.alibaba.mnnllm.android.modelsettings.JinjaContext
import com.alibaba.mnnllm.android.modelsettings.ModelConfig.Companion.loadConfig
import com.alibaba.mnnllm.android.utils.FileSplitter
import com.alibaba.mnnllm.android.qnn.QnnModule
import com.alibaba.mnnllm.android.main.GgCpu
class LlmSession (
    private val modelId: String,
    override var sessionId: String,
    private val configPath: String,
    var savedHistory: List<ChatDataItem>?,
    var backendType: String? = null,
    private val useCustomConfig: Boolean = true
): ChatSession{
    override var supportOmni: Boolean = false
    private var nativePtr: Long = 0

    @Volatile
    private var modelLoading = false

    @Volatile
    private var generating = false

    @Volatile
    private var releaseRequested = false

    // GG: keep the conversation inside the engine between turns, so a follow-up question
    // still has the earlier answers and only the new message has to be prefilled.
    private var keepHistory = true

    private var isQnn = false

    override fun getHistory(): List<ChatDataItem>?{
        return savedHistory
    }

    override fun setHistory(history: List<ChatDataItem>?) {
    }

    // GG: when a model will not open, say why in Arabic and in numbers he can act on, instead of
    // leaving a spinner or an English line that names nothing.
    private fun ggModelBytes(): Long {
        return try {
            var total = 0L
            ggConfigDir()?.listFiles()?.forEach { if (it.isFile) total += it.length() }
            total
        } catch (e: Exception) {
            0L
        }
    }

    private fun ggConfigDir(): File? {
        return try {
            val f = File(configPath)
            if (f.isDirectory) f else f.parentFile
        } catch (e: Exception) {
            null
        }
    }

    private fun ggFreeMb(): Long {
        return try {
            val am = ApplicationProvider.get().getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            info.availMem / (1024L * 1024L)
        } catch (e: Exception) {
            -1L
        }
    }

    private fun ggGb(bytes: Long): String {
        return String.format(java.util.Locale.US, "%.1f", bytes / (1024.0 * 1024.0 * 1024.0))
    }

    private fun ggSizeLine(): String {
        val mb = ggFreeMb()
        val free = if (mb > 0) "الفاضي في الموبايل دلوقتي " + mb + " ميجا" else "الفاضي في الموبايل مش معروف"
        return "حجم الموديل " + ggGb(ggModelBytes()) + " جيجا، و" + free + "."
    }

    override fun load() {
        Log.d(TAG, "MNN_DEBUG load begin modelId: $modelId backend: $backendType")
        modelLoading = true
        com.alibaba.mnnllm.android.chat.GgLoad.begin()
        isQnn = ModelTypeUtils.isQnnModel(modelId)

        // GG: some screens hand in the model folder rather than its config.json. Opening the
        // folder as a file failed and the whole load died with a bare "Model load failed" line.
        // Resolve to the file once, here, and say plainly what is missing when it is not there.
        val ggConfigFile = File(configPath).let { if (it.isDirectory) File(it, "config.json") else it }
        val ggConfigPath = ggConfigFile.absolutePath
        if (!ggConfigFile.exists() || ggConfigFile.length() == 0L) {
            modelLoading = false
            com.alibaba.mnnllm.android.chat.GgLoad.say("ملف الموديل مش موجود")
            throw IllegalStateException(
                "ملف إعداد الموديل مش موجود في " + ggConfigPath + ". نزّل الموديل تاني من قائمة الموديلات.")
        }

        // GG: check the rest of the bundle and fill in a setting some bundles leave out, before
        // the engine is asked to open it. A missing or short file is said in Arabic here.
        val ggRepairProblem = com.alibaba.mnnllm.android.main.GgRepair.prepare(ggConfigFile.parentFile)
        if (ggRepairProblem != null) {
            modelLoading = false
            com.alibaba.mnnllm.android.chat.GgLoad.say("الموديل مش جاهز")
            throw IllegalStateException(ggRepairProblem)
        }

        checkAndMergeSplitFiles()
        var historyStringList: List<String>? = null
        val currentHistory = this.savedHistory
        if (!currentHistory.isNullOrEmpty()) {
            historyStringList =
                    currentHistory.stream()
                            .map { obj: ChatDataItem -> obj.text }
                    .filter { obj: String? -> obj != null }
                    .map { obj: String? -> obj!! }
                    .collect(Collectors.toList())
        }
        val config = (if (useCustomConfig) {
            ModelConfig.loadMergedConfig(ggConfigPath, getExtraConfigFile(modelId))
        } else {
            ModelConfig.loadDefaultConfig(ggConfigPath)
        }) ?: throw IllegalStateException(
            "ملف إعداد الموديل مش مقروء (" + ggConfigPath + "). الملف ممكن يكون ناقص أو تالف، نزّله تاني.")
        var rootCacheDir: String? = ""
        if (config.useMmap == true) {
            rootCacheDir = MmapUtils.getMmapDir(modelId)
            File(rootCacheDir).mkdirs()
        }
        val configMap = HashMap<String, Any>().apply {
            put("is_r1", ModelTypeUtils.isR1Model(modelId))
            put("mmap_dir", rootCacheDir ?: "")
            put("keep_history", keepHistory)
        }
        val llmConfig = config
        // Override backend type from constructor only if not null
        if (backendType != null) {
            llmConfig.backendType = backendType
        }
        if (isQnn) {
            llmConfig.visualModel = "visual_qnn_${QnnModule.modelMiddleName()}.mnn"
        }
        // GG: a fixed thread count is wrong on most phones. When Nader has not picked a number
        // himself, run on the phone's fast cores instead of whatever the model bundle shipped with.
        if (!ModelConfig.hasCustomKey(modelId, "thread_num")) {
            llmConfig.threadNum = GgCpu.bigCores()
        }
        // GG: a bundle that asks for a very long reply holds the CPU for many minutes here and
        // reads as a freeze. Cap it unless he picked the number himself in settings.
        if (!ModelConfig.hasCustomKey(modelId, "max_new_tokens") &&
            (llmConfig.maxNewTokens ?: 0) > ModelConfig.GG_DEFAULT_MAX_NEW_TOKENS) {
            llmConfig.maxNewTokens = ModelConfig.GG_DEFAULT_MAX_NEW_TOKENS
        }
        // GG: give the assistant its persona when the prompt is still an app default.
        GgAssistant.applyIfDefault(llmConfig)
        // GG: append what GG remembers about Nader to the prompt.
        GgMemory.appendToPrompt(ApplicationProvider.get(), llmConfig)
        GgAgents.appendToPrompt(ApplicationProvider.get(), llmConfig)
        GgApis.appendToPrompt(ApplicationProvider.get(), llmConfig)
        // GG: mmap stays on. With it off, all 2.5 GB of weights have to sit in RAM at once, which
        // closed the app on this phone. The speed screen is the only place that can turn it off,
        // and it warns before it does.
        llmConfig.useMmap = !ApplicationProvider.get()
            .getSharedPreferences("gg_speed", android.content.Context.MODE_PRIVATE)
            .getBoolean("mmap_off", false)
        // GG: reuse the prompt cache. It only pays off together with keep_history: the engine
        // reuses KV when the previous prompt is a strict prefix of the new one, which needs the
        // history kept. Both are needed, so both are set here.
        llmConfig.promptCache = true
        Log.d(TAG, "MNN_DEBUG load initNative")
        com.alibaba.mnnllm.android.chat.GgLoad.say("بفتح الموديل")
        try {
            nativePtr = initNative(
                ggConfigPath,
                historyStringList,
                Gson().toJson(llmConfig),
                Gson().toJson(configMap)
            )
        } catch (e: OutOfMemoryError) {
            // GG: the phone ran out of room while opening the model. Say it in numbers.
            modelLoading = false
            com.alibaba.mnnllm.android.chat.GgLoad.say("الرام مش كافي")
            throw IllegalStateException(
                "الموبايل مالقاش رام كافي لفتح الموديل. " + ggSizeLine() +
                " اقفل التطبيقات التانية، أو نزّل موديل أصغر (0.5B أو 1B).")
        } catch (e: Throwable) {
            modelLoading = false
            com.alibaba.mnnllm.android.chat.GgLoad.say("فتح الموديل وقع")
            throw IllegalStateException(
                "فتح الموديل وقع: " + (e.message ?: e.javaClass.simpleName) + ". " + ggSizeLine() +
                " جرّب تاني، ولو كرر نزّل الموديل من جديد.")
        }
        Log.d(TAG, "MNN_DEBUG load initNative end")
        modelLoading = false
        if (nativePtr == 0L) {
            Log.e(TAG, "Model load failed - native initialization returned null pointer")
            throw IllegalStateException(
                "المحرّك ماقدرش يفتح الموديل (رجّع فاضي). " + ggSizeLine() +
                " الملف ممكن يكون ناقص: نزّله تاني، أو نزّل موديل أصغر.")
        }
        com.alibaba.mnnllm.android.chat.GgLoad.done()
        if (releaseRequested) {
            release()
        }
    }

    /**
     * Check if the model is successfully loaded and ready for inference
     */
    fun isModelLoaded(): Boolean {
        return nativePtr != 0L
    }
    
    /**
     * Check and merge split files for the current model
     */
    private fun checkAndMergeSplitFiles() {
        try {
            val configFile = File(configPath)
            val modelDir = configFile.parentFile
            
            if (modelDir != null && modelDir.exists()) {
                Log.d(TAG, "Checking for split files in model directory: ${modelDir.absolutePath}")
                
                if (FileSplitter.needsMerging(modelDir)) {
                    Log.d(TAG, "Found split files that need merging in ${modelDir.absolutePath}")
                    com.alibaba.mnnllm.android.chat.GgLoad.say("بدمج الملفات", 0)
                    val success = FileSplitter.mergeAllSplitFiles(modelDir) { p ->
                        com.alibaba.mnnllm.android.chat.GgLoad.say("بدمج الملفات", p)
                    }
                    if (success) {
                        Log.d(TAG, "Successfully merged split files for model: $modelId")
                    } else {
                        Log.w(TAG, "Failed to merge some split files for model: $modelId")
                    }
                } else {
                    Log.d(TAG, "No split files found for model: $modelId")
                }
            } else {
                Log.w(TAG, "Model directory not found: ${modelDir?.absolutePath}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error checking/merging split files for model: $modelId", e)
        }
    }

    fun getConfig(): ModelConfig? {
        return ModelConfig.loadMergedConfig(configPath, getExtraConfigFile(modelId))
    }

    private fun generateNewSessionId(): String {
        this.sessionId = System.currentTimeMillis().toString()
        return this.sessionId
    }

    override fun generate(prompt: String,
                          params: Map<String, Any>,
                          progressListener: GenerateProgressListener): HashMap<String, Any> {
        Log.d(TAG, "start generate prompt: $prompt")
        synchronized(this) {
            if (mockLatex) {
                Timber.d("MNN_DEBUG generate intercepted by mockLatex")
                return submitMockLatexHistory(progressListener)
            }
            Log.d(TAG, "MNN_DEBUG submit$prompt")
            generating = true
            val result = submitNative(nativePtr, prompt, keepHistory, progressListener)
            generating = false
            if (releaseRequested) {
                release()
            }
            return result
        }
    }

    override fun reset(): String {
        synchronized(this) {
            resetNative(nativePtr)
        }
        return generateNewSessionId()
    }

    override fun release() {
        synchronized(this) {
            Log.d(
                    TAG,
                    "MNN_DEBUG release nativePtr: $nativePtr mGenerating: $generating"
            )
            if (!generating && !modelLoading) {
                releaseInner()
            } else {
                releaseRequested = true
                while (generating || modelLoading) {
                    try {
                        (this as Object).wait()
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                        Log.e(TAG, "Thread interrupted while waiting for release", e)
                    }
                }
                releaseInner()
            }
        }
    }

    private fun releaseInner() {
        if (nativePtr != 0L) {
            releaseNative(nativePtr)
            nativePtr = 0
            provide().removeSession(sessionId)
            (this as Object).notifyAll()
        }
    }

    private external fun initNative(
            configPath: String?,
            history: List<String>?,
            mergedConfigStr: String?,
            configJsonStr: String?
    ): Long

    private external fun submitNative(
            instanceId: Long,
            input: String,
            keepHistory: Boolean,
            listener: GenerateProgressListener
    ): HashMap<String, Any>

    private external fun resetNative(instanceId: Long)

    private external fun getDebugInfoNative(instanceId: Long): String

    private external fun releaseNative(instanceId: Long)

    private external fun setWavformCallbackNative(
            instanceId: Long,
            listener: AudioDataListener?
    ): Boolean

    override fun setKeepHistory(keepHistory: Boolean) {
        this.keepHistory = keepHistory
    }

    override fun setEnableAudioOutput(enable: Boolean) {
        updateEnableAudioOutputNative(nativePtr, enable)
    }

    override val debugInfo
        get() = getDebugInfoNative(nativePtr) + "\n"


    fun setAudioDataListener(listener: AudioDataListener?) {
        synchronized(this) {
            if (nativePtr != 0L) {
                setWavformCallbackNative(nativePtr, listener)
            } else {
                Log.e(TAG, "nativePtr null")
            }
        }
    }

    fun updateMaxNewTokens(maxNewTokens: Int) {
        updateMaxNewTokensNative(nativePtr, maxNewTokens)
    }

    fun updateSystemPrompt(systemPrompt: String) {
        updateSystemPromptNative(nativePtr, systemPrompt)
    }

    override fun updateThinking(thinking: Boolean) {
        val loadedConfig = loadConfig(modelId)
        loadedConfig?.let {
            loadedConfig.jinja = Jinja(context = JinjaContext(enableThinking = thinking))
            ModelConfig.saveConfig(getExtraConfigFile(modelId), loadedConfig)
            updateConfig(Gson().toJson(loadedConfig))
        }
    }

    fun updateConfig(configJson: String) {
        Log.d(TAG, "updateConfig: $configJson")
        updateConfigNative(nativePtr, configJson)
    }

    private external fun updateEnableAudioOutputNative(llmPtr: Long, enable: Boolean)


    private external fun updateMaxNewTokensNative(llmPtr: Long, maxNewTokens: Int)

    private external fun updateSystemPromptNative(llmPtr: Long, systemPrompt: String)

    private external fun updateAssistantPromptNative(llmPtr: Long, assistantPrompt: String)

    private external fun updateConfigNative(llmPtr: Long, configJson: String)


    companion object {
        const val TAG: String = "LlmSession"
        var mockLatex: Boolean = false
        var mockLatexContent: String? = null

        init {
            System.loadLibrary("mnnllmapp")
        }
    }



    //New: public method supporting complete history messages
    fun submitFullHistory(
        history: List<Pair<String, String>>,
        progressListener: GenerateProgressListener
    ): HashMap<String, Any> {
        synchronized(this) {
            if (mockLatex) {
                Timber.d("MNN_DEBUG submitFullHistory intercepted by mockLatex")
                return submitMockLatexHistory(progressListener)
            }
            //Use Timber instead of Log
            Timber.d("MNN_DEBUG submitFullHistory with ${history.size} messages")
            //Type conversion: kotlin.Pair -> android.util.Pair
            val androidHistory = history.map { android.util.Pair(it.first, it.second) }
            //Call JNI method, remove unnecessary type conversion
            val result = submitFullHistoryNative(nativePtr, androidHistory, progressListener)
            generating = false
            return result
        }
    }

    private fun submitMockLatexHistory(progressListener: GenerateProgressListener): HashMap<String, Any> {
        val mockText = mockLatexContent ?: "Here is a math formula:\n\n\$E=mc^2$\n\nAnd a block formula:\n\n\$\$a^2 + b^2 = c^2\$\$\n\nEnd of mock."
        Thread {
            try {
                // Simulate streaming delay
                var index = 0
                val chunkSize = 3
                while (index < mockText.length) {
                    Thread.sleep(50)
                    val endIndex = Math.min(index + chunkSize, mockText.length)
                    val chunk = mockText.substring(index, endIndex)
                    if (progressListener.onProgress(chunk)) {
                        break
                    }
                    index = endIndex
                }
                progressListener.onProgress(null) // notify completion
            } catch (e: Exception) {
                Timber.e(e, "Mock generation failed")
            } finally {
                generating = false
            }
        }.start()
        val map = HashMap<String, Any>()
        map["success"] = true
        map["prompt_len"] = 10L
        map["decode_len"] = mockText.length.toLong()
        map["prefill_time"] = 100000L
        map["decode_time"] = 2000000L
        return map
    }
    private external fun submitFullHistoryNative(
        nativePtr: Long,
        history: List<android.util.Pair<String, String>>,
        progressListener: GenerateProgressListener
    ): HashMap<String, Any>

    fun modelId(): String {
        //Create temporary variable to avoid modifying original modelId
        return modelId

    }

    fun getSystemPrompt(): String? {
        return getSystemPromptNative(nativePtr)
    }

    private external fun getSystemPromptNative(llmPtr: Long): String?

    private external fun dumpConfigNative(llmPtr: Long): String

    fun dumpConfig(): String {
        return if (nativePtr != 0L) {
            dumpConfigNative(nativePtr)
        } else {
            "{}"
        }
    }

    // Helper function to get current memory usage in MB
    private fun getCurrentMemoryUsageMB(context: Context): Long {
        val runtime = Runtime.getRuntime()
        val usedMemoryBytes = runtime.totalMemory() - runtime.freeMemory()
        return usedMemoryBytes / (1024 * 1024) // Convert to MB
    }
    
    // Helper function to get total memory info
    private fun getMemoryInfo(context: Context): Pair<Long, Long> {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memoryInfo)
        
        val runtime = Runtime.getRuntime()
        val usedMemoryMB = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)
        val availMemoryMB = memoryInfo.availMem / (1024 * 1024)
        
        return Pair(usedMemoryMB, availMemoryMB)
    }

    // Official benchmark functionality following llm_bench.cpp approach
    fun runBenchmark(
        context: Context,
        commandParams: com.alibaba.mnnllm.android.benchmark.CommandParameters,
        testInstance: com.alibaba.mnnllm.android.benchmark.TestInstance,
        callback: com.alibaba.mnnllm.android.benchmark.BenchmarkCallback
    ): com.alibaba.mnnllm.android.benchmark.BenchmarkResult {
        // Use coroutine instead of Thread for better lifecycle management
        return try {
            // Run the actual benchmark in C++ following llm_bench.cpp structure
            runBenchmarkNative(
                nativePtr, 
                commandParams.backend,
                commandParams.threads,
                commandParams.useMmap,
                commandParams.power,
                commandParams.precision,
                commandParams.memory,
                commandParams.dynamicOption,
                commandParams.nPrompt,
                commandParams.nGenerate,
                commandParams.nRepeat,
                commandParams.kvCache == "true",
                testInstance,
                callback
            )
        } catch (e: Exception) {
            com.alibaba.mnnllm.android.benchmark.BenchmarkResult(
                testInstance = testInstance,
                success = false,
                errorMessage = "benchmark failed: ${e.message}"
            )
        }
    }

    // C++ implementation following llm_bench.cpp approach
    private external fun runBenchmarkNative(
        nativePtr: Long,
        backend: Int,
        threads: Int,
        useMmap: Boolean,
        power: Int,
        precision: Int,
        memory: Int,
        dynamicOption: Int,
        nPrompt: Int,
        nGenerate: Int,
        nRepeat: Int,
        kvCache: Boolean,
        testInstance: com.alibaba.mnnllm.android.benchmark.TestInstance,
        callback: com.alibaba.mnnllm.android.benchmark.BenchmarkCallback
    ): com.alibaba.mnnllm.android.benchmark.BenchmarkResult

}
