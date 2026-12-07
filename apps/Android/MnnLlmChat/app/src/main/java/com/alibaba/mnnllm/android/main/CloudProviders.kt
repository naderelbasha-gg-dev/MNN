package com.alibaba.mnnllm.android.main

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Cloud provider list ported from the GG line (cloudchat.py, v0.100). Endpoints were read from each
 * provider's own docs on 2026-11-28 and have NOT been tested live. Prices are not verified.
 * Only the user's own key is used. Nothing is sent until he taps Send.
 */
data class CloudProvider(
    val id: String, val label: String, val url: String, val model: String,
    val fallback: List<String> = emptyList(), val paid: Boolean = true, val custom: Boolean = false,
    val priceUrl: String = "", val keyUrl: String = "", val experimental: Boolean = false
) {
    val host: String get() = runCatching { URL(url).host }.getOrDefault("")
    val notice: String get() = when {
        custom -> "This is a provider you chose (an OpenAI-style URL). The app does not know its price or terms. Your question goes to that URL over your internet. Do not send client data."
        paid -> "This provider is paid or may bill by use (the app has not verified the price). Your question goes to $label over your internet. Do not send client data."
        id == "gemini" -> "Your question goes to Google (Gemini). Their official pricing page says free-tier content is used to improve Google products, so ask general questions only."
        id == "openrouter" -> "Your question goes to OpenRouter and then to a free model provider that may log it or train on it. Free limit: 50 requests a day. Ask general questions only."
        else -> "Your question goes to $label over your internet. The app has not verified its data terms, so ask general questions only."
    }
}

