package com.water.widget.plugin

import com.water.widget.wplug.WplugBundle
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal object GitHubPluginSource {
    data class Asset(val name: String, val url: URI, val size: Long? = null)

    private enum class AssetType(val extension: String, val maxBytes: Long) {
        APK("apk", AndroidPluginApkReader.MAX_APK_BYTES),
        WPLUG("wplug", WplugBundle.MAX_BUNDLE_BYTES);

        fun accepts(name: String) = name.length in (extension.length + 2)..255 &&
            '/' !in name && name.endsWith(".$extension", ignoreCase = true)
    }

    data class Source(
        val owner: String,
        val repository: String,
        val tag: String?,
        val asset: Asset?
    ) {
        val label: String get() = "$owner/$repository" + (tag?.let { " · $it" } ?: "")
        val releaseApi: URI get() = URI(
            "https://api.github.com/repos/$owner/$repository/releases/" +
                (tag?.let { "tags/${encode(it)}" } ?: "latest")
        )
    }

    private val ownerPattern = Regex("[A-Za-z0-9][A-Za-z0-9-]{0,38}")
    private val repoPattern = Regex("[A-Za-z0-9_.-]{1,100}")
    private val downloadHosts = setOf(
        "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
    )
    private const val METADATA_LIMIT = 2L * 1024L * 1024L
    private const val TIMEOUT_MS = 12_000

    fun parse(input: String): Source? = parse(input, AssetType.APK)
    fun parseWplug(input: String): Source? = parse(input, AssetType.WPLUG)

    private fun parse(input: String, type: AssetType): Source? {
        if (input.length > 2_048) return null
        val uri = runCatching { URI(input.trim()) }.getOrNull() ?: return null
        if (!isHttps(uri, setOf("github.com")) || uri.rawQuery != null || uri.rawFragment != null) return null
        val parts = uri.rawPath.trimEnd('/').removePrefix("/").split('/')
            .map { decode(it) ?: return null }
        if (parts.size < 2) return null
        val owner = parts[0]
        val repository = parts[1].removeSuffix(".git")
        if (!ownerPattern.matches(owner) || !repoPattern.matches(repository) ||
            repository == "." || repository == ".."
        ) return null

        val tail = parts.drop(2)
        val root = "https://github.com/$owner/$repository"
        return when {
            tail.isEmpty() || tail == listOf("releases") || tail == listOf("releases", "latest") ->
                Source(owner, repository, null, null)
            tail.size == 3 && tail.take(2) == listOf("releases", "tag") && isTag(tail[2]) ->
                Source(owner, repository, tail[2], null)
            tail.size == 4 && tail.take(2) == listOf("releases", "download") &&
                isTag(tail[2]) && type.accepts(tail[3]) ->
                Source(owner, repository, tail[2], Asset(
                    tail[3], URI("$root/releases/download/${encode(tail[2])}/${encode(tail[3])}")
                ))
            tail.size == 4 && tail.take(3) == listOf("releases", "latest", "download") &&
                type.accepts(tail[3]) ->
                Source(owner, repository, null, Asset(
                    tail[3], URI("$root/releases/latest/download/${encode(tail[3])}")
                ))
            else -> null
        }
    }

    suspend fun assets(source: Source): List<Asset> = assets(source, AssetType.APK)
    suspend fun wplugAssets(source: Source): List<Asset> = assets(source, AssetType.WPLUG)

    private suspend fun assets(source: Source, type: AssetType): List<Asset> = withContext(Dispatchers.IO) {
        if (source.tag != null) source.asset?.let { return@withContext listOf(it) }
        val context = currentCoroutineContext()
        val json = try {
            get(source.releaseApi, setOf("api.github.com"), METADATA_LIMIT, context::ensureActive) { stream ->
                val data = ByteArrayOutputStream()
                AndroidPluginApkReader.copyBounded(stream, data, METADATA_LIMIT) { context.ensureActive() }
                JSONObject(data.toString(Charsets.UTF_8.name()))
            }
        } catch (error: org.json.JSONException) {
            throw PluginImportException("GitHub 返回了无法读取的发行版信息")
        }
        releaseAssets(source, json, type)
    }

    internal fun releaseAssets(source: Source, json: JSONObject): List<Asset> = releaseAssets(source, json, AssetType.APK)
    internal fun wplugReleaseAssets(source: Source, json: JSONObject): List<Asset> = releaseAssets(source, json, AssetType.WPLUG)

    private fun releaseAssets(source: Source, json: JSONObject, type: AssetType): List<Asset> {
        val entries = json.optJSONArray("assets") ?: return emptyList()
        val releaseTag = json.optString("tag_name")
        if (json.optBoolean("draft") || !isTag(releaseTag) ||
            (source.tag != null && releaseTag != source.tag)
        ) return emptyList()
        return (0 until entries.length()).mapNotNull { index ->
            val item = entries.optJSONObject(index) ?: return@mapNotNull null
            val candidate = parse(item.optString("browser_download_url"), type) ?: return@mapNotNull null
            val asset = candidate.asset ?: return@mapNotNull null
            val size = item.optLong("size", -1)
            if (!candidate.owner.equals(source.owner, ignoreCase = true) ||
                !candidate.repository.equals(source.repository, ignoreCase = true) ||
                candidate.tag != releaseTag || item.optString("state") != "uploaded" ||
                (source.asset != null && asset.name != source.asset.name) ||
                size !in 1..type.maxBytes
            ) return@mapNotNull null
            asset.copy(size = size)
        }.distinctBy { it.url }
    }

    fun <T> withApk(asset: Asset, checkActive: () -> Unit, consume: (InputStream) -> T): T =
        withAsset(asset, AssetType.APK, checkActive, consume)

    fun <T> withWplug(asset: Asset, checkActive: () -> Unit, consume: (InputStream) -> T): T =
        withAsset(asset, AssetType.WPLUG, checkActive, consume)

    private fun <T> withAsset(asset: Asset, type: AssetType, checkActive: () -> Unit, consume: (InputStream) -> T): T {
        // The asset is still validated here even if another caller constructs the value.
        val url = parse(asset.url.toString(), type)?.asset?.url
            ?: throw PluginImportException("只支持 GitHub Release 的 .${type.extension} 下载链接")
        return get(url, downloadHosts, type.maxBytes, checkActive, consume)
    }

    private fun <T> get(
        initial: URI, allowedHosts: Set<String>, maxBytes: Long,
        checkActive: () -> Unit, consume: (InputStream) -> T
    ): T {
        var url = initial
        val deadline = System.nanoTime() + 90_000_000_000L
        fun checkDeadline() {
            checkActive()
            if (System.nanoTime() > deadline) throw PluginImportException("获取 GitHub 文件超时")
        }
        try {
            repeat(6) {
                checkDeadline()
                if (!isHttps(url, allowedHosts)) throw PluginImportException("GitHub 下载地址跳转到了不支持的站点")
                val connection = url.toURL().openConnection() as HttpsURLConnection
                try {
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = TIMEOUT_MS
                    connection.readTimeout = TIMEOUT_MS
                    connection.setRequestProperty("User-Agent", "WaterWidget-PluginImport")
                    if (url.host.equals("api.github.com", ignoreCase = true)) {
                        connection.setRequestProperty("Accept", "application/vnd.github+json")
                    }
                    when (val status = connection.responseCode) {
                        301, 302, 303, 307, 308 -> {
                            val location = connection.getHeaderField("Location")
                                ?: throw PluginImportException("GitHub 下载地址缺少跳转目标")
                            url = runCatching { url.resolve(location) }.getOrNull()
                                ?: throw PluginImportException("GitHub 返回了无效的跳转目标")
                        }
                        200 -> {
                            if (connection.contentLengthLong > maxBytes) {
                                throw PluginImportException("GitHub 文件超过导入大小上限")
                            }
                            return connection.inputStream.use { input ->
                                consume(object : InputStream() {
                                    private var bytesRead = 0L

                                    override fun read(): Int {
                                        checkDeadline()
                                        return readNetwork { input.read() }.also { if (it >= 0) addBytes(1) }
                                    }

                                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                                        checkDeadline()
                                        return readNetwork { input.read(buffer, offset, length) }.also { if (it > 0) addBytes(it) }
                                    }

                                    private fun addBytes(count: Int) {
                                        bytesRead += count
                                        if (bytesRead > maxBytes) throw PluginImportException("GitHub 文件超过导入大小上限")
                                    }

                                    private fun readNetwork(read: () -> Int): Int = try {
                                        read()
                                    } catch (error: IOException) {
                                        checkActive()
                                        throw PluginImportException("GitHub 下载中断，请检查网络后重试")
                                    }
                                })
                            }
                        }
                        404 -> throw PluginImportException("找不到公开的 GitHub 发行版或插件文件")
                        403, 429 -> throw PluginImportException("GitHub 拒绝访问或请求过多，请稍后再试")
                        else -> throw PluginImportException("GitHub 请求失败（HTTP $status）")
                    }
                } finally {
                    connection.disconnect()
                }
            }
        } catch (error: IOException) {
            checkActive()
            throw PluginImportException("无法连接 GitHub，请检查网络后重试")
        }
        throw PluginImportException("GitHub 下载地址跳转次数过多")
    }

    private fun isHttps(uri: URI, allowedHosts: Set<String>): Boolean =
        uri.scheme.equals("https", ignoreCase = true) &&
            uri.host?.lowercase(Locale.ROOT)?.let { it in allowedHosts } == true &&
            uri.rawUserInfo == null &&
            (uri.port == -1 || uri.port == 443) && uri.rawFragment == null

    private fun isTag(tag: String): Boolean =
        tag.length in 1..255 && tag.split('/').all { it.isNotEmpty() && it != "." && it != ".." }

    private fun decode(part: String): String? =
        runCatching { URLDecoder.decode(part.replace("+", "%2B"), Charsets.UTF_8.name()) }
            .getOrNull()?.takeUnless { text -> text.any { it.isISOControl() || it == '\\' } }

    private fun encode(part: String): String =
        URLEncoder.encode(part, Charsets.UTF_8.name()).replace("+", "%20")
}
