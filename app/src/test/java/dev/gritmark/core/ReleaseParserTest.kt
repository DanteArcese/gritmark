package dev.gritmark.core

import dev.gritmark.core.update.ReleaseParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseParserTest {
    // Shape of GET /repos/{owner}/{repo}/releases/latest (trimmed to the fields we read).
    private fun release(tag: String, assets: String, draft: Boolean = false, pre: Boolean = false) = """
        {"tag_name":"$tag","name":"Gritmark $tag","draft":$draft,"prerelease":$pre,
         "html_url":"https://github.com/o/r/releases/tag/$tag","body":"- Fix things","published_at":"2026-11-30T14:00:00Z",
         "assets":[$assets]}
    """.trimIndent()
    private fun asset(name: String, size: Long = 100) =
        """{"name":"$name","size":$size,"content_type":"application/octet-stream","browser_download_url":"https://github.com/o/r/releases/download/x/$name"}"""

    @Test fun parsesBuildAndAssets() {
        val r = ReleaseParser.parseLatest(release("v0.6.42", asset("gritmark-0.6.42.apk", 27_000_000) + "," + asset("gritmark-0.6.42.apk.sha256", 90)))!!
        assertEquals(42, r.buildNumber)
        assertEquals("0.6.42", r.versionName)
        assertEquals("gritmark-0.6.42.apk", r.apkName)
        assertEquals(27_000_000L, r.apkSize)
        assertEquals("https://github.com/o/r/releases/download/x/gritmark-0.6.42.apk.sha256", r.sha256Url)
        assertEquals("- Fix things", r.notes)
    }

    @Test fun ignoresUnusableReleases() {
        assertNull(ReleaseParser.parseLatest(release("v0.6.1", asset("notes.txt"))))          // no APK
        assertNull(ReleaseParser.parseLatest(release("nightly", asset("a.apk"))))              // unknown tag scheme
        assertNull(ReleaseParser.parseLatest(release("v0.6.2", asset("a.apk"), draft = true)))
        assertNull(ReleaseParser.parseLatest(release("v0.6.3", asset("a.apk"), pre = true)))
        assertNull(ReleaseParser.parseLatest("""{"message":"Not Found"}"""))
    }

    @Test fun sha256File() {
        val h = "a".repeat(64)
        assertEquals(h, ReleaseParser.parseSha256("$h  gritmark-0.6.42.apk\n"))
        assertEquals(h, ReleaseParser.parseSha256(h.uppercase()))
        assertNull(ReleaseParser.parseSha256("not a hash"))
    }
}
