package com.water.widget.plugin

internal data class PluginApkFacts(
    val packageName: String?,
    val services: List<PluginApkService>,
    val signerCertificateSha256: Set<String>
)

internal data class PluginApkService(val exported: Boolean, val declaresPluginAction: Boolean)

internal sealed interface PluginImportResult {
    data class Accepted(val packageName: String) : PluginImportResult
    data class Rejected(val reason: String) : PluginImportResult
}

internal object PluginImporter {
    private const val PACKAGE_PREFIX = "com.water.widget.plugin."

    // 仅预览阶段使用。正式版必须替换为宿主内置信任锚，且不能信任 Android Debug 证书。
    const val PREVIEW_CERTIFICATE_SHA256 =
        "597d6866366299e0ed5b7825c12e533e75e343e02aa56021ccf6b7ec21eecd5f"
    val PREVIEW_TRUSTED_CERTIFICATES = setOf(PREVIEW_CERTIFICATE_SHA256)

    fun validate(
        apk: PluginApkFacts?,
        hostPackageName: String,
        registeredPackages: Set<String>,
        trustedCertificates: Set<String>
    ): PluginImportResult {
        val packageName = apk?.packageName
        val reason = when {
            apk == null || packageName.isNullOrBlank() -> "不是有效的安装包"
            packageName == hostPackageName -> "不能导入宿主自身"
            !packageName.startsWith(PACKAGE_PREFIX) -> "包名不符合插件命名规则"
            packageName in registeredPackages -> "已导入"
            apk.services.none { it.exported && it.declaresPluginAction } -> "未声明插件服务"
            apk.signerCertificateSha256.isEmpty() ||
                !trustedCertificates.containsAll(apk.signerCertificateSha256) -> "签名不受信任"
            else -> return PluginImportResult.Accepted(packageName)
        }
        return PluginImportResult.Rejected(reason)
    }
}
