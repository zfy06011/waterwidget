package com.water.widget.plugin

internal data class PluginApkFacts(
    val packageName: String?,
    val services: List<PluginApkService>,
    val signerCertificateSha256: Set<String>,
    val signingCertificateHistorySha256: Set<String> = signerCertificateSha256
)

internal data class PluginApkService(val exported: Boolean, val declaresPluginAction: Boolean)

internal sealed interface PluginImportResult {
    data class Accepted(val packageName: String) : PluginImportResult

    data class NeedsTrust(
        val packageName: String,
        val signerCertificateSha256: Set<String>,
        val previouslyTrusted: Boolean
    ) : PluginImportResult

    data class Rejected(val reason: String) : PluginImportResult
}

internal object PluginImporter {
    private const val PACKAGE_PREFIX = "com.water.widget.plugin."
    private val fingerprintPattern = Regex("^[0-9a-f]{64}$")

    fun validate(apk: PluginApkFacts?, hostPackageName: String): PluginImportResult {
        if (apk == null) return PluginImportResult.Rejected("不是有效的安装包")
        val packageName = apk.packageName?.takeIf(String::isNotBlank)
            ?: return PluginImportResult.Rejected("不是有效的安装包")
        if (packageName == hostPackageName) {
            return PluginImportResult.Rejected("不能导入宿主自身")
        }
        if (!isPluginPackage(packageName)) {
            return PluginImportResult.Rejected("包名不符合插件命名规则")
        }
        val pluginServiceCount = apk.services.count { it.exported && it.declaresPluginAction }
        if (pluginServiceCount == 0) {
            return PluginImportResult.Rejected("未声明插件服务")
        }
        if (pluginServiceCount > 1) {
            return PluginImportResult.Rejected("插件只能声明一个服务入口")
        }
        if (!isValidSignerSet(apk.signerCertificateSha256)) {
            return PluginImportResult.Rejected("APK 缺少有效签名")
        }
        return PluginImportResult.NeedsTrust(
            packageName = packageName,
            signerCertificateSha256 = apk.signerCertificateSha256,
            previouslyTrusted = false
        )
    }

    fun isPluginPackage(packageName: String): Boolean =
        packageName.startsWith(PACKAGE_PREFIX) &&
            packageName.length > PACKAGE_PREFIX.length &&
            !packageName.endsWith(".") &&
            ".." !in packageName

    fun isValidSignerSet(signers: Set<String>): Boolean =
        signers.isNotEmpty() && signers.all(fingerprintPattern::matches)

    /**
     * Android exposes a signing-certificate lineage only when the platform has verified
     * a single-signer certificate rotation. Multi-signer packages must keep an exact set.
     */
    fun signerMatches(
        currentSigners: Set<String>,
        signingHistory: Set<String>,
        trustedSigners: Set<String>
    ): Boolean {
        if (!isValidSignerSet(currentSigners) || !isValidSignerSet(trustedSigners)) return false
        if (currentSigners == trustedSigners) return true
        return currentSigners.size == 1 &&
            trustedSigners.size == 1 &&
            trustedSigners.single() in signingHistory
    }

    fun fingerprint(certificateBytes: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(certificateBytes)
            .joinToString("") { byte -> "%02x".format(byte) }
}
