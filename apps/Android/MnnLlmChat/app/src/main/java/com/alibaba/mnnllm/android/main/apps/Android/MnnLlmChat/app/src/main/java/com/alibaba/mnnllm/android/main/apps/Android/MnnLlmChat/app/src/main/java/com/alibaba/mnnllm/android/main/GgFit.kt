// GG: what this phone can actually open.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.main

import android.app.ActivityManager
import android.content.Context
import android.os.StatFs
import java.io.File
import java.util.Locale

/**
 * GG: every number here comes from the phone itself: total RAM, the RAM free right now, and the
 * storage free right now. The RAM a model needs is estimated from the size of its files, because
 * that is what we measured in this app: while a model answers it peaks at about 2.1 times the
 * size of its files. The speed range comes from the same runs, so it is a range, not a promise.
 */
object GgFit {

    private const val PEAK_NUM = 21L
    private const val PEAK_DEN = 10L
    private const val OVERHEAD_MB = 400L

    enum class Verdict { FITS, TIGHT, TOO_BIG }

    fun totalRamMb(c: Context): Long {
        return try {
            val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            info.totalMem / (1024L * 1024L)
        } catch (e: Exception) {
            0L
        }
    }

    fun availRamMb(c: Context): Long {
        return try {
            val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            info.availMem / (1024L * 1024L)
        } catch (e: Exception) {
            0L
        }
    }

    fun freeStorageMb(c: Context): Long {
        return try {
            val stat = StatFs(c.filesDir.absolutePath)
            stat.availableBlocksLong * stat.blockSizeLong / (1024L * 1024L)
        } catch (e: Exception) {
            0L
        }
    }

    fun needRamMb(fileBytes: Long): Long {
        if (fileBytes <= 0L) return 0L
        val mb = fileBytes / (1024L * 1024L)
        return mb * PEAK_NUM / PEAK_DEN + OVERHEAD_MB
    }

    fun verdict(c: Context, fileBytes: Long): Verdict {
        val need = needRamMb(fileBytes)
        if (need <= 0L) return Verdict.FITS
        val avail = availRamMb(c)
        val total = totalRamMb(c)
        val room = if (avail > 0L) avail else total
        if (room <= 0L) return Verdict.FITS
        return when {
            need > room -> Verdict.TOO_BIG
            need > room * 75L / 100L -> Verdict.TIGHT
            else -> Verdict.FITS
        }
    }

    fun gb(bytes: Long): String {
        return String.format(Locale.US, "%.1f", bytes / (1024.0 * 1024.0 * 1024.0))
    }

    fun gbFromMb(mb: Long): String {
        return String.format(Locale.US, "%.1f", mb / 1024.0)
    }

    fun verdictWord(c: Context, fileBytes: Long): String {
        return when (verdict(c, fileBytes)) {
            Verdict.FITS -> "بيفتح على الموبايل ده"
            Verdict.TIGHT -> "ممكن يفتح بالعافية"
            Verdict.TOO_BIG -> "مش هيفتح على الموبايل ده"
        }
    }

    /** One line under a model name: size, RAM it needs, and whether this phone can open it. */
    fun line(c: Context, fileBytes: Long): String {
        if (fileBytes <= 0L) return "الحجم لسه مش معروف"
        val sb = StringBuilder()
        sb.append(gb(fileBytes)).append(" جيجا · محتاج ~").append(gbFromMb(needRamMb(fileBytes))).append(" جيجا رام")
        sb.append(" · ").append(verdictWord(c, fileBytes))
        return sb.toString()
    }

    /** The same line with the free RAM the verdict was taken against, for the refusal dialog. */
    fun detail(c: Context, fileBytes: Long): String {
        val need = needRamMb(fileBytes)
        val avail = availRamMb(c)
        val total = totalRamMb(c)
        val sb = StringBuilder()
        sb.append("حجمه ").append(gb(fileBytes)).append(" جيجا، ومحتاج حوالي ")
            .append(gbFromMb(need)).append(" جيجا رام وقت ما يرد.")
        sb.append(" الفاضي على الموبايل دلوقتي ").append(gbFromMb(avail)).append(" جيجا من ")
            .append(gbFromMb(total)).append(".")
        return sb.toString()
    }

    fun speedWord(fileBytes: Long): String {
        val gb = fileBytes / (1024.0 * 1024.0 * 1024.0)
        return when {
            gb <= 0.0 -> ""
            gb <= 0.7 -> "~60-70 توكن/ث"
            gb <= 1.5 -> "~25-30 توكن/ث"
            gb <= 3.0 -> "~12-14 توكن/ث"
            gb <= 5.0 -> "~8-9 توكن/ث"
            else -> "~5-7 توكن/ث"
        }
    }

    fun phoneLine(c: Context): String {
        val total = totalRamMb(c)
        val avail = availRamMb(c)
        val free = freeStorageMb(c)
        val sb = StringBuilder()
        sb.append("الموبايل: ").append(gbFromMb(total)).append(" جيجا رام، الفاضي ").append(gbFromMb(avail))
        sb.append(" جيجا · مساحة فاضية ").append(gbFromMb(free)).append(" جيجا")
        return sb.toString()
    }

    fun refusal(name: String, c: Context, fileBytes: Long): String {
        val sb = StringBuilder()
        sb.append("«").append(name).append("» ").append(detail(c, fileBytes)).append("\n\n")
        sb.append("يعني مش هيفتح على الموبايل ده من غير ما التطبيق يتقفل. ")
        sb.append("اللي ينفع: اختار موديل أصغر (1.7B أو 0.6B بيفتحوا على طول)، ")
        sb.append("أو اقفل التطبيقات اللي في الخلفية وارجع، أو شغّله من سيرفر خاص بك.")
        return sb.toString()
    }

    /** Total size on disk of a model folder, or 0 when it is not there. */
    fun dirBytes(path: String?): Long {
        if (path.isNullOrEmpty()) return 0L
        return try {
            val dir = File(path)
            if (!dir.exists()) return 0L
            var total = 0L
            dir.listFiles()?.forEach { if (it.isFile) total += it.length() }
            total
        } catch (e: Exception) {
            0L
        }
    }
}
