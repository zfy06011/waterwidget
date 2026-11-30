package com.water.widget.plugin

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import org.xmlpull.v1.XmlPullParser

internal class PluginImportException(message: String) : Exception(message)

internal object AndroidPluginApkReader {
    internal const val MAX_APK_BYTES = 100L * 1024L * 1024L
    private const val TEMP_PREFIX = "plugin-import-"

    fun read(context: Context, uri: Uri): PluginApkFacts? =
        read(context) { context.contentResolver.openInputStream(uri) }

    fun read(context: Context, openInput: () -> InputStream?): PluginApkFacts? {
        val apk = File.createTempFile(TEMP_PREFIX, ".apk", context.cacheDir)
        try {
            val input = openInput() ?: return null
            input.use { source ->
                apk.outputStream().use { destination ->
                    copyBounded(source, destination)
                }
            }
            if (apk.length() == 0L) return null
            return readArchive(context.packageManager, apk)
        } catch (error: PluginImportException) {
            throw error
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            return null
        } finally {
            // A failed delete is harmless to the import result; old leftovers are pruned next time.
            runCatching { apk.delete() }
            pruneStaleFiles(context.cacheDir)
        }
    }

    internal fun copyBounded(
        input: InputStream,
        output: OutputStream,
        maxBytes: Long = MAX_APK_BYTES,
        checkActive: () -> Unit = {}
    ): Long {
        require(maxBytes > 0)
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            checkActive()
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            total += count
            if (total > maxBytes) {
                throw PluginImportException("APK 文件超过 100 MB 导入上限")
            }
            output.write(buffer, 0, count)
        }
        return total
    }

    private fun pruneStaleFiles(cacheDir: File) {
        val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
        cacheDir.listFiles()
            ?.filter { it.isFile && it.name.startsWith(TEMP_PREFIX) && it.lastModified() < cutoff }
            ?.forEach { runCatching { it.delete() } }
    }

    @Suppress("DEPRECATION") // Android 13 archive verification also requires GET_SIGNATURES.
    private fun readArchive(manager: PackageManager, apk: File): PluginApkFacts? {
        val serviceFlags = PackageManager.GET_SERVICES or PackageManager.MATCH_DISABLED_COMPONENTS
        val signedFlags = serviceFlags or PackageManager.GET_SIGNATURES or PackageManager.GET_SIGNING_CERTIFICATES
        val signed = manager.getPackageArchiveInfo(
            apk.path,
            PackageManager.PackageInfoFlags.of(signedFlags.toLong())
        )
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
            manager.getResourcesForApplication(application).assets
                .openXmlResourceParser("AndroidManifest.xml").use { pluginActionServices(it, packageName) }
        } else {
            emptySet()
        }
        val signingInfo = signed?.signingInfo
        val currentSigners = signingInfo?.apkContentsSigners.orEmpty()
            .mapTo(mutableSetOf()) { PluginImporter.fingerprint(it.toByteArray()) }
        val signingHistory = signingInfo?.signingCertificateHistory.orEmpty()
            .mapTo(mutableSetOf()) { PluginImporter.fingerprint(it.toByteArray()) }
            .ifEmpty { currentSigners }
        return PluginApkFacts(
            packageName = packageName,
            services = services.map { PluginApkService(it.exported, it.name in actionServices) },
            signerCertificateSha256 = currentSigners,
            signingCertificateHistorySha256 = signingHistory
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
