package com.nshepperd.escript.net

import com.nshepperd.escript.data.ScriptStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Fetches an eScript token page and makes a best-effort attempt to read the
 * script's state and medication details out of the HTML.
 *
 * The token pages are served by the prescription delivery services (eRx et al)
 * and are not a stable API, so everything here is defensive: if nothing can be
 * parsed the script simply keeps its current state.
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

        val text = stripHtml(body)
        val (status, detail) = detectStatus(text)
        PageInfo(
            reachable = true,
            detectedStatus = status,
            statusDetail = detail,
            medText = findMedicationText(text),
        )
    }

    private fun stripHtml(html: String): String =
        html.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ")
            .replace(Regex("<[^>]+>"), "\n")
            .replace("&amp;", "&").replace("&nbsp;", " ")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&#39;", "'").replace("&quot;", "\"")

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
     * Look for a line that reads like a medication description, e.g.
     * "amoxicillin 500 mg capsule, 20" — a drug name followed by a strength.
     */
    private fun findMedicationText(text: String): String? =
        text.lineSequence()
            .map { it.replace(Regex("\\s+"), " ").trim() }
            .filter { it.length in 8..120 }
            .firstOrNull { MED_RE.containsMatchIn(it) }

    companion object {
        private const val USER_AGENT = "Mozilla/5.0 (Android) eScripts/1.0"

        val defaultClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        private val MED_RE = Regex(
            """(?i)\b[a-z][a-z\- ]{2,40}\s\d+(\.\d+)?\s?(mg|mcg|microgram(s)?|g|mL|international units?|IU|%)\b"""
        )

        /** Ordered: more specific phrases first. */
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
