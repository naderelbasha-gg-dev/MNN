// Added with the download fix: one short Arabic line that says why a download failed,
// so the screen can explain itself instead of asking him to read an English error.
package com.alibaba.mnnllm.android.modelmarket

import java.util.Locale

object GgDownloadText {

    /** A short Arabic reason for a download failure, built from the error the downloader reported. */
    fun reason(raw: String?): String {
        val m = (raw ?: "").lowercase(Locale.US)
        val why = when {
            m.isBlank() -> "السبب مش معروف"
            m.contains("no space") || m.contains("enospc") || m.contains("disk full") ->
                "مفيش مساحة كفاية على الموبايل. فضّي مساحة وجرّب تاني"
            m.contains("unable to resolve host") || m.contains("unknownhost") ->
                "مفيش نت أو اسم السيرفر مش بيتحل. اتأكد من النت"
            m.contains("timeout") || m.contains("timed out") || m.contains("connection error") ||
                m.contains("failed to connect") || m.contains("connect") && m.contains("refused") ->
                "الشبكة قطعت أو السيرفر بطيء. جرّب تغيّر المصدر من فوق (Source) وجرّب تاني"
            m.contains("getfilemetadata ioexception") || m.contains("api request failed") ||
                m.contains("failed to fetch repo info") ->
                "سيرفر الموديلات مش راضي يرد. جرّب تغيّر المصدر من فوق (Source)"
            m.contains("http error: 404") || m.contains("code 404") -> "الملف مش موجود على السيرفر"
            m.contains("http error: 403") || m.contains("code 403") -> "السيرفر رفض التنزيل"
            m.contains("http error: 401") || m.contains("code 401") -> "السيرفر عايز تسجيل دخول"
            m.contains("http error: 5") || m.contains("code 50") -> "سيرفر الموديلات واقع دلوقتي"
            m.contains("no scheme") || m.contains("cannot open") || m.contains("no location") ->
                "رابط التنزيل رجع غلط. جرّب تاني"
            m.contains("file check failed") -> "الملف نزل ناقص أو تالف. جرّب تاني"
            m.contains("bytes for") -> "الملف نزل ناقص. جرّب تاني"
            else -> (raw ?: "").take(140)
        }
        return "فشل التنزيل: " + why
    }
}
