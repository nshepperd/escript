package com.nshepperd.escript.net

import com.nshepperd.escript.data.ScriptStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Gets an eScript token page and tries to read the script status and the
 * medication details from the HTML.
 *
 * The token pages are not a stable API. If the parse finds no data, the
 * script keeps its current state.
 */
class ScriptFetcher(
    private val client: OkHttpClient = defaultClient,
) {
    data class PageInfo(
        val reachable: Boolean,
        val detectedStatus: ScriptStatus? = null,
        val statusDetail: String? = null,
        val medText: String? = null,
    )

    suspend fun fetch(url: String): PageInfo = withContext(Dispatchers.IO) {
        val body = runCatching {
            client.newCall(
                Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .build()
            ).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext PageInfo(reachable = false)
                resp.body?.string().orEmpty()
            }
        }.getOrElse { return@withContext PageInfo(reachable = false) }

        parseHtml(body)
    }

    internal fun parseHtml(html: String): PageInfo {
        val text = stripHtml(html)
        val (status, detail) = detectStatus(text)
        return PageInfo(
            reachable = true,
            detectedStatus = status,
            statusDetail = detail,
            medText = findMedicationText(html, text),
        )
    }

    private fun stripHtml(html: String): String =
        decodeEntities(
            html.replace(SCRIPT_OR_STYLE_RE, " ")
                .replace(HTML_TAG_RE, "\n")
        )

    private fun decodeEntities(text: String): String =
        text.replace("&amp;", "&").replace("&nbsp;", " ")
            .replace("&lt;", "<").replace("&gt;", ">")
            .replace("&#39;", "'").replace("&quot;", "\"")

    private fun detectStatus(text: String): Pair<ScriptStatus?, String?> {
        val lower = text.lowercase()
        for ((keyword, status) in STATUS_KEYWORDS) {
            val idx = lower.indexOf(keyword)
            if (idx >= 0) {
                val detail = text.substring(
                    (idx - 40).coerceAtLeast(0),
                    (idx + keyword.length + 40).coerceAtMost(text.length),
                ).replace(Regex("\\s+"), " ").trim()
                return status to detail
            }
        }
        return null to null
    }

    /**
     * Finds the medication line on a token page, for example
     * "amoxicillin 500 mg capsule, 20" or "Insulin aspart Vial 100U/mL 5x10mL".
     *
     * Prefers eRx-style `<h3>` headings that match [MED_RE], then falls back to
     * any plain-text line matching [MED_RE], and finally to a non-boilerplate `<h3>`.
     */
    private fun findMedicationText(html: String, plainText: String): String? {
        val headings = extractHeadings(html)
        headings.firstOrNull { MED_RE.containsMatchIn(it) }?.let { return it }

        plainText.lineSequence()
            .map { it.replace(WHITESPACE_RE, " ").trim() }
            .filter { it.length in 8..120 }
            .firstOrNull { MED_RE.containsMatchIn(it) }
            ?.let { return it }

        return headings.firstOrNull { isPlausibleMedicationHeading(it) }
    }

    private fun extractHeadings(html: String): List<String> {
        val cleaned = html.replace(SCRIPT_OR_STYLE_RE, " ")
        return H3_RE.findAll(cleaned)
            .map { m ->
                decodeEntities(m.groupValues[1].replace(HTML_TAG_RE, " "))
                    .replace(WHITESPACE_RE, " ")
                    .trim()
            }
            .filter { it.length in 3..120 }
            .toList()
    }

    private fun isPlausibleMedicationHeading(heading: String): Boolean {
        if (!heading.any { it.isLetter() }) return false
        if (heading.contains('?') || heading.contains('!')) return false
        if (heading.split(' ').size > 12) return false
        if (detectStatus(heading).first != null) return false
        val lower = heading.lowercase()
        return BOILERPLATE_HEADING_PREFIXES.none { lower.startsWith(it) } &&
            BOILERPLATE_HEADING_TERMS.none { lower.contains(it) }
    }

    companion object {
        private const val USER_AGENT = "Mozilla/5.0 (Android) eScripts/1.0"

        val defaultClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        private val SCRIPT_OR_STYLE_RE = Regex("(?is)<(script|style)[^>]*>.*?</\\1>")
        private val HTML_TAG_RE = Regex("<[^>]+>")
        private val H3_RE = Regex("""(?is)<h3\b[^>]*>(.*?)</h3>""")
        private val WHITESPACE_RE = Regex("""\s+""")

        private val MED_RE = Regex(
            """(?i)\b[a-z][a-z\- +]{2,40}\s(?:\d+\s?[x×]\s?)?\d+(?:\.\d+)?\s?(?:mg|mcg|ug|µg|micrograms?|g|mL|international units?|units?|IU|U|mmol|mEq|%)(?![a-zA-Z0-9])"""
        )

        private val BOILERPLATE_HEADING_PREFIXES = listOf(
            "electronic prescription",
            "eprescription",
            "prescription",
            "this prescription",
            "your prescription",
            "erx",
            "error",
            "sorry",
            "not found",
            "invalid",
            "unable to",
            "privacy notice",
        )

        private val BOILERPLATE_HEADING_TERMS = listOf(
            "copy token",
            "prescription date",
            "supplies remaining",
            "repeats remaining",
        )

        /** The more specific phrases come first. */
        private val STATUS_KEYWORDS: List<Pair<String, ScriptStatus>> = listOf(
            "has been dispensed" to ScriptStatus.DISPENSED,
            "already been dispensed" to ScriptStatus.DISPENSED,
            "fully dispensed" to ScriptStatus.DISPENSED,
            "no remaining repeats" to ScriptStatus.DISPENSED,
            "no repeats remaining" to ScriptStatus.DISPENSED,
            "has expired" to ScriptStatus.EXPIRED,
            "prescription expired" to ScriptStatus.EXPIRED,
            "expired on" to ScriptStatus.EXPIRED,
            "has been cancelled" to ScriptStatus.CANCELLED,
            "has been ceased" to ScriptStatus.CANCELLED,
            "cancelled by" to ScriptStatus.CANCELLED,
            "no longer active" to ScriptStatus.CANCELLED,
            "no longer valid" to ScriptStatus.CANCELLED,
        )
    }
}
