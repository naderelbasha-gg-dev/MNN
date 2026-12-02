package com.alibaba.mnnllm.android.main

import com.alibaba.mnnllm.api.openai.di.ServiceLocator
import com.alibaba.mnnllm.android.llm.GenerateProgressListener
import com.alibaba.mnnllm.android.modelist.ModelListManager

/** Small helper to list downloaded local models and run one prompt with no chat history. Blocking: call off the UI thread. */
object LocalLlm {
    fun models(): List<Pair<String, String>> {
        val list = ModelListManager.getCurrentModels() ?: emptyList()
        return list.filter { it.downloadedModelInfo != null || it.isLocal }
            .mapNotNull { w -> w.modelItem.modelId?.let { id -> Pair(id, w.displayName) } }
            .filter { !it.second.contains("diffusion", true) && !it.second.contains("sana", true) }
    }

    /** Returns Pair(text, error). */
    fun run(modelId: String, prompt: String, onProgress: (String) -> Unit): Pair<String, String?> {
        val sb = StringBuilder()
        try {
            val controller = ServiceLocator.getLlmRuntimeController()
            val active = try { controller.getActiveModelId() } catch (e: Exception) { null }
            val res = controller.ensureSession(modelId = modelId, forceReload = false, useAppConfig = true, deferLoad = false)
            val session = res.session
            if (!res.success || session == null) return Pair("", "Could not load the model (" + (res.reason ?: "unknown") + ").")
            session.setKeepHistory(false)
            try {
                session.generate(prompt, HashMap<String, Any>(), object : GenerateProgressListener {
                    override fun onProgress(progress: String?): Boolean {
                        if (progress != null) { sb.append(progress); onProgress(sb.toString()) }
                        return false
                    }
                })
            } finally { session.setKeepHistory(true) }
        } catch (e: Throwable) {
            return Pair(sb.toString(), "Error: " + (e.message ?: e.javaClass.simpleName))
        }
        return Pair(sb.toString(), null)
    }
}
