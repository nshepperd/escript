package com.nshepperd.escript.token

import java.net.URI

/**
 * Extracts Australian eScript token URLs from free text (SMS bodies, pasted text,
 * scanned QR contents).
 *
 * An electronic prescription token is delivered as a URL (also encoded in the QR
 * code) whose last path segment is the token id, e.g.
 * `https://ausscripts.erx.com.au/scripts/CXQ0EBGX0F0PDDDGE0`.
 */
object TokenParser {

    data class Parsed(val token: String, val url: String, val context: String? = null)

    /** Hosts (or host substrings) known to serve eScript token pages. */
    private val KNOWN_HOSTS = listOf(
        "erx.com.au",
        "medisecure.com.au",
        "escriptlink",
        "escript",
    )

    /** Words that suggest an SMS is about a prescription, for the heuristic path. */
    private val CONTEXT_WORDS = listOf(
        "escript", "e-script", "prescription", "pharmacy", "medication", "medicine", "script",
    )

    private val URL_RE = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    /** Token ids are longish alphanumeric strings containing both letters and digits. */
    private val TOKEN_RE = Regex("""^(?=.*[A-Za-z])(?=.*\d)[A-Za-z0-9]{12,25}$""")

    /**
     * Extract all eScript tokens from [text].
     *
     * @param strict when true (automatic SMS import), unknown hosts are only accepted
     *   if the surrounding text looks prescription-related. When false (manual paste,
     *   QR scan, share), any URL ending in a token-shaped path segment is accepted.
     */
    fun extract(text: String, strict: Boolean): List<Parsed> {
        val contextual = CONTEXT_WORDS.any { text.contains(it, ignoreCase = true) }
        return URL_RE.findAll(text)
            .mapNotNull { m -> parseUrl(m.value.trimEnd('.', ',', ')', ']', '>', '!', '?'), strict, contextual) }
            .distinctBy { it.token }
            .map { it.copy(context = text.take(500)) }
            .toList()
    }

    private fun parseUrl(raw: String, strict: Boolean, contextual: Boolean): Parsed? {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        val segment = uri.path?.trimEnd('/')?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: return null
        val tokenLike = TOKEN_RE.matches(segment)
        val knownHost = KNOWN_HOSTS.any { host == it || host.endsWith(".$it") || host.contains(it) }

        return when {
            knownHost -> Parsed(segment, raw)
            tokenLike && (!strict || contextual) -> Parsed(segment, raw)
            else -> null
        }
    }
}
