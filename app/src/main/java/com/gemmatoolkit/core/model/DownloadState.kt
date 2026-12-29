package com.gemmatoolkit.core.model

import java.io.File

sealed interface DownloadState {
    data class Idle(val partialBytes: Long, val totalBytes: Long) : DownloadState
    data class WaitingForWifi(val partialBytes: Long, val totalBytes: Long) : DownloadState
    data class Downloading(
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val bytesPerSecond: Double = 0.0,
        val etaSeconds: Long? = null
    ) : DownloadState
    data class Verifying(val totalBytes: Long) : DownloadState
    data class Ready(val modelFile: File, val spec: ModelSpec) : DownloadState
    data class Failed(val message: String, val partialBytes: Long, val totalBytes: Long) : DownloadState
}
