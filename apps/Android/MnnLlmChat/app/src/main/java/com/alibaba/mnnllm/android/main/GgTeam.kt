package com.alibaba.mnnllm.android.main

import android.content.Context
import com.alibaba.mnnllm.android.chat.GgCmdRunner

/**
 * GG team: one manager that splits a request into parts, hands each part to a free model,
 * and joins the answers into one reply.
 *
 * Free sources only: Groq, Google AI Studio (Gemini) and the OpenRouter free tier.
 * DeepSeek and Qwen Cloud bill by use (or give a trial quota only), so the team never uses them;
 * they stay available on the Cloud provider screen for a single question if he ever wants them.
 *
 * Every cloud call goes through CloudProviders.ask, so the saved-key check, the data notice,
 * the cost check and the data wall all still apply. Nothing is sent without his tap.
 * If no free key is saved, the team works on the model on the phone; it does not stop.
 */
object GgTeam {

    data class Member(val id: String, val label: String, val model: String)

    data class Part(
        val n: Int,
        val title: String,
        var member: String,
        var state: String,
        var answer: String = ""
    )

    private val FREE = listOf("groq", "gemini", "openrouter")
    val PAID_SKIPPED = listOf("DeepSeek", "Qwen Cloud (Alibaba)")

    private const val PLAN_SYS = "أنت مدير فريق. قسّم طلب المستخدم لأجزاء مستقلة يقدر كل مندوب يعملها لوحده. " +
        "اكتب من 2 لـ 4 سطور بس، كل سطر يبدأ بـ - وبعده مهمة قصيرة وواضحة للمندوب. " +
        "مفيش أي كلام قبل السطور ولا بعدها."

    private const val PART_SYS = "أنت مندوب في فريق. نفّذ الجزء اللي عليك بس، باختصار ومباشرة، " +
        "بنفس لغة الطلب. متعيدش الطلب كله ومتتكلمش عن نفسك."

    private const val JOIN_SYS = "أنت مدير الفريق. عندك إجابات المندوبين على أجزاء الطلب. " +
        "اجمعها في رد واحد منظم ومختصر بنفس لغة الطلب، من غير ما تذكر أسماء الموديلات أو إنك مدير."

    /** Free providers that have a key saved and an accepted data notice. */
    fun ready(c: Context): List<Member> = FREE.mapNotNull { id ->
        if (!CloudProviders.hasKey(c, id) || !CloudProviders.accepted(c, id)) return@mapNotNull null
        val p = CloudProviders.byId(id)
        Member(id, p.label, CloudProviders.model(c, id))
    }

    /** The free providers that are not usable yet, with the reason. */
    fun missing(c: Context): List<String> = FREE.filter {
        !CloudProviders.hasKey(c, it) || !CloudProviders.accepted(c, it)
    }.map {
        val p = CloudProviders.byId(it)
        p.label + (if (!CloudProviders.hasKey(c, it)) ": مفيش مفتاح" else ": اقبل تنبيه البيانات")
    }

    /** A downloaded model on the phone, or "" when there is none. Blocking: call off the UI thread. */
    fun localModel(c: Context): String = try {
        LocalLlm.models().firstOrNull()?.first ?: ""
    } catch (e: Throwable) {
        ""
    }

