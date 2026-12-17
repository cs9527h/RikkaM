package me.rerere.rikkahub.data.extension

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * RM3-050 可选扩展框架：核心功能不依赖任何可选运行时。
 * Python/Node/Linux 等运行时在用户明确批准并完成技术验证之前只做声明与拦截，绝不自动启用。
 */
@Serializable
data class OptionalExtensionManifest(
    val id: String,
    val name: String,
    val version: String,
    val abi: List<String> = emptyList(),
    val sizeBytes: Long = 0,
    val runtime: String = RUNTIME_NONE,
    val minAppVersion: String = "0.0.0",
    val sha256: String = "",
) {
    companion object {
        const val RUNTIME_NONE = "none"
        const val RUNTIME_PYTHON = "python"
        const val RUNTIME_NODE = "node"
        const val RUNTIME_LINUX = "linux"
        val KNOWN_RUNTIMES = setOf(RUNTIME_NONE, RUNTIME_PYTHON, RUNTIME_NODE, RUNTIME_LINUX)
        private val ID_PATTERN = Regex("[a-z0-9][a-z0-9._-]{0,63}")
        private val VERSION_PATTERN = Regex("\\d+(\\.\\d+)*")
        private val SHA256_PATTERN = Regex("[0-9a-fA-F]{64}")

        fun isValidId(id: String): Boolean = ID_PATTERN.matches(id)
        fun isValidVersion(version: String): Boolean = VERSION_PATTERN.matches(version)
        fun isValidSha256(value: String): Boolean = value.isBlank() || SHA256_PATTERN.matches(value)
    }
}

@Serializable
data class InstalledExtension(
    val id: String,
    val name: String,
    val version: String,
    val runtime: String,
    val sizeBytes: Long,
    val installedAtEpochMs: Long,
)

@Serializable
data class OptionalExtensionHostState(
    val installed: List<InstalledExtension> = emptyList(),
) {
    fun installedVersion(id: String): String? = installed.firstOrNull { it.id == id }?.version
}

data class ExtensionCompatibility(
    val compatible: Boolean,
    val reasons: List<CompatibilityReason>,
) {
    enum class CompatibilityReason {
        INVALID_ID,
        INVALID_VERSION,
        INVALID_MIN_APP_VERSION,
        INVALID_SIZE,
        INVALID_SHA256,
        UNKNOWN_RUNTIME,
        RUNTIME_NOT_APPROVED,
        ABI_NOT_SUPPORTED,
        APP_VERSION_TOO_OLD,
    }
}

data class CapacityCheck(
    val sufficient: Boolean,
    val requiredBytes: Long,
    val availableBytes: Long,
    val reserveBytes: Long,
)

data class DiscoveredExtension(
    val manifest: OptionalExtensionManifest,
    val compatibility: ExtensionCompatibility,
    val installedVersion: String?,
) {
    val updateAvailable: Boolean
        get() = installedVersion != null && installedVersion != manifest.version
}

sealed interface ExtensionInstallOutcome {
    data class Installed(val state: OptionalExtensionHostState, val record: InstalledExtension) :
        ExtensionInstallOutcome

    data class Rejected(val reason: Reason) : ExtensionInstallOutcome

    enum class Reason {
        INVALID_MANIFEST,
        INCOMPATIBLE_ABI,
        APP_VERSION_TOO_OLD,
        RUNTIME_NOT_APPROVED,
        INSUFFICIENT_SPACE,
        ALREADY_INSTALLED,
        IO_ERROR,
    }
}

object OptionalExtensionPolicy {
    /** 安装前至少保留 1 MiB 余量，避免把设备存储写满。 */
    const val DEFAULT_RESERVE_BYTES = 1L * 1024 * 1024

    fun evaluate(
        manifest: OptionalExtensionManifest,
        appVersion: String,
        deviceAbis: List<String>,
        runtimeApproved: Boolean = false,
    ): ExtensionCompatibility {
        val reasons = mutableListOf<ExtensionCompatibility.CompatibilityReason>()
        if (!OptionalExtensionManifest.isValidId(manifest.id)) {
            reasons += ExtensionCompatibility.CompatibilityReason.INVALID_ID
        }
        if (!OptionalExtensionManifest.isValidVersion(manifest.version)) {
            reasons += ExtensionCompatibility.CompatibilityReason.INVALID_VERSION
        }
        if (!OptionalExtensionManifest.isValidVersion(manifest.minAppVersion)) {
            reasons += ExtensionCompatibility.CompatibilityReason.INVALID_MIN_APP_VERSION
        }
        if (manifest.sizeBytes < 0) {
            reasons += ExtensionCompatibility.CompatibilityReason.INVALID_SIZE
        }
        if (!OptionalExtensionManifest.isValidSha256(manifest.sha256)) {
            reasons += ExtensionCompatibility.CompatibilityReason.INVALID_SHA256
        }
        if (manifest.runtime !in OptionalExtensionManifest.KNOWN_RUNTIMES) {
            reasons += ExtensionCompatibility.CompatibilityReason.UNKNOWN_RUNTIME
        } else if (manifest.runtime != OptionalExtensionManifest.RUNTIME_NONE && !runtimeApproved) {
            reasons += ExtensionCompatibility.CompatibilityReason.RUNTIME_NOT_APPROVED
        }
        if (manifest.abi.isNotEmpty() && manifest.abi.none { it in deviceAbis }) {
            reasons += ExtensionCompatibility.CompatibilityReason.ABI_NOT_SUPPORTED
        }
        if (OptionalExtensionManifest.isValidVersion(manifest.minAppVersion) &&
            compareVersions(appVersion, manifest.minAppVersion) < 0
        ) {
            reasons += ExtensionCompatibility.CompatibilityReason.APP_VERSION_TOO_OLD
        }
        return ExtensionCompatibility(reasons.isEmpty(), reasons)
    }

