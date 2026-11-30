package dev.gritmark.core.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The newest published GitHub release, reduced to what the updater needs. */
data class ReleaseInfo(
    val tag: String,
    val versionName: String,
    /** Workflow run number baked into the tag (v0.6.<build>); compared with BuildConfig.BUILD_NUMBER. */
    val buildNumber: Int,
    val apkUrl: String,
    val apkName: String,
    val apkSize: Long,
    val sha256Url: String?,
    val notes: String,
    val pageUrl: String,
)

object ReleaseParser {
    private val json = Json { ignoreUnknownKeys = true }
    private val tagPattern = Regex("""^v?(\d+\.\d+\.(\d+))$""")

    /** Parses GET /repos/{owner}/{repo}/releases/latest. Null if it has no usable APK. */
    fun parseLatest(body: String): ReleaseInfo? {
        val o = json.parseToJsonElement(body) as? JsonObject ?: return null
        if (o.bool("draft") == true || o.bool("prerelease") == true) return null
        val tag = o.str("tag_name") ?: return null
        val m = tagPattern.matchEntire(tag) ?: return null
        val assets = (o["assets"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val apk = assets.firstOrNull { it.str("name")?.endsWith(".apk") == true } ?: return null
        val apkName = apk.str("name")!!
        val sha = assets.firstOrNull { it.str("name") == "$apkName.sha256" }
        return ReleaseInfo(
            tag = tag,
            versionName = m.groupValues[1],
            buildNumber = m.groupValues[2].toInt(),
            apkUrl = apk.str("browser_download_url") ?: return null,
            apkName = apkName,
            apkSize = apk.str("size")?.toLongOrNull() ?: 0,
            sha256Url = sha?.str("browser_download_url"),
            notes = o.str("body").orEmpty(),
            pageUrl = o.str("html_url").orEmpty(),
        )
    }

    /** First hex token of a `sha256sum`-style file ("<hash>  name"). */
    fun parseSha256(text: String): String? =
        text.trim().split(Regex("\\s+")).firstOrNull()?.lowercase()?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.isString || it.content != "null" }?.content
    private fun JsonObject.bool(k: String) = (this[k] as? JsonPrimitive)?.content?.toBooleanStrictOrNull()
}
