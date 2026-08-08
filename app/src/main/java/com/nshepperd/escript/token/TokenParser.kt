package com.nshepperd.escript.token

import java.net.URI

/**
 * Finds Australian eScript token URLs in free text (SMS bodies, pasted text,
 * scanned QR contents).
 *
 * A token comes as a URL. Its last path segment is the token id, for example
 * `https://ausscripts.erx.com.au/scripts/CXQ0EBGX0F0PDDDGE0`.
 */
object TokenParser {

    data class Parsed(val token: String, val url: String, val context: String? = null)

    /** Hosts (or host substrings) that serve eScript token pages. */
    private val KNOWN_HOSTS = listOf(
        "erx.com.au",
        "medisecure.com.au",
        "escriptlink",
        "escript",
    )

    /** Words that show an SMS refers to a prescription. */
    private val CONTEXT_WORDS = listOf(
        "escript", "e-script", "prescription", "pharmacy", "medication", "medicine", "script",
    )

    private val URL_RE = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    /** A token id is 12–25 alphanumeric characters and has letters and digits. */
    private val TOKEN_RE = Regex("""^(?=.*[A-Za-z])(?=.*\d)[A-Za-z0-9]{12,25}$""")

    /**
     * Gets all eScript tokens from [text].
     *
     * @param strict SMS import sets true: the parser accepts an unknown host only
     *   when the text refers to a prescription. Manual import (paste, QR scan,
     *   share) sets false: the parser accepts each URL with a token-shaped last
     *   segment.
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