    fun checkCapacity(
        sizeBytes: Long,
        availableBytes: Long,
        reserveBytes: Long = DEFAULT_RESERVE_BYTES,
    ): CapacityCheck {
        val safeSize = sizeBytes.coerceAtLeast(0)
        val safeReserve = reserveBytes.coerceAtLeast(0)
        return CapacityCheck(
            sufficient = availableBytes - safeSize >= safeReserve,
            requiredBytes = safeSize,
            availableBytes = availableBytes,
            reserveBytes = safeReserve,
        )
    }

    fun planInstall(
        manifest: OptionalExtensionManifest,
        state: OptionalExtensionHostState,
        appVersion: String,
        deviceAbis: List<String>,
        availableBytes: Long,
        runtimeApproved: Boolean = false,
        nowEpochMs: Long,
    ): ExtensionInstallOutcome {
        val compatibility = evaluate(manifest, appVersion, deviceAbis, runtimeApproved)
        if (!compatibility.compatible) {
            val reason = when {
                ExtensionCompatibility.CompatibilityReason.ABI_NOT_SUPPORTED in compatibility.reasons ->
                    ExtensionInstallOutcome.Reason.INCOMPATIBLE_ABI
                ExtensionCompatibility.CompatibilityReason.APP_VERSION_TOO_OLD in compatibility.reasons ->
                    ExtensionInstallOutcome.Reason.APP_VERSION_TOO_OLD
                compatibility.reasons.any {
                    it == ExtensionCompatibility.CompatibilityReason.RUNTIME_NOT_APPROVED ||
                        it == ExtensionCompatibility.CompatibilityReason.UNKNOWN_RUNTIME
                } -> ExtensionInstallOutcome.Reason.RUNTIME_NOT_APPROVED
                else -> ExtensionInstallOutcome.Reason.INVALID_MANIFEST
            }
            return ExtensionInstallOutcome.Rejected(reason)
        }
        if (state.installed.any { it.id == manifest.id && it.version == manifest.version }) {
            return ExtensionInstallOutcome.Rejected(ExtensionInstallOutcome.Reason.ALREADY_INSTALLED)
        }
        if (!checkCapacity(manifest.sizeBytes, availableBytes).sufficient) {
            return ExtensionInstallOutcome.Rejected(ExtensionInstallOutcome.Reason.INSUFFICIENT_SPACE)
        }
        val record = InstalledExtension(
            id = manifest.id,
            name = manifest.name,
            version = manifest.version,
            runtime = manifest.runtime,
            sizeBytes = manifest.sizeBytes,
            installedAtEpochMs = nowEpochMs,
        )
        val updated = OptionalExtensionHostState(
            installed = state.installed.filterNot { it.id == manifest.id } + record,
        )
        return ExtensionInstallOutcome.Installed(updated, record)
    }

    fun uninstall(state: OptionalExtensionHostState, id: String): OptionalExtensionHostState =
        state.copy(installed = state.installed.filterNot { it.id == id })
}

internal fun compareVersions(a: String, b: String): Int {
    val left = a.split('.').map { it.toIntOrNull() ?: 0 }
    val right = b.split('.').map { it.toIntOrNull() ?: 0 }
    val size = maxOf(left.size, right.size)
    for (i in 0 until size) {
        val l = left.getOrElse(i) { 0 }
        val r = right.getOrElse(i) { 0 }
        if (l != r) return l.compareTo(r)
    }
    return 0
}

/** 可选扩展独立存储统计：只计算扩展目录自己的字节，不混入应用 APK 体积。 */
data class OptionalExtensionStorageUsage(
    val totalBytes: Long = 0L,
    val installedBytes: Map<String, Long> = emptyMap(),
    val catalogBytes: Long = 0L,
    val stateBytes: Long = 0L,
)