    /**
     * Blocking: run the whole team on this thread. Returns the final text.
     * onPlan gets the parts with their member already assigned, onUpdate gets each part again
     * after every change, onStep gets a short status line.
     */
    fun run(
        c: Context,
        request: String,
        onPlan: (List<Part>) -> Unit,
        onUpdate: (Part) -> Unit,
        onStep: (String) -> Unit,
        shouldStop: () -> Boolean = { false }
    ): String {
        val req = request.trim()
        if (req.isEmpty()) return "مفيش طلب."

        CloudProviders.wallReason(req)?.let {
            return "اتمنع قبل ما يتبعت: الطلب فيه $it. شيله واكتب تاني. مفيش حاجة اتبعتت."
        }

        val members = ready(c)
        val onPhone = if (members.isEmpty()) localModel(c) else ""
        if (members.isEmpty() && onPhone.isEmpty()) {
            return "مفيش مفتاح محفوظ لموديل مجاني (Groq أو Google AI Studio أو OpenRouter) " +
                "ومفيش موديل على الموبايل. افتح شاشة Cloud provider، حط مفتاحك المجاني، " +
                "واقبل تنبيه البيانات. مفيش حاجة اتبعتت."
        }

        val planner = members.firstOrNull { it.id == "gemini" } ?: members.firstOrNull()
        GgCmdRunner.log(c, "team", "team: " + req.take(80), "sent")
        onStep(
            if (members.isEmpty()) "شغال على الموديل اللي على الموبايل بس (مفيش مفتاح كلاود)"
            else "المدير: " + (planner?.label ?: "")
        )

        // 1) the manager splits the request
        val planRaw = if (planner != null) ask(c, planner, PLAN_SYS, req) else ""
        val titles = parseParts(planRaw)
        val parts = ArrayList<Part>()
        if (titles.size >= 2) {
            titles.forEachIndexed { i, t -> parts.add(Part(i + 1, t, "", "منتظر")) }
            onStep("المدير قسّم الطلب لـ " + parts.size + " أجزاء")
        } else {
            parts.add(Part(1, req.take(120), "", "منتظر"))
            onStep("المدير شغّل الطلب كجزء واحد")
        }

        // 2) hand the parts out, one member each, round robin
        parts.forEachIndexed { i, p ->
            p.member = if (members.isNotEmpty()) members[i % members.size].label else "الموبايل"
        }
        onPlan(parts)

        // 3) each member does its part; a failure moves to the next free member, then to the phone
        for ((i, p) in parts.withIndex()) {
            if (shouldStop()) {
                p.state = "وقف"
                onUpdate(p)
                break
            }
            p.state = "شغال"
            onUpdate(p)
            var ans = ""
            val order = if (members.isEmpty()) emptyList()
            else (0 until members.size).map { members[(i + it) % members.size] }
            for (m in order) {
                if (shouldStop()) break
                p.member = m.label
                onUpdate(p)
                val r = ask(c, m, PART_SYS, partPrompt(req, p.title))
                if (!bad(r)) {
                    ans = r
                    break
                }
                onStep(m.label + ": " + r.take(140))
                GgCmdRunner.log(c, "team", "part " + p.n + " at " + m.label, "failed", r.take(300))
            }
            if (ans.isBlank() && !shouldStop()) {
                val lm = localModel(c)
                if (lm.isNotEmpty()) {
                    p.member = "الموبايل"
                    onUpdate(p)
                    val pair = try {
                        LocalLlm.run(lm, partPrompt(req, p.title)) { }
                    } catch (e: Throwable) {
                        Pair("", e.javaClass.simpleName)
                    }
                    if (pair.second == null && pair.first.isNotBlank()) ans = pair.first
                }
            }
            if (ans.isBlank()) {
                p.state = if (shouldStop()) "وقف" else "فشل"
            } else {
                p.state = "خلص"
                p.answer = ans
            }
            onUpdate(p)
            GgCmdRunner.log(c, "team", "part " + p.n + ": " + p.member, p.state, p.answer.take(400))
        }

        // 4) the manager joins the answers into one reply
        val done = parts.filter { it.state == "خلص" && it.answer.isNotBlank() }
        if (done.isEmpty()) return "كل الأجزاء فشلت. مفيش رد. شوف سجل الأوامر."
        if (done.size == 1) return done[0].answer
        if (shouldStop()) return joinPlain(done)

        onStep("المدير بيجمع الرد")
        val joinReq = buildString {
            append("الطلب الأصلي:\n").append(req).append("\n\n")
            for (p in done) {
                append("الجزء ").append(p.n).append(" (").append(p.title).append("):\n")
                append(p.answer.take(1500)).append("\n\n")
            }
        }
        if (planner != null) {
            val r = ask(c, planner, JOIN_SYS, joinReq)
            if (!bad(r)) return r
            onStep("تجميع المدير فشل، هجمع الأجزاء زي ما هي")
        }
        val lm = localModel(c)
        if (lm.isNotEmpty()) {
            val pair = try {
                LocalLlm.run(lm, JOIN_SYS + "\n\n" + joinReq) { }
            } catch (e: Throwable) {
                Pair("", e.javaClass.simpleName)
            }
            if (pair.second == null && pair.first.isNotBlank()) return pair.first
        }
        return joinPlain(done)
    }

    private fun partPrompt(req: String, title: String) =
        "الطلب الأصلي:\n" + req + "\n\nالجزء اللي عليك:\n" + title

    private fun joinPlain(done: List<Part>): String = done.joinToString("\n\n") {
        "الجزء " + it.n + " — " + it.title + "\n" + it.answer
    }

    private fun ask(c: Context, m: Member, system: String, q: String): String = try {
        CloudProviders.ask(c, m.id, q, system)
    } catch (e: Throwable) {
        "Request failed: " + e.javaClass.simpleName
    }

    /** True when CloudProviders.ask returned a refusal or an error line instead of an answer. */
    private fun bad(s: String): Boolean {
        val t = s.trim()
        if (t.isEmpty()) return true
        if (t.startsWith("No key saved")) return true
        if (t.startsWith("Tick the data notice")) return true
        if (t.contains("may bill you")) return true
        if (t.startsWith("Needs an https")) return true
        if (t.startsWith("Type the model name")) return true
        if (t.startsWith("Nothing was sent")) return true
        if (t.startsWith("Rate limit reached")) return true
        if (t.startsWith("Request failed")) return true
        return Regex("answered HTTP \\d{3}").containsMatchIn(t)
    }

    /** Bullet or numbered lines only. Fewer than two usable lines means the plan failed. */
    private fun parseParts(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val bullet = Regex("^\\s*(?:[-•*]|\\d{1,2}[).])\\s+(.{4,})$")
        val out = ArrayList<String>()
        for (raw in text.lines()) {
            val m = bullet.find(raw) ?: continue
            val t = m.groupValues[1].trim()
            if (t.length < 4 || t.startsWith("[[")) continue
            out.add(t.take(200))
            if (out.size == 4) break
        }
        return out
    }
}
