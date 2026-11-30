// Created by ruoyi.sjd on 2025/2/13.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
// Modified for this build: update checking and self-update installs are removed.
package com.alibaba.mnnllm.android.update

import android.content.Context
import android.net.Uri
import android.widget.Toast

/**
 * Update checking is disabled in this build.
 *
 * The stock app fetched a remote config file on every launch and could download and install a new
 * APK (which is why the manifest used to request REQUEST_INSTALL_PACKAGES). This build removes that
 * path completely: no outbound call, no APK download, no install intent.
 *
 * The public methods are kept unchanged so the existing call sites still compile.
 */
class UpdateChecker(@Suppress("UNUSED_PARAMETER") private val context: Context) {

    fun checkForUpdates(context: Context, forceCheck: Boolean) {
        if (forceCheck) {
            Toast.makeText(context, "Updates are disabled in this build.", Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        fun getUrlLastName(urlStr: String?): String? = null

        fun installApk(context: Context, downloadId: Long, fileUri: Uri? = null) {
            // Self-update installs are removed from this build.
        }

        fun registerDownloadReceiver(context: Context) {
            // No download receiver is registered: there is nothing to install.
        }
    }
}
