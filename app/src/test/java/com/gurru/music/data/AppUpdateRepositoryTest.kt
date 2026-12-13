package com.gurru.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateRepositoryTest {

    @Test
    fun `isRemoteVersionNewer compares semantic and build segments correctly`() {
        assertTrue(AppUpdateRepository.isRemoteVersionNewer("1.0", "v1.0.56"))
        assertTrue(AppUpdateRepository.isRemoteVersionNewer("1.0.56", "v1.0.57"))
        assertFalse(AppUpdateRepository.isRemoteVersionNewer("1.0.56", "v1.0.56"))
        assertFalse(AppUpdateRepository.isRemoteVersionNewer("1.0.58", "v1.0.56"))
        assertTrue(AppUpdateRepository.isRemoteVersionNewer("1.0.9", "v1.0.10"))
        assertTrue(AppUpdateRepository.isRemoteVersionNewer("1.0.56", "v1.1.0"))
        assertTrue(AppUpdateRepository.isRemoteVersionNewer("1.1.0", "v2.0.0"))
    }

    @Test
    fun `parseLatestReleaseJson parses valid release with apk asset`() {
        val json = """
            {
              "tag_name": "v1.0.57",
              "name": "Gurru Music v1.0.57",
              "draft": false,
              "prerelease": false,
              "html_url": "https://github.com/jhhonathan1996201/gurru-music-native/releases/tag/v1.0.57",
              "body": "Actualizaciones dentro de la app.\r\nMejoras generales.",
              "assets": [
                {
                  "name": "checksums.txt",
                  "size": 128,
                  "browser_download_url": "https://github.com/jhhonathan1996201/gurru-music-native/releases/download/v1.0.57/checksums.txt"
                },
                {
                  "name": "gurru-music-v1.0.57-release.apk",
                  "size": 19500000,
                  "browser_download_url": "https://github.com/jhhonathan1996201/gurru-music-native/releases/download/v1.0.57/gurru-music-v1.0.57-release.apk"
                }
              ]
            }
        """.trimIndent()

        val parsed = AppUpdateRepository.parseLatestReleaseJson(json)
        assertNotNull(parsed)
        assertEquals("v1.0.57", parsed!!.tagName)
        assertEquals("1.0.57", parsed.versionName)
        assertEquals("Gurru Music v1.0.57", parsed.releaseTitle)
        assertEquals("Actualizaciones dentro de la app.\nMejoras generales.", parsed.releaseNotes)
        assertEquals("gurru-music-v1.0.57-release.apk", parsed.apkFileName)
        assertEquals(19500000L, parsed.apkSizeBytes)
        assertEquals(
            "https://github.com/jhhonathan1996201/gurru-music-native/releases/download/v1.0.57/gurru-music-v1.0.57-release.apk",
            parsed.apkDownloadUrl
        )
    }

    @Test
    fun `parseLatestReleaseJson rejects draft prerelease missing apk insecure url and invalid json`() {
        val draftJson = """
            {
              "tag_name": "v1.0.57",
              "draft": true,
              "prerelease": false,
              "assets": [
                {
                  "name": "app.apk",
                  "size": 19500000,
                  "browser_download_url": "https://example.com/app.apk"
                }
              ]
            }
        """.trimIndent()
        assertNull(AppUpdateRepository.parseLatestReleaseJson(draftJson))

        val prereleaseJson = """
            {
              "tag_name": "v1.0.57",
              "draft": false,
              "prerelease": true,
              "assets": [
                {
                  "name": "app.apk",
                  "size": 19500000,
                  "browser_download_url": "https://example.com/app.apk"
                }
              ]
            }
        """.trimIndent()
        assertNull(AppUpdateRepository.parseLatestReleaseJson(prereleaseJson))

        val noApkJson = """
            {
              "tag_name": "v1.0.57",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "source.zip",
                  "size": 1200,
                  "browser_download_url": "https://example.com/source.zip"
                }
              ]
            }
        """.trimIndent()
        assertNull(AppUpdateRepository.parseLatestReleaseJson(noApkJson))

        val insecureUrlJson = """
            {
              "tag_name": "v1.0.57",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "app.apk",
                  "size": 19500000,
                  "browser_download_url": "http://example.com/app.apk"
                }
              ]
            }
        """.trimIndent()
        assertNull(AppUpdateRepository.parseLatestReleaseJson(insecureUrlJson))

        assertNull(AppUpdateRepository.parseLatestReleaseJson("{not valid json"))
    }

    @Test
    fun `auto check interval allows quick foreground rechecks on startup`() {
        assertEquals(2L * 60L * 1000L, AppUpdateRepository.AUTO_CHECK_INTERVAL_MS)
    }
}