object CloudProviders {
    val all: List<CloudProvider> = listOf(
        CloudProvider("groq", "Groq", "https://api.groq.com/openai/v1/chat/completions", "openai/gpt-oss-120b",
            listOf("qwen/qwen3.8-27b", "openai/gpt-oss-20b"), paid = false,
            keyUrl = "https://console.groq.com/keys", priceUrl = "https://console.groq.com/docs/rate-limits"),
        CloudProvider("gemini", "Gemini", "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions", "gemini-3.8-flash",
            listOf("gemini-3.6-flash"), paid = false,
            keyUrl = "https://aistudio.google.com/apikey", priceUrl = "https://ai.google.dev/gemini-api/docs/pricing"),
        CloudProvider("openrouter", "OpenRouter", "https://openrouter.ai/api/v1/chat/completions", "openrouter/free", paid = false,
            keyUrl = "https://openrouter.ai/keys", priceUrl = "https://openrouter.ai/docs/api-reference/limits"),
        CloudProvider("openai", "OpenAI", "https://api.openai.com/v1/chat/completions", "",
            priceUrl = "https://platform.openai.com/docs/pricing", keyUrl = "https://platform.openai.com/api-keys"),
        CloudProvider("deepseek", "DeepSeek", "https://api.deepseek.com/chat/completions", "deepseek-flash",
            priceUrl = "https://api-docs.deepseek.com/quick_start/pricing", keyUrl = "https://platform.deepseek.com/api_keys"),
        CloudProvider("together", "Together", "https://api.together.ai/v1/chat/completions", "",
            priceUrl = "https://www.together.ai/pricing", keyUrl = "https://api.together.ai/settings/api-keys"),
        CloudProvider("fireworks", "Fireworks", "https://api.fireworks.ai/inference/v1/chat/completions", "",
            priceUrl = "https://fireworks.ai/pricing", keyUrl = "https://fireworks.ai"),
        CloudProvider("xai", "xAI", "https://api.x.ai/v1/chat/completions", "",
            priceUrl = "https://docs.x.ai/docs/models", keyUrl = "https://console.x.ai"),
        CloudProvider("cerebras", "Cerebras", "https://api.cerebras.ai/v1/chat/completions", "",
            priceUrl = "https://www.cerebras.ai/pricing", keyUrl = "https://cloud.cerebras.ai"),
        CloudProvider("meta", "Meta (Muse) - experimental", "https://api.meta.ai/v1/chat/completions", "muse-spark-1.3",
            priceUrl = "https://dev.meta.ai/docs/", keyUrl = "https://dev.meta.ai/docs/", experimental = true),
        CloudProvider("kimi", "Kimi (Moonshot) - experimental", "https://api.moonshot.ai/v1/chat/completions", "kimi-k3.1-pro",
            priceUrl = "https://platform.kimi.ai/docs/api/chat", keyUrl = "https://platform.kimi.ai/docs/api/chat", experimental = true),
        CloudProvider("mistral", "Mistral", "https://api.mistral.ai/v1/chat/completions", "mistral-small-latest",
            priceUrl = "https://docs.mistral.ai/api/endpoint/chat", keyUrl = "https://docs.mistral.ai/inference/quickstarts/send-your-first-request"),
        CloudProvider("nvidia", "NVIDIA NIM", "https://integrate.api.nvidia.com/v1/chat/completions", "",
            priceUrl = "https://build.nvidia.com/llms.txt", keyUrl = "https://build.nvidia.com/settings"),
        CloudProvider("sambanova", "SambaNova", "https://api.sambanova.ai/v1/chat/completions", "",
            priceUrl = "https://docs.sambanova.ai/docs/en/get-started/api-keys-urls", keyUrl = "https://docs.sambanova.ai/docs/en/get-started/api-keys-urls"),
        CloudProvider("zhipu", "Zhipu Z.AI (GLM)", "https://api.z.ai/api/paas/v4/chat/completions", "glm-5.3",
            priceUrl = "https://docs.z.ai/devpack/notice/api-key-management", keyUrl = "https://docs.z.ai/guides/develop/http/introduction"),
        CloudProvider("baidu", "Baidu Qianfan (ERNIE)", "https://qianfan.baidubce.com/v2/chat/completions", "ernie-3.5-8k",
            priceUrl = "https://aca.bce.baidu.com/doc/qianfan/s/rmh4stn9m", keyUrl = "https://console.bce.baidu.com/iam/#/iam/apikey/list"),
        CloudProvider("anthropic", "Anthropic Claude - experimental", "https://api.anthropic.com/v1/chat/completions", "claude-sonnet-4-6",
            priceUrl = "https://platform.claude.com/docs/en/cli-sdks-libraries/libraries/openai-sdk",
            keyUrl = "https://platform.claude.com/docs/en/cli-sdks-libraries/libraries/openai-sdk", experimental = true),
        CloudProvider("cohere", "Cohere - experimental", "https://api.cohere.ai/compatibility/v1/chat/completions", "command-a-plus-05-2026",
            priceUrl = "https://docs.cohere.com/docs/compatibility-api", keyUrl = "https://docs.cohere.com/docs/compatibility-api", experimental = true),
        CloudProvider("alibaba", "Alibaba Qwen Cloud (Singapore) - experimental", "https://dashscope-intl.aliyuncs.com/compatible-mode/v1/chat/completions", "qwen-plus",
            priceUrl = "https://www.alibabacloud.com/help/en/model-studio/base-url", keyUrl = "https://www.alibabacloud.com/help/en/model-studio/get-api-key", experimental = true),
        CloudProvider("blackbox", "Blackbox AI (pay per use, Enterprise)", "https://enterprise.blackbox.ai/chat/completions", "blackboxai/blackbox-pro",
            priceUrl = "https://www.blackbox.ai/pricing", keyUrl = "https://docs.blackbox.ai/api-reference/authentication"),
        CloudProvider("huggingface", "Hugging Face Inference Providers", "https://router.huggingface.co/v1/chat/completions", "",
            priceUrl = "https://huggingface.co/docs/inference-providers/pricing", keyUrl = "https://huggingface.co/settings/tokens"),
        CloudProvider("custom", "Custom (OpenAI-compatible URL)", "", "", custom = true)
    )

    fun byId(id: String): CloudProvider = all.firstOrNull { it.id == id } ?: all[0]

    private val EMAIL = Regex("[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}", RegexOption.IGNORE_CASE)
    private val IP4 = Regex("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b")
    private val LONGNUM = Regex("(?:\\d[\\s-]?){8,}")
    private val CRED = Regex("[a-z]+://[^\\s/@]+:[^\\s/@]+@", RegexOption.IGNORE_CASE)

    /** Same tripwire as GG's data wall (generic part): blocks e-mails, IPs, long numbers, credentials in URLs. Returns the reason or null. */
    fun wallReason(q: String): String? {
        val t = q.map { c -> if (c in '\u0660'..'\u0669') ('0' + (c - '\u0660')) else if (c in '\u06F0'..'\u06F9') ('0' + (c - '\u06F0')) else c }.joinToString("")
        return when {
            CRED.containsMatchIn(t) -> "credentials in a URL"
            EMAIL.containsMatchIn(t) -> "an e-mail address"
            IP4.containsMatchIn(t) -> "an IP address"
            LONGNUM.containsMatchIn(t) -> "a long number"
            else -> null
        }
    }

