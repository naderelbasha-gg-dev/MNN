//    Copyright 2025 GG modification authors (Apache 2.0)
//    GG social: builds the Meta AI consultation prompt the user runs himself
//    inside Instagram, and the follow-up plan request for his pasted answer.
package com.alibaba.mnnllm.android.chat

/**
 * GG never opens Meta's apps and never scrapes Instagram: it prepares the
 * question, the user runs it in Meta AI himself, and pastes the answer back.
 * The prompt structure follows the public reel the user sent: deep account
 * diagnosis, then 30 ideas, 5 pillars, 5 hook types and a 14-day plan.
 */
object GgSocial {

    fun buildMetaPrompt(account: String, niche: String, goal: String): String {
        val acc = account.trim().ifEmpty { "حسابي" }
        val n = niche.trim().ifEmpty { "المحتوى بتاعي" }
        val g = goal.trim().ifEmpty { "زيادة المتابعين والتفاعل" }
        return """حلّل حسابي على إنستجرام تحليلًا عميقًا وكأنك Strategist متخصص في نمو حسابات الكرييتورز وصناعة المحتوى الفيرال.
الحساب: $acc
المجال: $n
الهدف: $g
اعتمد على كل اللي ظاهر في الحساب: نوع المحتوى، الريلز السابقة، الـ Hooks، أسلوب تقديم المعلومات، والمواضيع اللي جابت أعلى تفاعل.
المطلوب في الرد:
1) تشخيص وضع الحساب دلوقتي: نقاط القوة ونقاط الضعف.
2) 30 فكرة محتوى مناسبة للمجال.
3) 5 محاور محتوى ثابتة (Content Pillars).
4) 5 أنواع Hooks لأول جملة في الريل.
5) خطة نشر 14 يوم: كل يوم ينزل إيه وإيه الهدف منه.
خلي الكلام عملي وواضح، وأي رقم تديه يتقال إنه تخمين مش ضمان."""
    }

    /** Sent into a GG chat together with the pasted Meta AI answer. */
    fun buildPlanRequest(metaAnswer: String): String {
        return """ده رد من ميتا AI عن تحليل حسابي على إنستجرام. لخّصهولي في خطة عملية واضحة: أهم 5 حاجات أعملها الأول، والأفكار مقسمة على محاور المحتوى، وجدول نشر 14 يوم. أي رقم في الرد اعتبره تخمين من النموذج مش ضمان، وقول ده بصراحة.

رد ميتا AI:
$metaAnswer"""
    }
}
