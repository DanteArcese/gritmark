package dev.gritmark.core.feedback

import android.content.Context
import android.os.Build
import dev.gritmark.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant

/**
 * Keeps the stack trace of the last crash on the phone so it can be attached to a bug report.
 * Contains only technical details (code locations), never the user's logged data.
 */
object CrashLog {
    private fun file(context: Context) = File(context.filesDir, "last-crash.txt")

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { file(app).writeText(format(thread.name, error, System.currentTimeMillis())) }
            previous?.uncaughtException(thread, error)
        }
    }

    fun read(context: Context): String? = file(context).takeIf { it.exists() }?.readText()
    fun clear(context: Context) { file(context).delete() }

    fun format(thread: String, error: Throwable, at: Long): String {
        val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
        return buildString {
            appendLine("Crashed at ${Instant.ofEpochMilli(at)} on thread \"$thread\"")
            appendLine("Gritmark ${BuildConfig.VERSION_NAME} (build ${BuildConfig.BUILD_NUMBER})")
            appendLine()
            append(trace.take(MAX_TRACE))
        }
    }

    fun deviceInfo() = "Gritmark ${BuildConfig.VERSION_NAME} (build ${BuildConfig.BUILD_NUMBER}) · " +
        "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

    private const val MAX_TRACE = 6000
}

/** Builds a pre-filled "new issue" link; the user reviews and submits it on GitHub. */
object FeedbackLink {
    enum class Kind(val title: String, val label: String) { BUG("Bug", "bug"), IDEA("Idea", "enhancement") }

    fun build(repo: String, kind: Kind, summary: String, details: String, device: String?, crash: String?): String {
        val body = buildString {
            appendLine(details.ifBlank { "(no details)" })
            if (device != null) { appendLine(); appendLine("**Device:** $device") }
            if (crash != null) {
                appendLine(); appendLine("<details><summary>Crash report</summary>"); appendLine()
                appendLine("```"); appendLine(crash.trim()); appendLine("```"); appendLine("</details>")
            }
            appendLine(); append("_Sent from Gritmark's in-app feedback._")
        }
        val title = "${kind.title}: ${summary.ifBlank { "Feedback from the app" }}".take(120)
        return "https://github.com/$repo/issues/new?template=in-app-feedback.md" +
            "&labels=" + enc(kind.label) + "&title=" + enc(title) + "&body=" + enc(body.take(MAX_BODY))
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    /** Keeps the URL well under browser/GitHub limits (~8 KB). */
    private const val MAX_BODY = 5500
}
