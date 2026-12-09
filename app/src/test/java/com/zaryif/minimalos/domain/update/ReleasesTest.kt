package com.zaryif.minimalos.domain.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleasesTest {
    @Test
    fun comparesVersionsAsNumbers() {
        assertTrue(Versions.isNewer("2.1.10", "2.1.9"))
        assertTrue(Versions.isNewer("v2.2.0", "2.1.2"))
        assertTrue(Versions.isNewer("3", "2.9.9"))
        assertFalse(Versions.isNewer("v2.1.2", "2.1.2"))
        assertFalse(Versions.isNewer("2.1.1", "2.1.2"))
        assertEquals(0, Versions.compare("2.1", "2.1.0"))
    }

    @Test
    fun preReleasesSortBeforeTheRelease() {
        assertTrue(Versions.isNewer("2.2.0", "2.2.0-beta"))
        assertFalse(Versions.isNewer("2.2.0-beta", "2.2.0"))
    }

    private val release = """
        {"tag_name":"v2.1.3","html_url":"https://github.com/MDelar/tilde-launcher/releases/tag/v2.1.3",
         "draft":false,"prerelease":false,"body":"Fixes things\n",
         "assets":[
           {"name":"Tilde-v2.1.3.apk","size":2200000,"browser_download_url":"https://github.com/x/Tilde-v2.1.3.apk"},
           {"name":"notes.txt","size":10,"browser_download_url":"https://github.com/x/notes.txt"}
         ]}
    """.trimIndent()

    @Test
    fun publicBuildGetsThePlainApk() {
        val r = ReleaseParser.parse(release, prayerBuild = false)!!
        assertEquals("2.1.3", r.version)
        assertEquals("Fixes things", r.notes)
        assertEquals("Tilde-v2.1.3.apk", r.apkName)
        assertEquals(2_200_000L, r.apkSize)
    }

    @Test
    fun prayerBuildIsSentToTheReleasePage() {
        val r = ReleaseParser.parse(release, prayerBuild = true)!!
        assertNull(r.apkUrl)
        assertEquals("https://github.com/MDelar/tilde-launcher/releases/tag/v2.1.3", r.pageUrl)
    }

    @Test
    fun skipsDraftsPreReleasesAndJunk() {
        assertNull(ReleaseParser.parse(release.replace("\"prerelease\":false", "\"prerelease\":true"), false))
        assertNull(ReleaseParser.parse("""{"message":"Not Found"}""", false))
        assertNull(ReleaseParser.parse("not json", false))
    }
}
