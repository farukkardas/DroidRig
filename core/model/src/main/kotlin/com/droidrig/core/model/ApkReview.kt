package com.droidrig.core.model

data class ApkMetadata(
    val packageName: String,
    val versionCode: Long,
    val minSdk: Int,
    val targetSdk: Int,
    val permissions: Set<String>,
    val signers: Set<String>,
    val previousSigners: Set<String> = emptySet(),
    val abis: Set<String> = emptySet(),
)

enum class SignerMatch { SAME, ROTATED, DIFFERENT, UNKNOWN }

data class ApkReview(
    val candidate: ApkMetadata,
    val deviceSdk: Int,
    val deviceAbis: List<String>,
    val installed: ApkMetadata? = null,
    val previous: ApkMetadata? = null,
) {
    val baseline = previous ?: installed
    val needsNewerAndroid = candidate.minSdk > deviceSdk
    val abiMismatch = candidate.abis.isNotEmpty() && candidate.abis.none { it in deviceAbis }
    val isDowngrade = baseline != null && candidate.versionCode < baseline.versionCode
    val addedPermissions = candidate.permissions - baseline?.permissions.orEmpty()
    val removedPermissions = baseline?.permissions.orEmpty() - candidate.permissions
    val signerMatch = when {
        baseline == null || baseline.signers.isEmpty() || candidate.signers.isEmpty() -> SignerMatch.UNKNOWN
        baseline.signers == candidate.signers -> SignerMatch.SAME
        baseline.signers.size == 1 && candidate.signers.size == 1 &&
            baseline.signers.single() in candidate.previousSigners -> SignerMatch.ROTATED
        else -> SignerMatch.DIFFERENT
    }

    init {
        require(baseline == null || baseline.packageName == candidate.packageName)
    }
}
