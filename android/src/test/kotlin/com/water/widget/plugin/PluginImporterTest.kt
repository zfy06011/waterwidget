package com.water.widget.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginImporterTest {
    private val host = "com.water.widget"
    private val plugin = "com.water.widget.plugin.water"
    private val signer = "a".repeat(64)
    private val rotatedSigner = "b".repeat(64)
    private val unrelatedSigner = "c".repeat(64)
    private val valid = PluginApkFacts(
        packageName = plugin,
        services = listOf(PluginApkService(exported = true, declaresPluginAction = true)),
        signerCertificateSha256 = setOf(signer),
        signingCertificateHistorySha256 = setOf(signer)
    )

    @Test
    fun rejectsUnparseableArchive() {
        assertEquals(PluginImportResult.Rejected("不是有效的安装包"), validate(null))
    }

    @Test
    fun rejectsBlankPackageName() {
        assertEquals(
            PluginImportResult.Rejected("不是有效的安装包"),
            validate(valid.copy(packageName = " "))
        )
    }

    @Test
    fun rejectsWrongPackagePrefix() {
        assertEquals(
            PluginImportResult.Rejected("包名不符合插件命名规则"),
            validate(valid.copy(packageName = "com.water.widget.plugins.water"))
        )
    }

    @Test
    fun rejectsHostPackage() {
        assertEquals(
            PluginImportResult.Rejected("不能导入宿主自身"),
            validate(valid.copy(packageName = host))
        )
    }

    @Test
    fun rejectsMissingService() {
        assertEquals(
            PluginImportResult.Rejected("未声明插件服务"),
            validate(valid.copy(services = emptyList()))
        )
    }

    @Test
    fun rejectsExportAndActionOnDifferentServices() {
        val services = listOf(
            PluginApkService(exported = false, declaresPluginAction = true),
            PluginApkService(exported = true, declaresPluginAction = false)
        )
        assertEquals(
            PluginImportResult.Rejected("未声明插件服务"),
            validate(valid.copy(services = services))
        )
    }

    @Test
    fun rejectsMultiplePluginServices() {
        assertEquals(
            PluginImportResult.Rejected("插件只能声明一个服务入口"),
            validate(
                valid.copy(
                    services = listOf(
                        PluginApkService(exported = true, declaresPluginAction = true),
                        PluginApkService(exported = true, declaresPluginAction = true)
                    )
                )
            )
        )
    }

    @Test
    fun rejectsMissingSigner() {
        assertEquals(
            PluginImportResult.Rejected("APK 缺少有效签名"),
            validate(valid.copy(signerCertificateSha256 = emptySet()))
        )
    }

    @Test
    fun rejectsMalformedSignerFingerprint() {
        assertEquals(
            PluginImportResult.Rejected("APK 缺少有效签名"),
            validate(valid.copy(signerCertificateSha256 = setOf("not-a-sha256")))
        )
    }

    @Test
    fun validThirdPartyApkRequiresExplicitTrust() {
        assertEquals(
            PluginImportResult.NeedsTrust(plugin, setOf(signer), previouslyTrusted = false),
            validate(valid)
        )
    }

    @Test
    fun exactTrustedSignerMatches() {
        assertTrue(PluginImporter.signerMatches(setOf(signer), setOf(signer), setOf(signer)))
    }

    @Test
    fun verifiedSingleSignerRotationMatchesTrustedLineage() {
        assertTrue(
            PluginImporter.signerMatches(
                currentSigners = setOf(rotatedSigner),
                signingHistory = setOf(signer, rotatedSigner),
                trustedSigners = setOf(signer)
            )
        )
    }

    @Test
    fun unrelatedSignerCannotClaimTrustedLineage() {
        assertFalse(
            PluginImporter.signerMatches(
                currentSigners = setOf(unrelatedSigner),
                signingHistory = setOf(unrelatedSigner),
                trustedSigners = setOf(signer)
            )
        )
    }

    @Test
    fun multipleSignersRequireExactSignerSet() {
        val current = setOf(signer, rotatedSigner)
        assertTrue(PluginImporter.signerMatches(current, current, current))
        assertFalse(PluginImporter.signerMatches(current, current + unrelatedSigner, setOf(signer)))
    }

    private fun validate(apk: PluginApkFacts?) = PluginImporter.validate(apk, host)
}
