package com.gemmatoolkit.core.model

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import java.io.File

data class DeviceReport(
    val totalRamBytes: Long,
    val freeStorageBytes: Long,
    val supportsArm64: Boolean,
    val supportedAbis: List<String>,
    val recommendedModel: ModelSpec?
) {
    val isSupported: Boolean
        get() = supportsArm64 && recommendedModel != null

    val hasEnoughStorageForRecommended: Boolean
        get() = recommendedModel?.let { freeStorageBytes >= it.requiredFreeBytes } ?: false

    val formattedRam: String
        get() = ModelSpec.formatBinaryGb(totalRamBytes)

    val formattedFreeStorage: String
        get() = ModelSpec.formatBinaryGb(freeStorageBytes)

    fun unsupportedReason(): String? = when {
        !supportsArm64 -> "Requires an arm64-v8a device. Found: ${supportedAbis.joinToString(", ").ifBlank { "unknown" }}."
        recommendedModel == null -> "Needs at least 5.5 GiB of reported RAM. This device reports $formattedRam."
        else -> null
    }
}

object DeviceCapability {
    private const val GIB = 1024.0 * 1024.0 * 1024.0

    /** Starting thresholds to be tuned on real devices. */
    val RAM_THRESHOLD_E4B_BYTES: Long = (10.5 * GIB).toLong()
    val RAM_THRESHOLD_E2B_BYTES: Long = (5.5 * GIB).toLong()

    fun inspect(context: Context): DeviceReport {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)

        val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        val hasArm64 = abis.contains("arm64-v8a")

        val modelsDir = File(context.filesDir, "models").apply { mkdirs() }
        val freeBytes = runCatching { StatFs(modelsDir.absolutePath).availableBytes }
            .getOrDefault(0L)

        val recommended = when {
            !hasArm64 -> null
            memInfo.totalMem >= RAM_THRESHOLD_E4B_BYTES -> ModelSpec.E4B
            memInfo.totalMem >= RAM_THRESHOLD_E2B_BYTES -> ModelSpec.E2B
            else -> null
        }

        return DeviceReport(
            totalRamBytes = memInfo.totalMem,
            freeStorageBytes = freeBytes,
            supportsArm64 = hasArm64,
            supportedAbis = abis,
            recommendedModel = recommended
        )
    }

    fun hasEnoughStorage(context: Context, spec: ModelSpec, alreadyDownloadedBytes: Long = 0L): Boolean {
        val modelsDir = File(context.filesDir, "models").apply { mkdirs() }
        val freeBytes = runCatching { StatFs(modelsDir.absolutePath).availableBytes }.getOrDefault(0L)
        val remaining = (spec.requiredFreeBytes - alreadyDownloadedBytes).coerceAtLeast(0L)
        return freeBytes >= remaining
    }
}
