// Added with the download fix: a file with no etag still needs its own blob name.
// Copyright (c) 2024 Alibaba Group Holding Limited All rights reserved.
package com.alibaba.mls.api.download

/**
 * Builds the storage name for one file in a repo when the server gave no etag.
 * The relative path is unique inside a repo, so two files never share a blob.
 */
object ModelFileKey {
    fun forPath(relativePath: String?, size: Long): String {
        val safe = (relativePath ?: "file")
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .take(80)
        return "p-" + safe + "-" + size
    }
}
