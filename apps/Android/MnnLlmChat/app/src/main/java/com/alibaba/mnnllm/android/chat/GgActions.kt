// GG action tags in assistant replies: parse, strip and render as tap-to-open buttons.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.chat

import android.content.Intent
import android.graphics.Color
import android.os.Environment
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import com.alibaba.mnnllm.android.main.BrainSetupActivity
import com.alibaba.mnnllm.android.main.DeviceCheckActivity
import com.alibaba.mnnllm.android.main.GgApiRunActivity
import com.alibaba.mnnllm.android.main.GgApisActivity
import com.alibaba.mnnllm.android.main.GgBridgeActivity
import com.alibaba.mnnllm.android.main.GgAgentsActivity
import com.alibaba.mnnllm.android.main.GgMemoryActivity
import com.alibaba.mnnllm.android.main.GgSecurityActivity
import com.alibaba.mnnllm.android.main.GgSocialActivity
import com.alibaba.mnnllm.android.main.LeakCheckActivity
import com.alibaba.mnnllm.android.main.NotesSearchActivity
import com.alibaba.mnnllm.android.main.PageReaderActivity
import com.alibaba.mnnllm.android.main.RadarActivity
import com.alibaba.mnnllm.android.main.TermuxHelperActivity
import com.alibaba.mnnllm.android.main.GgTasksActivity
import com.alibaba.mnnllm.android.main.TermuxNeedsActivity
import com.google.android.material.button.MaterialButton
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * When GG's reply contains a tag like [[ACTION:LEAK_CHECK]], the tag text is hidden
 * from the message and a gold button appears under it. The button only opens the
 * tool's screen; nothing runs by itself, so every action stays on Nader's tap.
 */
object GgActions {

    private val gold = Color.parseColor("#D4AF37")

    data class GgAction(val tag: String, val label: String, val target: Class<*>)

    private val ACTIONS = listOf(
        GgAction("BRAIN", "تحميل المخ", BrainSetupActivity::class.java),
        GgAction("LEAK_CHECK", "فحص التسريبات", LeakCheckActivity::class.java),
        GgAction("RADAR", "الرادار", RadarActivity::class.java),
        GgAction("TERMUX", "أوامر تيرمكس", TermuxHelperActivity::class.java),
        GgAction("NEEDS", "أدوات الأمان", TermuxNeedsActivity::class.java),
        GgAction("PAGE_READER", "قارئ الصفحات", PageReaderActivity::class.java),
        GgAction("NOTES", "الملاحظات", NotesSearchActivity::class.java),
        GgAction("DEVICE", "فحص الجهاز", DeviceCheckActivity::class.java),
        GgAction("MEMORY", "ذاكرة جي جي", GgMemoryActivity::class.java),
        GgAction("AGENTS", "وكلاء جي جي", GgAgentsActivity::class.java),
        GgAction("SOCIAL", "وكيل السوشيال", GgSocialActivity::class.java),
        GgAction("SECURITY", "فحص الأمان", GgSecurityActivity::class.java),
        GgAction("TASKS", "مهام جي جي", GgTasksActivity::class.java),
        GgAction("APIS", "واجهات API", GgApisActivity::class.java)
    )

    private val TAG_REGEX = Regex("\\[\\[ACTION:([A-Z_]+)]]")
    private val REMEMBER_REGEX = Regex("\\[\\[REMEMBER:([^]=]+)=([^]]+)]]")
    private val CMD_REGEX = Regex("\\[\\[CMD:([^]]+)]]")
    private val RUN_REGEX = Regex("\\[\\[RUN:([^]]+)]]")
    private val TASK_REGEX = Regex("\\[\\[TASK:([^]]+)]]")
    private val WEB_REGEX = Regex("\\[\\[WEB:([^]]+)]]")
    private val API_REGEX = Regex("\\[\\[API:([^]|]+)\\|([A-Za-z]+)\\|([^]|]*)\\|([^]]*)]]")

