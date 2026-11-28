package com.water.widget.plugin

import org.junit.Assert.assertEquals
import org.junit.Test

class PluginImporterTest {
    private val host = "com.water.widget"
    private val plugin = "com.water.widget.plugin.water"
    private val trustedSigner = PluginImporter.PREVIEW_CERTIFICATE_SHA256
    private val untrustedSigner = "0".repeat(64)
    private val valid = PluginApkFacts(
        plugin,
        listOf(PluginApkService(exported = true, declaresPluginAction = true)),
        setOf(trustedSigner)
    )

    @Test
    fun rejectsUnparseableArchive() {
        assertRejection("不是有效的安装包", null)
    }

    @Test
    fun rejectsBlankPackageName() {
        assertRejection("不是有效的安装包", valid.copy(packageName = " "))
    }

    @Test
    fun rejectsWrongPackagePrefix() {
        assertRejection("包名不符合插件命名规则", valid.copy(packageName = "com.water.widget.plugins.water"))
    }

    @Test
    fun rejectsHostPackage() {
        assertRejection("不能导入宿主自身", valid.copy(packageName = host))
    }

    @Test
    fun rejectsRegisteredPackage() {
        assertEquals(PluginImportResult.Rejected("已导入"), validate(valid, setOf(plugin)))
    }

    @Test
    fun rejectsMissingService() {
        assertRejection("未声明插件服务", valid.copy(services = emptyList()))
    }

    @Test
    fun rejectsExportAndActionOnDifferentServices() {
        val services = listOf(
            PluginApkService(exported = false, declaresPluginAction = true),
            PluginApkService(exported = true, declaresPluginAction = false)
        )
        assertRejection("未声明插件服务", valid.copy(services = services))
    }

    @Test
    fun rejectsUnknownSigner() {
        assertRejection("签名不受信任", valid.copy(signerCertificateSha256 = setOf(untrustedSigner)))
    }

    @Test
    fun rejectsMissingSigners() {
        assertRejection("签名不受信任", valid.copy(signerCertificateSha256 = emptySet()))
    }

    @Test
    fun rejectsAdditionalUntrustedSigner() {
        assertRejection("签名不受信任", valid.copy(signerCertificateSha256 = setOf(trustedSigner, untrustedSigner)))
    }

    @Test
    fun acceptsNewPluginSignedByTrustedCertificate() {
        assertEquals(PluginImportResult.Accepted(plugin), validate(valid))
    }

    private fun assertRejection(reason: String, apk: PluginApkFacts?) {
        assertEquals(PluginImportResult.Rejected(reason), validate(apk))
    }

    private fun validate(apk: PluginApkFacts?, registered: Set<String> = emptySet()) =
        PluginImporter.validate(apk, host, registered, PluginImporter.PREVIEW_TRUSTED_CERTIFICATES)
}
