// GG: keep screen content out from under the phone's status and navigation bars.
// targetSdk 35 draws edge to edge, so a plain layout with fixed padding puts the title under the
// clock and the last row under the nav bar. This adds the real bar sizes on top of existing padding.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mnnllm.android.main

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

object GgInsets {

    /** Add the status-bar height to the top padding and the nav-bar height to the bottom padding. */
    fun padTopBottom(view: View) {
        val left = view.paddingLeft
        val top = view.paddingTop
        val right = view.paddingRight
        val bottom = view.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val extra = (24 * v.resources.displayMetrics.density).toInt()
            v.setPadding(left, top + bars.top, right, bottom + bars.bottom + extra)
            insets
        }
        ViewCompat.requestApplyInsets(view)
    }
}
