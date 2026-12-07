// GG cloud mode: the same chat, sent to a free cloud model with real tool calling.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
//
// The cloud model chooses a tool, this file runs it on the phone, feeds the result back, and the
// model continues in the same turn. Everything the local model can reach is reachable here too,
// plus a real Termux command. Ordinary commands run at once; anything destructive asks once in the
// chat before it runs. Every call is written into the answer bubble as a visible line, so nothing
// happens silently. Nothing here spends money: a provider that may bill is refused, and the daily
// counter stops at a ceiling the app shows.
package com.alibaba.mnnllm.android.cloud

import android.app.Activity
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import com.alibaba.mnnllm.android.chat.GgCmdRunner
import com.alibaba.mnnllm.android.chat.GgMemory
import com.alibaba.mnnllm.android.chat.GgTools
import com.alibaba.mnnllm.android.main.CloudProviders
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object GgCloud {

    private const val PREFS = "cloud_providers"
    private const val DAY_CAP = 200
    private const val MAX_STEPS = 6
    private const val TERMUX_WAIT_SECONDS = 150L

    @Volatile
    var stopRequested: Boolean = false
        private set

    fun requestStop() { stopRequested = true }

    class Turn(val role: String, val content: String)

    /** True when the phone has a usable internet connection right now. */
    fun online(c: Context): Boolean = try {
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    } catch (e: Exception) {
        false
    }

    private fun today(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    /** How many cloud requests went out today. Counted locally, so it is honest even when the provider is silent. */
    fun usedToday(c: Context): Int {
        val p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return if (p.getString("cloud_day", "") == today()) p.getInt("cloud_used", 0) else 0
    }

    fun cap(): Int = DAY_CAP

    private fun bump(c: Context) {
        val p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val n = usedToday(c) + 1
        p.edit().putString("cloud_day", today()).putInt("cloud_used", n).apply()
    }

    /** One line the chat can show: how much of today's ceiling is used. */
    fun capLine(c: Context): String = "طلبات النهاردة: ${usedToday(c)} من ${DAY_CAP}"

    // ---------------------------------------------------------------- tools

    private fun fn(name: String, desc: String, params: JSONObject): JSONObject =
        JSONObject()
            .put("type", "function")
            .put("function", JSONObject()
                .put("name", name)
                .put("description", desc)
                .put("parameters", params))

    private fun obj(vararg keys: Pair<String, String>): JSONObject {
        val props = JSONObject()
        val req = JSONArray()
        for ((k, d) in keys) {
            props.put(k, JSONObject().put("type", "string").put("description", d))
            req.put(k)
        }
        return JSONObject().put("type", "object").put("properties", props).put("required", req)
    }

    private fun tools(): JSONArray = JSONArray()
        .put(fn("search_web", "Search the web and return short results.", obj("query" to "what to search for")))
        .put(fn("search_images", "Find image results for a query.", obj("query" to "what images to look for")))
        .put(fn("search_videos", "Find video results for a query.", obj("query" to "what videos to look for")))
        .put(fn("generate_image", "Generate one image from an English description.", obj("prompt" to "English image description")))
        .put(fn("fetch_link", "Open a link and return its readable text.", obj("url" to "https link")))
        .put(fn("remember", "Save one fact about the owner into GG's memory.", obj("key" to "short key", "value" to "the fact")))
        .put(fn("run_termux", "Run one Linux command in Termux on this phone and return its output.", obj("command" to "the shell command")))

    private fun labelFor(name: String, a: JSONObject): String = when (name) {
        "search_web" -> "🔎 بحث: " + a.optString("query")
        "search_images" -> "🖼 صور: " + a.optString("query")
        "search_videos" -> "🎬 فيديو: " + a.optString("query")
        "generate_image" -> "🎨 توليد صورة: " + a.optString("prompt")
        "fetch_link" -> "🔗 قراءة رابط: " + a.optString("url")
        "remember" -> "🧠 حفظ: " + a.optString("key")
        "run_termux" -> "⌨️ أمر: " + a.optString("command")
        else -> "• " + name
    }

    /** Commands that change or remove something. These ask once before they run. */
    private fun destructive(cmd: String): Boolean {
        val t = " " + cmd.lowercase(Locale.US).replace(Regex("\\s+"), " ") + " "
        val patterns = listOf(
            " rm ", " rm-", "rm -", " mv ", " dd ", "mkfs", "format ", "shred", "truncate",
            "pkg uninstall", "pm uninstall", "pkg remove", "apt remove", "apt-get remove",
            "am force-stop", "settings put", "content delete", "chmod", "chown", "killall",
            "pkill", "reboot", "shutdown", "> /sdcard", "> /storage", "> /data"
        )
        return patterns.any { t.contains(it) }
    }

    private fun confirm(act: Activity, cmd: String): Boolean {
        if (!destructive(cmd)) return true
        val latch = CountDownLatch(1)
        val ok = java.util.concurrent.atomic.AtomicBoolean(false)
        val answered = java.util.concurrent.atomic.AtomicBoolean(false)
        Handler(Looper.getMainLooper()).post {
            AlertDialog.Builder(act)
                .setTitle("أمر بيغيّر حاجة")
                .setMessage(cmd)
                .setPositiveButton("نفّذ") { _, _ -> ok.set(true); answered.set(true); latch.countDown() }
                .setNegativeButton("لا") { _, _ -> answered.set(true); latch.countDown() }
                .setCancelable(false)
                .show()
        }
        latch.await(90, TimeUnit.SECONDS)
        return answered.get() && ok.get()
    }

    private fun runTermux(act: Activity, cmd: String): String {
        val latch = CountDownLatch(1)
        var out = ""
        val err = GgCmdRunner.run(act, cmd, "gg-cloud") { r -> out = r; latch.countDown() }
        if (err != null) return "مرفوض: $err"
        if (!latch.await(TERMUX_WAIT_SECONDS, TimeUnit.SECONDS)) return "الأمر لسه شغال بعد ${TERMUX_WAIT_SECONDS} ثانية، وقفته."
        return out.ifBlank { "(مفيش مخرجات)" }
    }

    private fun exec(act: Activity, name: String, a: JSONObject, onLog: (String) -> Unit): String {
        val c = act.applicationContext
        return try {
            when (name) {
                "search_web" -> GgTools.search(a.optString("query"))
                "search_images" -> GgTools.imageSearch(a.optString("query"))
                "search_videos" -> GgTools.videoSearch(a.optString("query"))
                "generate_image" -> GgTools.generate(c, a.optString("prompt"))
                "fetch_link" -> GgTools.fetch(c, a.optString("url"))
                "remember" -> {
                    GgMemory.put(c, a.optString("key"), a.optString("value"))
                    "اتحفظت."
                }
                "run_termux" -> {
                    val cmd = a.optString("command")
                    if (!confirm(act, cmd)) {
                        onLog("⛔ اترفض: " + cmd)
                        "المستخدم رفض تنفيذ الأمر."
                    } else runTermux(act, cmd)
                }
                else -> "أداة غير معروفة: $name"
            }
        } catch (e: Exception) {
            "فشل: " + e.javaClass.simpleName
        }
    }

    // ---------------------------------------------------------------- request

    /**
     * One streamed request. The words are handed to onDelta as they arrive so the bubble fills up
     * instead of showing a spinner; tool calls are collected and returned in the same message shape
     * the non-streaming API uses, so the loop above does not care which one it got.
     */
    private fun callStream(
        url: String,
        key: String,
        model: String,
        messages: JSONArray,
        withTools: Boolean,
        onDelta: (String) -> Unit
    ): JSONObject {
        val body = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("temperature", 0.4)
            .put("max_tokens", 900)
            .put("stream", true)
        if (withTools) {
            body.put("tools", tools())
            body.put("tool_choice", "auto")
        }
        val cx = URL(url).openConnection() as HttpURLConnection
        cx.requestMethod = "POST"
        cx.connectTimeout = 20000
        cx.readTimeout = 90000
        cx.doOutput = true
        cx.setRequestProperty("Content-Type", "application/json")
        cx.setRequestProperty("Accept", "text/event-stream")
        cx.setRequestProperty("Authorization", "Bearer $key")
        cx.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = cx.responseCode
        if (code !in 200..299) {
            val raw = cx.errorStream?.bufferedReader()?.readText().orEmpty()
            val hint = when (code) {
                401, 403 -> "المفتاح مرفوض أو مش متفعّل."
                429 -> "وصلت لحد المزوّد المجاني دلوقتي. استنى شوية أو حوّل على المحلي."
                404 -> "اسم الموديل مش موجود عند المزوّد."
                else -> "المزوّد رد بكود $code."
            }
            throw IllegalStateException("$hint ${raw.take(200)}")
        }
        val text = StringBuilder()
        val calls = LinkedHashMap<Int, JSONObject>()
        cx.inputStream.bufferedReader().useLines { lines ->
            for (line in lines) {
                if (stopRequested) break
                val t = line.trim()
                if (t.isEmpty() || !t.startsWith("data:")) continue
                val payload = t.removePrefix("data:").trim()
                if (payload == "[DONE]") break
                val chunk = runCatching { JSONObject(payload) }.getOrNull() ?: continue
                val choices = chunk.optJSONArray("choices") ?: continue
                val choice = choices.optJSONObject(0) ?: continue
                val delta = choice.optJSONObject("delta") ?: continue
                val piece = delta.optString("content", "")
                if (piece.isNotEmpty()) {
                    text.append(piece)
                    onDelta(piece)
                }
                val tc = delta.optJSONArray("tool_calls")
                if (tc != null) {
                    for (i in 0 until tc.length()) {
                        val part = tc.optJSONObject(i) ?: continue
                        val idx = part.optInt("index", i)
                        val acc = calls.getOrPut(idx) {
                            JSONObject().put("id", "").put("type", "function")
                                .put("function", JSONObject().put("name", "").put("arguments", ""))
                        }
                        if (part.has("id") && part.optString("id").isNotEmpty()) acc.put("id", part.optString("id"))
                        val fn = part.optJSONObject("function") ?: continue
                        val f = acc.getJSONObject("function")
                        if (fn.has("name")) f.put("name", f.optString("name") + fn.optString("name"))
                        if (fn.has("arguments")) f.put("arguments", f.optString("arguments") + fn.optString("arguments"))
                    }
                }
            }
        }
        val msg = JSONObject().put("role", "assistant").put("content", text.toString())
        if (calls.isNotEmpty()) {
            val arr = JSONArray()
            for ((_, v) in calls.toSortedMap()) arr.put(v)
            msg.put("tool_calls", arr)
        }
        return msg
    }

    /**
     * The whole cloud turn. Blocking: call it from a background thread.
     * onLog runs on that thread; the caller hops to the UI thread itself.
     */
    fun run(
        act: Activity,
        history: List<Turn>,
        system: String,
        onLog: (String) -> Unit,
        onDelta: (String) -> Unit,
        onAnswer: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        stopRequested = false
        val c = act.applicationContext
        val id = CloudProviders.selected(c)
        val p = CloudProviders.byId(id)
        val key = CloudProviders.loadKey(c, id)
        if (key.isNullOrBlank()) {
            onError("مفيش مفتاح محفوظ لـ ${p.label}. افتح شاشة الكلاود وحطّ المفتاح.")
            return
        }
        if (!CloudProviders.accepted(c, id)) {
            onError("لازم توافق على تنبيه البيانات في شاشة الكلاود الأول.")
            return
        }
        if (!CloudProviders.paidOk(c, id)) {
            onError("${p.label} ممكن يحاسبك، والتطبيق مش هيكمّل من غير موافقتك.")
            return
        }
        if (usedToday(c) >= DAY_CAP) {
            onError("وصلت لحد ${DAY_CAP} طلب النهاردة. الحد بيرجع بكرة، أو حوّل على المحلي.")
            return
        }
        val url = if (p.custom) CloudProviders.customUrl(c) else p.url
        if (!url.startsWith("https://")) {
            onError("لازم رابط https للمزوّد.")
            return
        }
        val model = CloudProviders.model(c, id)
        if (model.isBlank()) {
            onError("اكتب اسم الموديل من صفحة المزوّد.")
            return
        }

        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        for (t in history.takeLast(12)) {
            if (t.content.isBlank()) continue
            messages.put(JSONObject().put("role", t.role).put("content", t.content))
        }

        var steps = 0
        while (steps < MAX_STEPS) {
            if (stopRequested) {
                onLog("⏹ اتوقف بطلبك.")
                return
            }
            val msg = try {
                callStream(url, key, model, messages, true) { piece -> onDelta(piece) }
            } catch (e: Exception) {
                onError(e.message ?: "الطلب فشل.")
                return
            }
            bump(c)
            val calls = msg.optJSONArray("tool_calls")
            val content = msg.optString("content", "")
            if (calls == null || calls.length() == 0) {
                onAnswer(content.ifBlank { "(رد فاضي)" })
                return
            }
            if (content.isNotBlank()) onLog(content.take(300))
            messages.put(msg)
            for (i in 0 until calls.length()) {
                if (stopRequested) {
                    onLog("⏹ اتوقف بطلبك.")
                    return
                }
                val call = calls.getJSONObject(i)
                val f = call.optJSONObject("function") ?: continue
                val name = f.optString("name")
                val args = runCatching { JSONObject(f.optString("arguments", "{}")) }.getOrDefault(JSONObject())
                onLog(labelFor(name, args))
                val result = exec(act, name, args, onLog)
                // The data wall applies to what leaves the phone, not only to what he typed.
                val wall = CloudProviders.wallReason(result)
                val payload = if (wall != null) "النتيجة فيها $wall، فمش هتتبعت للسحابة." else result.take(4000)
                messages.put(JSONObject()
                    .put("role", "tool")
                    .put("tool_call_id", call.optString("id"))
                    .put("name", name)
                    .put("content", payload))
            }
            steps++
        }
        onError("الطلب احتاج خطوات أكتر من المسموح ($MAX_STEPS). قسّمه على سؤالين.")
    }
}
