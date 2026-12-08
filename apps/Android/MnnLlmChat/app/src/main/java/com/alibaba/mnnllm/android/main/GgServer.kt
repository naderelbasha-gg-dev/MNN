package com.alibaba.mnnllm.android.main

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * His own server (Ollama, llama.cpp server, vLLM, LM Studio: anything with an OpenAI-style
 * /chat/completions). Base URL, model and optional key are his, stored on the phone.
 * Route: off = phone brain only (default), all = every chat message goes to the server,
 * heavy = long messages and code go to the server, short ones stay on the phone.
 * No content filter is added here. Plain http is allowed because home servers usually have no certificate.
 */
object GgServer {
    private const val KEY_ID = "ownserver"
    private fun p(c: Context) = c.getSharedPreferences("gg_server", Context.MODE_PRIVATE)
    fun url(c: Context): String = p(c).getString("url", "") ?: ""
    fun model(c: Context): String = p(c).getString("model", "") ?: ""
    fun route(c: Context): String = p(c).getString("route", "off") ?: "off"
    fun save(c: Context, url: String, model: String, route: String, key: String?) {
        p(c).edit().putString("url", url.trim()).putString("model", model.trim()).putString("route", route).apply()
        if (key != null && key.isNotBlank()) CloudProviders.saveKey(c, KEY_ID, key.trim())
    }
    fun setRoute(c: Context, r: String) { p(c).edit().putString("route", r).apply() }
    fun clearKey(c: Context) { CloudProviders.clear(c, KEY_ID) }
    fun hasKey(c: Context) = CloudProviders.hasKey(c, KEY_ID)

    fun linked(c: Context) = url(c).startsWith("http") && model(c).isNotBlank()

    private val CODE = Regex("```|\\bdef \\w+\\(|\\bfunction\\b|\\bclass \\w+|#include|import \\w+")

    /** True when this message should go to his server instead of the phone brain. */
    fun shouldUse(c: Context, text: String?): Boolean {
        if (text == null || !linked(c)) return false
        return when (route(c)) {
            "all" -> true
            "heavy" -> text.length > 300 || CODE.containsMatchIn(text)
            else -> false
        }
    }

    private fun endpoint(base: String): String {
        val b = base.trim().trimEnd('/')
        return if (b.endsWith("/chat/completions")) b else if (b.endsWith("/v1")) "$b/chat/completions" else "$b/v1/chat/completions"
    }

    private val history = ArrayList<Pair<String, String>>()

    /** Numbers from the last ask(): how long the server took and how many tokens it reported. Read after ask() returns. */
    @Volatile var lastMs: Long = 0L
    @Volatile var lastTokens: Int = 0

    /** Blocking. Call from a thread. Returns the answer or a plain error line. */
    @Synchronized
    fun ask(c: Context, question: String, system: String, keepHistory: Boolean = true): String {
        if (!linked(c)) return "Own server is not set. Open GG own server on the home screen."
        lastMs = 0L; lastTokens = 0
        val t0 = System.currentTimeMillis()
        return try {
            val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", system))
            if (keepHistory) for ((u, a) in history.takeLast(6)) {
                msgs.put(JSONObject().put("role", "user").put("content", u))
                msgs.put(JSONObject().put("role", "assistant").put("content", a))
            }
            msgs.put(JSONObject().put("role", "user").put("content", question))
            val body = JSONObject().put("model", model(c)).put("messages", msgs).put("stream", false)
            val (code, raw) = post(endpoint(url(c)), CloudProviders.loadKey(c, KEY_ID), body.toString())
            if (code !in 200..299) return "Your server answered HTTP $code. " + raw.take(300)
            val ans = JSONObject(raw).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
            if (keepHistory) { history.add(question to ans); while (history.size > 12) history.removeAt(0) }
            lastMs = System.currentTimeMillis() - t0
            lastTokens = runCatching {
                JSONObject(raw).optJSONObject("usage")?.optInt("completion_tokens", 0) ?: 0
            }.getOrDefault(0)
            ans
        } catch (e: Exception) {
            "Could not reach your server: ${e.javaClass.simpleName} ${e.message ?: ""}. Check the address, that the server is running, and that the phone is on the same network."
        }
    }

    private fun privateHost(h: String): Boolean {
        val a = java.net.InetAddress.getByName(h)
        if (a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress) return true
        val b = a.address
        // Tailscale range 100.64.0.0/10
        return b.size == 4 && (b[0].toInt() and 255) == 100 && (b[1].toInt() and 0xC0) == 64
    }

    /** https goes through the normal stack. Plain http (blocked by the app's network config) goes through a small socket client, only to private or Tailscale addresses. */
    private fun post(u: String, key: String?, body: String): Pair<Int, String> {
        val uri = URL(u)
        val bytes = body.toByteArray(Charsets.UTF_8)
        if (uri.protocol == "https") {
            val cx = uri.openConnection() as HttpURLConnection
            cx.requestMethod = "POST"; cx.connectTimeout = 15000; cx.readTimeout = 180000; cx.doOutput = true
            cx.setRequestProperty("Content-Type", "application/json")
            if (key != null) cx.setRequestProperty("Authorization", "Bearer $key")
            cx.outputStream.use { it.write(bytes) }
            val code = cx.responseCode
            val text = (if (code in 200..299) cx.inputStream else cx.errorStream)?.bufferedReader()?.readText() ?: ""
            return code to text
        }
        if (!privateHost(uri.host)) throw IllegalArgumentException("Plain http is only allowed for your own network (192.168.x.x, 10.x, 172.16-31.x, Tailscale 100.x). Use https for other addresses.")
        val port = if (uri.port > 0) uri.port else 80
        java.net.Socket().use { s ->
            s.connect(java.net.InetSocketAddress(uri.host, port), 15000)
            s.soTimeout = 180000
            val path = if (uri.file.isNullOrEmpty()) "/" else uri.file
            val head = StringBuilder("POST $path HTTP/1.1\r\nHost: ${uri.host}:$port\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\nAccept-Encoding: identity\r\n")
            if (key != null) head.append("Authorization: Bearer $key\r\n")
            head.append("\r\n")
            val os = s.getOutputStream()
            os.write(head.toString().toByteArray(Charsets.UTF_8)); os.write(bytes); os.flush()
            val all = s.getInputStream().readBytes()
            val sep = String(all, Charsets.ISO_8859_1).indexOf("\r\n\r\n")
            if (sep < 0) throw java.io.IOException("bad response")
            val hdr = String(all, 0, sep, Charsets.ISO_8859_1)
            val code = hdr.substringBefore("\r\n").split(" ").getOrNull(1)?.toIntOrNull() ?: 0
            var data = all.copyOfRange(sep + 4, all.size)
            if (hdr.contains("transfer-encoding: chunked", ignoreCase = true)) {
                val out = java.io.ByteArrayOutputStream()
                var i = 0
                while (i < data.size) {
                    var e = i
                    while (e + 1 < data.size && !(data[e] == '\r'.code.toByte() && data[e + 1] == '\n'.code.toByte())) e++
                    val n = String(data, i, e - i, Charsets.ISO_8859_1).substringBefore(";").trim().toInt(16)
                    if (n == 0) break
                    out.write(data, e + 2, n)
                    i = e + 2 + n + 2
                }
                data = out.toByteArray()
            }
            return code to String(data, Charsets.UTF_8)
        }
    }

    fun clearHistory() { history.clear() }
}
