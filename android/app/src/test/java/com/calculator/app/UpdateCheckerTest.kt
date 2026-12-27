package com.calculator.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {
    @Test
    fun comparesVersionsLikeTheWindowsApp() {
        assertTrue(UpdateChecker.isNewer("1.3.15", "1.3.14"))
        assertTrue(UpdateChecker.isNewer("1.4.0", "1.3.99"))
        assertTrue(UpdateChecker.isNewer("2.0", "1.9.9"))
        assertFalse(UpdateChecker.isNewer("1.3.14", "1.3.14"))
        assertFalse(UpdateChecker.isNewer("1.3.9", "1.3.14"))
        assertFalse(UpdateChecker.isNewer("1.3", "1.3.0"))
    }

    @Test
    fun readsVersionAndApkFromRelease() {
        val json = """
            {"tag_name":"v1.3.15","html_url":"https://github.com/o/r/releases/tag/v1.3.15","assets":[
              {"name":"Calculator.exe","size":5,"browser_download_url":"https://x/Calculator.exe"},
              {"name":"Calculatory-1.3.15.apk","size":2451707,"browser_download_url":"https://x/Calculatory-1.3.15.apk"}
            ]}
        """.trimIndent()
        val release = UpdateChecker.parseRelease(json)
        assertEquals("1.3.15", release.version)
        assertEquals("https://github.com/o/r/releases/tag/v1.3.15", release.pageUrl)
        assertEquals("https://x/Calculatory-1.3.15.apk", release.apkUrl)
        assertEquals(2451707L, release.apkSize)
    }

    @Test
    fun releaseWithoutApkHasNoDownload() {
        val release = UpdateChecker.parseRelease("""{"tag_name":"1.3.12","html_url":"h","assets":[]}""")
        assertEquals("1.3.12", release.version)
        assertNull(release.apkUrl)
    }
}
