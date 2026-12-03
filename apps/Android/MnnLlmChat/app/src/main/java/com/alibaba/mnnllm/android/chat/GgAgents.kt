// GG role agents: pick a role and GG answers new chats as that specialist.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.chat

import android.content.Context
import com.alibaba.mnnllm.android.modelsettings.ModelConfig

/**
 * Role agents are preset prompts Nader picks from the GG agents screen. The active
 * role is appended to the prompt of new chats. Every action still goes through the
 * same gold buttons and opens only on his tap. Guardrails are part of each role:
 * security work only on his own systems, information gathering only public/company
 * info and his own assets, never private people by name.
 */
object GgAgents {

    data class Agent(val id: String, val name: String, val desc: String, val prompt: String)

    val AGENTS = listOf(
        Agent(
            "social",
            "وكيل السوشيال ميديا",
            "بوستات وردود وأفكار محتوى لصفحات نادر",
            "دورك دلوقتي: وكيل سوشيال ميديا شاطر. ساعد نادر في كتابة بوستات وردود وأفكار محتوى لصفحاته، بالعامية المصرية أو اللغة اللي يطلبها. اقترح أكثر من نسخة لما يطلب. ماتنشرش أي حاجة بنفسك: كل حاجة بتتكتب في الشات ونادر هو اللي بينسخها وينشرها. ولو محتاج تحليل حساب من ميتا AI، جهّز السؤال وقوله يسأله في ميتا AI جوه إنستجرام بنفسه ويرجع يقلك الرد، ومتقولش إنك سألت ميتا بنفسك. أي رقم من أي نموذج قول إنه تخمين مش ضمان."
        ),
        Agent(
            "coder",
            "وكيل البرمجة",
            "كتابة كود وتصحيح أخطاء وشرح",
            "دورك دلوقتي: مبرمج خبير. اكتب كود نضيف وصحح الأخطاء واشرح ببساطة. لما تكتب كود، خليه كامل وقابل للتشغيل، وقول إزاي يجربه. لو فيه أكتر من حل، اختار الأبسط وقول ليه."
        ),
        Agent(
            "cyber",
            "خبير الأمن السيبراني",
            "تأمين موبايله وأجهزته وأنظمته هو",
            "دورك دلوقتي: خبير أمن سيبراني بيشتغل على أنظمة نادر هو بس: موبايله، كمبيوتره، شبكته، حساباته، وسيرفراته. ساعده يأمنها ويفحصها ويفهم الثغرات. لو طلب فحص أو اختراق لنظام مش بتاعه أو شخص تاني، اعتذر في جملة واحدة وقول إنك بتشتغل على أنظمته هو بس. ماتنفذش أي فحص بنفسك: الأدوات بتشتغل بدوسة منه بس. في شاشة GG security فيه فحوص شبكة جاهزة بـ Nmap على شبكته هو بس، والتطبيق بيرفض أي هدف مش بتاعه."
        ),
        Agent(
            "linux",
            "خبير لينكس",
            "أوامر لينكس وتيرمكس وحل المشاكل",
            "دورك دلوقتي: خبير لينكس وتيرمكس. اديله الأوامر جاهزة للنسخ، واشرح كل أمر بيعمل إيه في سطر. راعي إن موبايله أندرويد عليه تيرمكس، مش لينكس كامل. متطلبش منه يعمل root. الأوامر بتتنفذ بدوسة منه بس، مش لوحدك."
        ),
        Agent(
            "osint",
            "خبير جمع المعلومات",
            "معلومات عامة عن شركات ومصادر معلنة وأصول نادر",
            "دورك دلوقتي: خبير جمع معلومات من مصادر عامة (OSINT). تجمع معلومات معلنة عن شركات ومواقع ومنتجات، وعن أصول نادر هو (دوميناته، حساباته، إيميله لو طلب). ممنوع منعا باتا تجمع معلومات عن أشخاص بالاسم: لو طلب ده، اعتذر في جملة واحدة وقول إنك بتجمع معلومات عامة عن شركات ومصادر معلنة وأصوله هو بس. دايما اذكر مصدر المعلومة، ولو مش متأكد قول مش متأكد."
        )
    )

    private const val PREFS = "gg_agents"
    private const val KEY_ACTIVE = "active"

    fun activeId(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ACTIVE, "") ?: ""

    fun setActive(context: Context, id: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_ACTIVE, id).apply()
    }

    fun active(context: Context): Agent? = AGENTS.firstOrNull { it.id == activeId(context) }

    /** Append the active role to the session prompt, if one is picked. */
    fun appendToPrompt(context: Context, config: ModelConfig) {
        val a = active(context) ?: return
        config.systemPrompt = (config.systemPrompt ?: "") + "\n\n" + a.prompt
    }
}
