// GG: how many fast cores this phone has. A fixed 4 is wrong on most phones: some have one prime
// plus three fast cores, some four fast plus four small. Running the model on the little cores is
// the difference between a usable answer and a stall.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.main

import java.io.File

object GgCpu {

    /**
     * Count the cores that share the phone's top clock speed, which is what the scheduler treats as
     * the fast cluster. Falls back to a sane split when the kernel does not expose the frequencies.
     */
    fun bigCores(): Int {
        val total = Runtime.getRuntime().availableProcessors()
        if (total <= 4) return total
        val freqs = ArrayList<Long>(total)
        for (i in 0 until total) {
            val f = File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq")
            freqs.add(
                try {
                    if (f.canRead()) f.readText().trim().toLongOrNull() ?: 0L else 0L
                } catch (e: Exception) {
                    0L
                }
            )
        }
        val top = freqs.maxOrNull() ?: 0L
        if (top <= 0L) return if (total >= 8) 6 else 4
        val fast = freqs.count { it >= top * 8 / 10 }
        return fast.coerceIn(4, total)
    }
}