    data class GgApiCall(val name: String, val method: String, val path: String, val body: String)

    fun parseTask(text: String?): List<String> {
        if (text.isNullOrEmpty()) return emptyList()
        return TASK_REGEX.findAll(text)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(3)
            .toList()
    }

    fun parseWeb(text: String?): List<String> {
        if (text.isNullOrEmpty()) return emptyList()
        return WEB_REGEX.findAll(text)
            .map { it.groupValues[1].trim() }
            .filter { it.startsWith("http://") || it.startsWith("https://") }
            .distinct()
            .take(1)
            .toList()
    }

    fun parseApi(text: String?): List<GgApiCall> {
        if (text.isNullOrEmpty()) return emptyList()
        return API_REGEX.findAll(text)
            .map { m ->
                GgApiCall(
                    m.groupValues[1].trim(),
                    m.groupValues[2].trim().uppercase(),
                    m.groupValues[3].trim(),
                    m.groupValues[4].trim().take(2000)
                )
            }
            .filter { it.name.isNotEmpty() }
            .distinctBy { it.name + it.method + it.path + it.body }
            .take(1)
            .toList()
    }

    fun parseCmd(text: String?): List<String> {
        if (text.isNullOrEmpty()) return emptyList()
        return CMD_REGEX.findAll(text)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(1)
            .toList()
    }

    /**
     * Named safe actions. Each one is a separate step with its own card, so a plan of three steps
     * is three taps, and nothing runs until the matching card is confirmed.
     */
    fun parseRun(text: String?): List<String> {
        if (text.isNullOrEmpty()) return emptyList()
        return RUN_REGEX.findAll(text)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(3)
            .toList()
    }

    fun parseRemember(text: String?): List<Pair<String, String>> {
        if (text.isNullOrEmpty()) return emptyList()
        return REMEMBER_REGEX.findAll(text)
            .map { m -> m.groupValues[1].trim() to m.groupValues[2].trim() }
            .filter { it.first.isNotEmpty() && it.second.isNotEmpty() }
            .distinct()
            .toList()
    }

    fun parse(text: String?): List<GgAction> {
        if (text.isNullOrEmpty()) return emptyList()
        return TAG_REGEX.findAll(text)
            .mapNotNull { m -> ACTIONS.firstOrNull { it.tag == m.groupValues[1] } }
            .distinctBy { it.tag }
            .toList()
    }

    /** Remove the action and remember tags so they never show as raw text in the message. */
    fun stripTags(text: String?): String {
        if (text.isNullOrEmpty()) return ""
        val t0 = GgTools.tagRegex().replace(text, "")
        return API_REGEX.replace(
            WEB_REGEX.replace(
                TASK_REGEX.replace(
                    RUN_REGEX.replace(
                        CMD_REGEX.replace(REMEMBER_REGEX.replace(TAG_REGEX.replace(t0, ""), ""), ""), ""),
                    ""),
                ""),
            "").trim()
    }

