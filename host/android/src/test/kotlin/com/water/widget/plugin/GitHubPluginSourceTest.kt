package com.water.widget.plugin

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GitHubPluginSourceTest {
    @Test
    fun wplugImportAcceptsOnlyBoundedReleasePackages() {
        val source = requireNotNull(GitHubPluginSource.parseWplug("https://github.com/example/campus"))
        val address = "https://github.com/example/campus/releases/download/v1/campus.wplug"
        assertEquals(address, GitHubPluginSource.parseWplug(address)?.asset?.url.toString())
        assertNull(GitHubPluginSource.parseWplug(address.replace(".wplug", ".apk")))
        assertNull(GitHubPluginSource.parse(address))

        fun asset(url: String, size: Long) = JSONObject().put("browser_download_url", url)
            .put("size", size).put("state", "uploaded")
        val latest = JSONObject().put("tag_name", "v1").put("assets", JSONArray(listOf(
            asset(address, 8 * 1024 * 1024L),
            asset(address.replace("campus.wplug", "oversized.wplug"), 8 * 1024 * 1024L + 1),
            asset(address.replace("/example/", "/different/"), 100),
            asset(address.replace(".wplug", ".apk"), 100),
        )))
        assertEquals(listOf("campus.wplug"), GitHubPluginSource.wplugReleaseAssets(source, latest).map { it.name })
    }

    @Test
    fun resolvesRepositoryAndTagsThroughGitHubApi() {
        val latest = requireNotNull(GitHubPluginSource.parse(" https://github.com/example/water.git/ "))
        assertEquals("https://api.github.com/repos/example/water/releases/latest", latest.releaseApi.toString())
        val tagged = requireNotNull(GitHubPluginSource.parse("https://github.com/example/water/releases/tag/preview%2Fv2"))
        assertEquals("https://api.github.com/repos/example/water/releases/tags/preview%2Fv2", tagged.releaseApi.toString())
    }

    @Test
    fun acceptsOnlyGitHubReleaseApkLinksOrRepositorySelectors() {
        val url = "https://github.com/example/water/releases/download/v1/a%2Bb.apk"
        val asset = requireNotNull(GitHubPluginSource.parse(url)?.asset)
        assertEquals("a+b.apk", asset.name)
        assertEquals(url, asset.url.toString())
        for (invalid in listOf(
            "http://github.com/example/water",
            "https://github.com.evil.invalid/example/water",
            "https://name@github.com/example/water",
            "https://github.com:8443/example/water",
            "https://github.com/example/water/blob/main/file.apk",
            "https://github.com/example/water/releases/download/v1/archive.zip",
            "https://github.com/example/%2e%2e/releases",
            "https://github.com/example/water/releases/download/v1/x%2Fy.apk"
        )) assertNull(invalid, GitHubPluginSource.parse(invalid))
    }

    @Test
    fun listsOnlyUploadedBoundedApksFromTheSelectedRelease() {
        val source = requireNotNull(GitHubPluginSource.parse("https://github.com/example/water"))
        val latestAsset = requireNotNull(GitHubPluginSource.parse(
            "https://github.com/example/water/releases/latest/download/second.apk"
        ))
        val assets = JSONArray()
        fun add(name: String, size: Long, owner: String = "example", tag: String = "v2", state: String = "uploaded") {
            assets.put(JSONObject().put("browser_download_url", "https://github.com/$owner/water/releases/download/$tag/$name")
                .put("size", size).put("state", state))
        }
        add("first.apk", 10)
        add("second.apk", 20)
        add("source.zip", 50)
        add("large.apk", AndroidPluginApkReader.MAX_APK_BYTES + 1)
        add("other.apk", 5, owner = "different")
        add("outdated.apk", 5, tag = "v1")
        add("pending.apk", 5, state = "open")
        val release = JSONObject().put("tag_name", "v2").put("assets", assets)
        assertEquals(listOf("first.apk", "second.apk"), GitHubPluginSource.releaseAssets(source, release).map { it.name })
        assertEquals(listOf("second.apk"), GitHubPluginSource.releaseAssets(latestAsset, release).map { it.name })
    }
}
