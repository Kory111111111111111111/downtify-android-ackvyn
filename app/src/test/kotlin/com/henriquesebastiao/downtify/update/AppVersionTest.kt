package com.henriquesebastiao.downtify.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppVersionTest {
    @Test fun `compares semantic versions with and without v prefix`() {
        assertTrue(AppVersion.isNewer("v0.4.1", "0.4.0"))
        assertTrue(AppVersion.isNewer("0.5.0", "0.4.9"))
        assertTrue(AppVersion.isNewer("1.0.0", "0.9.9"))
        assertFalse(AppVersion.isNewer("v0.4.0", "0.4.0"))
        assertFalse(AppVersion.isNewer("0.3.9", "0.4.0"))
        assertTrue(AppVersion.isNewer("0.4.1", "0.4.1-beta1"))
        assertFalse(AppVersion.isNewer("0.4.1-beta1", "0.4.1"))
    }

    @Test fun `parses GitHub latest release JSON and finds APK asset`() {
        val json = """
            {
              "tag_name": "v0.4.1",
              "html_url": "https://github.com/example/repo/releases/tag/v0.4.1",
              "body": "M3E widgets and in-app updater",
              "assets": [
                {
                  "name": "downtify-android-v0.4.1.apk.sha256",
                  "size": 90,
                  "browser_download_url": "https://example.test/v0.4.1.apk.sha256"
                },
                {
                  "name": "downtify-android-v0.4.1.apk",
                  "size": 18500000,
                  "browser_download_url": "https://example.test/downtify-android-v0.4.1.apk"
                }
              ]
            }
        """.trimIndent()
        val parsed = AppUpdateManager.parseReleaseJson(json)
        assertNotNull(parsed)
        requireNotNull(parsed)
        assertEquals("0.4.1", parsed.version)
        assertEquals("v0.4.1", parsed.tagName)
        assertEquals("M3E widgets and in-app updater", parsed.releaseNotes)
        assertEquals("https://example.test/downtify-android-v0.4.1.apk", parsed.apkUrl)
        assertEquals(18_500_000L, parsed.apkSizeBytes)
    }
}
