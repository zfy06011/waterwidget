package com.water.widget.plugin

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import org.xmlpull.v1.XmlPullParser

internal object AndroidPluginApkReader {
    fun read(context: Context, uri: Uri): PluginApkFacts? {
        return try {
            val apk = File.createTempFile("plugin-import-", ".apk", context.cacheDir)
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    apk.outputStream().use { output -> input.copyTo(output) }
                } ?: return null
                readArchive(context.packageManager, apk)
            } finally {
                apk.delete()
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            null
        }
    }

    @Suppress("DEPRECATION") // Android 13 archive verification also requires GET_SIGNATURES.
    private fun readArchive(manager: PackageManager, apk: File): PluginApkFacts? {
        val serviceFlags = PackageManager.GET_SERVICES or PackageManager.MATCH_DISABLED_COMPONENTS
        val signedFlags = serviceFlags or PackageManager.GET_SIGNATURES or PackageManager.GET_SIGNING_CERTIFICATES
        val signed = manager.getPackageArchiveInfo(apk.path, PackageManager.PackageInfoFlags.of(signedFlags.toLong()))
        // A parseable APK with an invalid or missing signature still needs a signature rejection.
        val info = signed ?: manager.getPackageArchiveInfo(
            apk.path,
            PackageManager.PackageInfoFlags.of(serviceFlags.toLong())
        ) ?: return null
        val packageName = info.packageName
        val services = info.services.orEmpty()
        val actionServices = if (services.any { it.exported } && !packageName.isNullOrBlank()) {
            val application = info.applicationInfo ?: return null
            application.sourceDir = apk.path
            application.publicSourceDir = apk.path
            // ServiceInfo contains the exported flag, but does not expose archive intent filters.
            manager.getResourcesForApplication(application).assets
                .openXmlResourceParser("AndroidManifest.xml").use { pluginActionServices(it, packageName) }
        } else {
            emptySet()
        }
        val sha256 = MessageDigest.getInstance("SHA-256")
        val signers = signed?.signingInfo?.apkContentsSigners.orEmpty().mapTo(mutableSetOf()) {
            sha256.digest(it.toByteArray()).joinToString("") { byte -> "%02x".format(byte) }
        }
        return PluginApkFacts(
            packageName,
            services.map { PluginApkService(it.exported, it.name in actionServices) },
            signers
        )
    }

    private fun pluginActionServices(xml: XmlPullParser, packageName: String): Set<String> = buildSet {
        val androidNamespace = "http://schemas.android.com/apk/res/android"
        var inApplication = false
        var service: String? = null
        var inIntentFilter = false
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType != XmlPullParser.START_TAG) continue
            when (xml.depth) {
                2 -> inApplication = xml.name == "application"
                3 -> service = if (inApplication && xml.name == "service") {
                    xml.getAttributeValue(androidNamespace, "name")
                } else {
                    null
                }
                4 -> inIntentFilter = xml.name == "intent-filter"
                5 -> {
                    val name = service ?: continue
                    if (inIntentFilter && xml.name == "action" &&
                        xml.getAttributeValue(androidNamespace, "name") == PluginContract.BIND_ACTION
                    ) {
                        add(when {
                            name.startsWith('.') -> packageName + name
                            '.' !in name -> "$packageName.$name"
                            else -> name
                        })
                    }
                }
            }
        }
    }
}