    /** Rebuild the GG action and remember buttons under an assistant message. */
    fun bind(container: LinearLayout, text: String?, loading: Boolean) {
        container.removeAllViews()
        val actions = if (loading) emptyList() else parse(text)
        val remembers = if (loading) emptyList() else parseRemember(text)
        val cmds = if (loading) emptyList() else parseCmd(text)
        val runs = if (loading) emptyList() else parseRun(text)
        val tasks = if (loading) emptyList() else parseTask(text)
        val webs = if (loading) emptyList() else parseWeb(text)
        val apis = if (loading) emptyList() else parseApi(text)
        val gtools = if (loading) emptyList() else GgTools.parseTags(text)
        val plain = if (loading) "" else stripTags(text)
        val replyTools = !loading && plain.isNotBlank()
        container.visibility = if (actions.isEmpty() && remembers.isEmpty() && cmds.isEmpty()
            && runs.isEmpty() && tasks.isEmpty() && webs.isEmpty() && apis.isEmpty()
            && gtools.isEmpty() && !replyTools) View.GONE else View.VISIBLE
        val ctx = container.context
        for (action in actions) {
            val b = MaterialButton(ctx)
            b.text = action.label
            b.isAllCaps = false
            b.setBackgroundColor(gold)
            b.setTextColor(Color.BLACK)
            b.setOnClickListener {
                try {
                    val i = Intent(ctx, action.target)
                    // Opened from a GG button: the tap is the approval, so tools that
                    // support it start their check right away.
                    i.putExtra("gg_autorun", true)
                    ctx.startActivity(i)
                } catch (e: Exception) {
                    Toast.makeText(ctx, "Could not open: ${e.javaClass.simpleName}", Toast.LENGTH_SHORT).show()
                }
            }
            container.addView(b)
        }
        for ((key, value) in remembers) {
            val b = MaterialButton(ctx)
            b.text = "احفظ في الذاكرة: $key"
            b.isAllCaps = false
            b.setBackgroundColor(gold)
            b.setTextColor(Color.BLACK)
            b.setOnClickListener {
                GgMemory.put(ctx, key, value)
                b.isEnabled = false
                b.text = "اتحفظت ✓"
                Toast.makeText(ctx, "اتحفظت في ذاكرة جي جي", Toast.LENGTH_SHORT).show()
            }
            container.addView(b)
        }
        for (cmd in cmds) {
            val b = MaterialButton(ctx)
            b.text = "نفّذ: $cmd"
            b.isAllCaps = false
            b.setBackgroundColor(gold)
            b.setTextColor(Color.BLACK)
            b.setOnClickListener {
                val hook = GgCmdRunner.buttonHook
                if (hook != null) {
                    hook(cmd)
                    return@setOnClickListener
                }
                try {
                    val i = Intent(ctx, TermuxHelperActivity::class.java)
                    // His tap on this button is the approval to run the command
                    // once, in Termux, through the helper's own blocklist.
                    i.putExtra("gg_cmd", cmd)
                    i.putExtra("gg_autorun", true)
                    ctx.startActivity(i)
                } catch (e: Exception) {
                    Toast.makeText(ctx, "Could not open: ${e.javaClass.simpleName}", Toast.LENGTH_SHORT).show()
                }
            }
            container.addView(b)
        }
        for ((stepIndex, body) in runs.withIndex()) {
            val built = GgBridgeRegistry.parseProposal(body)
            val b = MaterialButton(ctx)
            b.text = when (built) {
                is GgBridgeRegistry.Result.Ok ->
                    if (runs.size > 1) "خطوة ${stepIndex + 1}: ${built.action.label}"
                    else "راجع وشغّل: ${built.action.label}"
                is GgBridgeRegistry.Result.Err -> "أمر مرفوض: " + built.message
            }
            b.isAllCaps = false
            b.setBackgroundColor(gold)
            b.setTextColor(Color.BLACK)
            if (built is GgBridgeRegistry.Result.Err) {
                // Nothing to run: the reason is on the button, and it stays disabled.
                b.isEnabled = false
            } else {
                b.setOnClickListener {
                    val hook = GgBridgeRunner.buttonHook
                    if (hook != null) {
                        hook(body)
                        return@setOnClickListener
                    }
                    try {
                        val i = Intent(ctx, GgBridgeActivity::class.java)
                        i.putExtra("gg_bridge_body", body)
                        ctx.startActivity(i)
                    } catch (e: Exception) {
                        Toast.makeText(ctx, "Could not open: ${e.javaClass.simpleName}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            container.addView(b)
        }
        for (task in tasks) {
            val b = MaterialButton(ctx)
            b.text = "احفظ المهمة: $task"
            b.isAllCaps = false
            b.setBackgroundColor(gold)
            b.setTextColor(Color.BLACK)
            b.setOnClickListener {
                GgTasks.add(ctx, task)
                b.isEnabled = false
                b.text = "اتحفظت ✓"
                Toast.makeText(ctx, "اتحفظت في مهام جي جي", Toast.LENGTH_SHORT).show()
            }
            container.addView(b)
        }
        for (url in webs) {
            val b = MaterialButton(ctx)
            b.text = "اقرأ الصفحة"
            b.isAllCaps = false
            b.setBackgroundColor(gold)
            b.setTextColor(Color.BLACK)
            b.setOnClickListener {
                try {
                    val i = Intent(ctx, PageReaderActivity::class.java)
                    // The tap is the approval: open the reader with the page filled in.
                    i.putExtra("gg_url", url)
                    i.putExtra("gg_autorun", true)
                    ctx.startActivity(i)
                } catch (e: Exception) {
                    Toast.makeText(ctx, "Could not open: ${e.javaClass.simpleName}", Toast.LENGTH_SHORT).show()
                }
            }
            container.addView(b)
        }
        for (call in apis) {
            val b = MaterialButton(ctx)
            b.text = "نفّذ طلب API: " + call.name
            b.isAllCaps = false
            b.setBackgroundColor(gold)
            b.setTextColor(Color.BLACK)
            b.setOnClickListener {
                try {
                    val i = Intent(ctx, GgApiRunActivity::class.java)
                    // The tap is the approval: run the planned request once.
                    i.putExtra("gg_api_name", call.name)
                    i.putExtra("gg_api_method", call.method)
                    i.putExtra("gg_api_path", call.path)
                    i.putExtra("gg_api_body", call.body)
                    i.putExtra("gg_autorun", true)
                    ctx.startActivity(i)
                } catch (e: Exception) {
                    Toast.makeText(ctx, "Could not open: ${e.javaClass.simpleName}", Toast.LENGTH_SHORT).show()
                }
            }
            container.addView(b)
        }
        for (tc in gtools) {
            val b = MaterialButton(ctx)
            b.text = if (tc.tool == "CLOUD") {
                val dest = if (com.alibaba.mnnllm.android.main.GgServer.linked(ctx)) "سيرفرك " + com.alibaba.mnnllm.android.main.GgServer.url(ctx)
                    else "الكلاود: " + com.alibaba.mnnllm.android.main.CloudProviders.byId(com.alibaba.mnnllm.android.main.CloudProviders.selected(ctx)).label
                "ابعت ده بس لـ " + dest + " (مفيش حاجة بتتبعت غير بالضغط):\n" + tc.arg
            } else "نفّذ: " + GgTools.label(tc)
            b.isAllCaps = false
            b.setBackgroundColor(gold)
            b.setTextColor(Color.BLACK)
            b.setOnClickListener {
                val hook = GgTools.buttonHook
                if (hook != null) {
                    hook(tc.tool, tc.arg)
                } else {
                    Toast.makeText(ctx, "افتح الشات الأول", Toast.LENGTH_SHORT).show()
                }
            }
            container.addView(b)
        }
        if (replyTools) {
            val hear = MaterialButton(ctx)
            hear.text = "اسمع الرد"
            hear.isAllCaps = false
            hear.setBackgroundColor(Color.parseColor("#1C1A14"))
            hear.setTextColor(gold)
            hear.setOnClickListener { GgSpeaker.speak(ctx, plain) }
            container.addView(hear)
            val save = MaterialButton(ctx)
            save.text = "احفظ الرد في ملف"
            save.isAllCaps = false
            save.setBackgroundColor(Color.parseColor("#1C1A14"))
            save.setTextColor(gold)
            save.setOnClickListener {
                save.isEnabled = false
                save.text = saveToFile(ctx, plain)
            }
            container.addView(save)
        }
    }

    /** Write the reply to a text file on the phone. Returns where it went. */
    private fun saveToFile(ctx: android.content.Context, text: String): String {
        return try {
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: ctx.filesDir
            val f = File(dir, "gg-reply-$stamp.txt")
            f.writeText(text)
            "اتحفظ في ملف ✓"
        } catch (e: Exception) {
            "مش قادر أحفظ الملف"
        }
    }
}