    // ---- storage: settings in SharedPreferences, key encrypted with an Android Keystore AES key ----
    private fun prefs(c: Context) = c.getSharedPreferences("cloud_providers", Context.MODE_PRIVATE)
    private fun secret(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("cloud_key_wrap", null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(KeyGenParameterSpec.Builder("cloud_key_wrap", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return g.generateKey()
    }
    private fun enc(s: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, secret())
        return Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(c.doFinal(s.toByteArray()), Base64.NO_WRAP)
    }
    private fun dec(s: String): String? = runCatching {
        val (iv, ct) = s.split(":"); val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        String(c.doFinal(Base64.decode(ct, Base64.NO_WRAP)))
    }.getOrNull()

    fun saveKey(c: Context, id: String, key: String) { prefs(c).edit().putString("key_$id", enc(key)).apply() }
    fun loadKey(c: Context, id: String): String? = prefs(c).getString("key_$id", null)?.let { dec(it) }
    fun hasKey(c: Context, id: String) = prefs(c).contains("key_$id")
    fun clear(c: Context, id: String) { prefs(c).edit().remove("key_$id").remove("accepted_$id").remove("paid_$id").apply() }
    fun model(c: Context, id: String): String = prefs(c).getString("model_$id", null) ?: byId(id).model
    fun setModel(c: Context, id: String, m: String) { prefs(c).edit().putString("model_$id", m).apply() }
    fun customUrl(c: Context): String = prefs(c).getString("custom_url", "") ?: ""
    fun setCustomUrl(c: Context, u: String) { prefs(c).edit().putString("custom_url", u).apply() }
    fun accepted(c: Context, id: String) = prefs(c).getBoolean("accepted_$id", false)
    fun setAccepted(c: Context, id: String, v: Boolean) { prefs(c).edit().putBoolean("accepted_$id", v).apply() }
    fun paidOk(c: Context, id: String) = !byId(id).paid || prefs(c).getBoolean("paid_$id", false)
    fun setPaidOk(c: Context, id: String, v: Boolean) { prefs(c).edit().putBoolean("paid_$id", v).apply() }
    /**
     * GG: cloud chat is on only when he flipped the switch in the chat menu himself.
     * A saved key and an accepted notice do not turn it on; local stays the default path.
     */
    fun chatOn(c: Context): Boolean = prefs(c).getBoolean("chat_cloud", false)

    fun selected(c: Context): String = prefs(c).getString("selected", "groq") ?: "groq"
    fun select(c: Context, id: String) { prefs(c).edit().putString("selected", id).apply() }

    /** One question, one answer. Blocking: call from a background thread. Returns text or an error line. */
    fun ask(c: Context, id: String, question: String, system: String): String {
        val p = byId(id)
        val key = loadKey(c, id) ?: return "No key saved for ${p.label}."
        if (!accepted(c, id)) return "Tick the data notice first."
        if (!paidOk(c, id)) return "${p.label} may bill you. Tick the cost box first."
        val url = if (p.custom) customUrl(c) else p.url
        if (!url.startsWith("https://")) return "Needs an https URL."
        val model = model(c, id)
        if (model.isBlank()) return "Type the model name from the provider's page."
        wallReason(question)?.let { return "Nothing was sent. The question contains $it. Ask a general question without names, addresses or numbers." }
        var last = "Request failed."
        for (m in listOf(model) + p.fallback.filter { it != model }) {
            try {
                val body = JSONObject().put("model", m).put("max_tokens", 700).put("messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", system))
                    .put(JSONObject().put("role", "user").put("content", question)))
                val cx = URL(url).openConnection() as HttpURLConnection
                cx.requestMethod = "POST"; cx.connectTimeout = 20000; cx.readTimeout = 60000; cx.doOutput = true
                cx.setRequestProperty("Content-Type", "application/json")
                cx.setRequestProperty("Authorization", "Bearer $key")
                cx.outputStream.use { it.write(body.toString().toByteArray()) }
                val code = cx.responseCode
                if (code in 200..299) {
                    val raw = cx.inputStream.bufferedReader().readText()
                    return JSONObject(raw).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content").take(4000)
                }
                last = if (code == 429) "Rate limit reached at ${p.label}. The app does not continue or pay on its own." else "${p.label} answered HTTP $code."
                if (code != 429 && code != 404) return last
            } catch (e: Exception) {
                return "Request failed: ${e.javaClass.simpleName}. The result is unknown."
            }
        }
        return last
    }
}
