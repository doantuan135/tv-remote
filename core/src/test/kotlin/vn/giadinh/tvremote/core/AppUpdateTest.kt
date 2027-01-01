package vn.giadinh.tvremote.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppUpdateTest {
    @Test fun `compares semantic versions properly`() {
        assertTrue(AppUpdate.isNewer("1.3", "1.2"))
        assertTrue(AppUpdate.isNewer("v1.10", "1.2"))
        assertTrue(AppUpdate.isNewer("2.0", "1.9.9"))
        assertTrue(AppUpdate.isNewer("1.2.1", "1.2"))
        assertFalse(AppUpdate.isNewer("1.2", "1.2"))
        assertFalse(AppUpdate.isNewer("1.1", "1.2"))
        assertFalse(AppUpdate.isNewer("bad", "1.2"))
    }

    @Test fun `parses valid github release and rejects untrusted download urls`() {
        val good = """
            {
              "tag_name": "v1.3",
              "draft": false,
              "prerelease": false,
              "body": "Them cap nhat trong app",
              "assets": [
                {
                  "name": "tv-remote-v1.3.apk",
                  "size": 1625404,
                  "browser_download_url": "https://github.com/doantuan135/tv-remote/releases/download/v1.3/tv-remote-v1.3.apk"
                }
              ]
            }
        """.trimIndent()
        val parsed = AppUpdate.parseRelease(good)
        assertEquals(
            AppRelease(
                version = "1.3",
                tag = "v1.3",
                notes = "Them cap nhat trong app",
                apkUrl = "https://github.com/doantuan135/tv-remote/releases/download/v1.3/tv-remote-v1.3.apk",
                apkSize = 1625404L,
            ),
            parsed,
        )

        val evil = good.replace("https://github.com/doantuan135/tv-remote/releases/download/", "https://evil.example/download/")
        assertNull(AppUpdate.parseRelease(evil))
        assertNull(AppUpdate.parseRelease(good.replace("\"draft\": false", "\"draft\": true")))
    }
}
