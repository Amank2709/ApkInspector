package ai.protectt.apkinspector.util

/**
 * Failures from the analysis engines arrive as raw exception text full of internal class
 * names. This turns them into something a person can read.
 */
object Errors {

    private val NOISE = listOf(
        "jadx.api.security.impl.JadxSecurity" to "the XML hardening layer",
        "jadx.api." to "",
        "jadx.core." to "",
        "jadx." to "",
        "com.android.tools.smali." to "",
        "org.jf." to ""
    )

    private val FRIENDLY = mapOf(
        "NoClassDefFoundError" to "An engine component could not start on this device.",
        "OutOfMemoryError" to "This APK is too large to hold in memory all at once.",
        "StackOverflowError" to "The code in this class nests too deeply to analyse."
    )

    /** A short, self-contained sentence for the UI. */
    fun userMessage(error: Throwable?): String {
        if (error == null) return "Something went wrong."
        FRIENDLY[error.javaClass.simpleName]?.let { return it + limitDetail(error) }
        val raw = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
        return clean(raw)
    }

    private fun limitDetail(error: Throwable): String {
        val detail = error.message?.takeIf { it.isNotBlank() } ?: return ""
        val cleaned = clean(detail)
        return if (cleaned.length > 120) "" else "\n\n$cleaned"
    }

    /** Strips internal package names so the text reads like part of this app. */
    fun clean(message: String): String {
        var out = message
        for ((needle, replacement) in NOISE) {
            out = out.replace(needle, replacement)
        }
        return out.trim().ifEmpty { "Unknown error" }
    }
}
