// GG: one place that says what the phone is doing while a model opens, so the screen can show it.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.chat

object GgLoad {

    @Volatile
    var stage: String = ""

    /** 0..100 while a step can measure itself (merging files), -1 when it cannot. */
    @Volatile
    var percent: Int = -1

    @Volatile
    var startedAt: Long = 0L

    fun begin() {
        stage = "\u0628\u062c\u0647\u0651\u0632 \u0627\u0644\u0645\u0648\u062f\u064a\u0644"
        percent = -1
        startedAt = System.currentTimeMillis()
    }

    fun say(text: String) {
        stage = text
        percent = -1
    }

    fun say(text: String, p: Int) {
        stage = text
        percent = p
    }

    fun done() {
        stage = "\u062c\u0627\u0647\u0632"
        percent = 100
    }
}
