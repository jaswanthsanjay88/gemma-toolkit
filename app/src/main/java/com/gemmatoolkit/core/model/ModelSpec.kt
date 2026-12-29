package com.gemmatoolkit.core.model

/**
 * Model metadata verified against live Hugging Face LFS tree API on 2026-12-29:
 * - https://huggingface.co/api/models/litert-community/gemma-4-E2B-it-litert-lm/tree/main
 * - https://huggingface.co/api/models/litert-community/gemma-4-E4B-it-litert-lm/tree/main
 */
enum class ModelSpec(
    val id: String,
    val displayName: String,
    val shortName: String,
    val repoId: String,
    val fileName: String,
    val exactBytes: Long,
    val sha256: String,
    val requiredFreeBytes: Long,
    val minRecommendedRamBytes: Long,
    val rationale: String
) {
    E4B(
        id = "gemma-4-e4b",
        displayName = "Gemma 4 E4B",
        shortName = "E4B",
        repoId = "litert-community/gemma-4-E4B-it-litert-lm",
        fileName = "gemma-4-E4B-it.litertlm",
        exactBytes = 3_486_040_064L,
        sha256 = "5fe10535721076d52470ace26f54952b1648fbbaf5e56f707e5432a74dc5bd1d",
        requiredFreeBytes = 3_800_000_000L,
        minRecommendedRamBytes = DeviceCapability.RAM_THRESHOLD_E4B_BYTES,
        rationale = "Best accuracy for devices with plenty of memory."
    ),
    E2B(
        id = "gemma-4-e2b",
        displayName = "Gemma 4 E2B",
        shortName = "E2B",
        repoId = "litert-community/gemma-4-E2B-it-litert-lm",
        fileName = "gemma-4-E2B-it.litertlm",
        exactBytes = 2_481_831_936L,
        sha256 = "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415",
        requiredFreeBytes = 2_750_000_000L,
        minRecommendedRamBytes = DeviceCapability.RAM_THRESHOLD_E2B_BYTES,
        rationale = "Faster and lighter, sized for your memory."
    );

    val downloadUrl: String
        get() = "https://huggingface.co/$repoId/resolve/main/$fileName"

    val formattedSize: String
        get() = formatBinaryGb(exactBytes)

    companion object {
        fun fromId(id: String?): ModelSpec? = entries.firstOrNull { it.id == id }

        fun formatBinaryGb(bytes: Long): String {
            val gib = bytes / (1024.0 * 1024.0 * 1024.0)
            return String.format(java.util.Locale.US, "%.2f GiB", gib)
        }
    }
}
