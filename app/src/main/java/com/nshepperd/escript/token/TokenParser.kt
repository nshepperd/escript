package com.nshepperd.escript.token

import java.net.URI

/**
 * Finds Australian eScript token URLs and bare tokens in free text (SMS bodies,
 * pasted text, scanned QR or Code 128 barcode contents).
 *
 * A token can arrive as a URL whose last path segment is the token id (for
 * example `https://ausscripts.erx.com.au/scripts/CXQ0EBGX0F0PDDDGE0`), or as a
 * bare 12–25 character alphanumeric token (the payload encoded in official
 * eScript QR codes and linear barcodes).
 *
 * Incoming SMS is untrusted: anyone who knows the number can send one. So the
 * strict mode used for SMS accepts allowlisted provider URLs only. Text in the
 * message cannot vouch for the link, because the sender writes that too.
 */
object TokenParser {

    data class Parsed(
        val token: String,
        val url: String,
        val context: String? = null,
        /** Originating SMS address, when known. Never authenticated — sender ids are spoofable. */
        val sender: String? = null,
    )

    /** Canonical eRx token page base URL used when importing a bare token. */
    const val DEFAULT_TOKEN_BASE_URL = "https://ausscripts.erx.com.au/scripts/"

    /**
     * Registrable domains that serve eScript token pages. A host matches only
     * when it equals one of these or is a subdomain of one.
     *
     * Add a provider here to let its links import automatically from SMS.
     * Links from anywhere else still import by paste, share or QR scan.
     */
    private val KNOWN_HOSTS = listOf(
        "erx.com.au",
        "medisecure.com.au",
        "escriptlink.com.au",
    )

    /** A token id is 12–25 alphanumeric characters and has letters and digits. */
    private val TOKEN_RE = Regex("""^(?=.*[A-Za-z])(?=.*\d)[A-Za-z0-9]{12,25}$""")

    /** Standalone uppercase token inside pasted text (both letter and digit inside the token). */
    private val BARE_TOKEN_IN_TEXT_RE =
        Regex("""(?<![A-Za-z0-9_-])(?=[A-Z0-9]*[A-Z])(?=[A-Z0-9]*\d)[A-Z0-9]{12,25}(?![A-Za-z0-9_-])""")

    /** Allowlisted providers may shape ids differently, but still within safe characters. */
    private val SAFE_SEGMENT_RE = Regex("""^[A-Za-z0-9._~-]+$""")

    /** Only https. Cleartext would be blocked at the platform level anyway. */
    private val URL_RE = Regex("""https://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    /** Any http(s) URL, stripped before scanning for bare tokens so rejected URLs do not leak through. */
    private val ANY_HTTP_URL_RE = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    /** The QR encoder fails past roughly 2900 bytes; stay far below that. */
    private const val MAX_URL_LENGTH = 512
    private const val MAX_TOKEN_LENGTH = 64

    /** Bounds how much one message can add, so a long SMS cannot flood the list. */
    private const val MAX_PER_MESSAGE = 10

    /**
     * Gets all eScript tokens from [text].
     *
     * @param strict SMS import sets true: only allowlisted provider URLs are
     *   accepted. Manual import (paste, QR/barcode scan, share) sets false,
     *   which also accepts unknown hosts with token-shaped paths and bare
     *   tokens (mapped to [DEFAULT_TOKEN_BASE_URL]).
     */
    fun extract(text: String, strict: Boolean): List<Parsed> {
        val fromUrls = URL_RE.findAll(text)
            .mapNotNull { m -> parseUrl(m.value.trimEnd('.', ',', ')', ']', '>', '!', '?'), strict) }

        val combined = if (strict) {
            fromUrls
        } else {
            fromUrls + extractBareTokens(text)
        }

        return combined
            .distinctBy { it.token }
            .take(MAX_PER_MESSAGE)
            .map { it.copy(context = text.take(500)) }
            .toList()
    }

    private fun extractBareTokens(text: String): Sequence<Parsed> {
        val trimmed = text.trim().trimEnd('.', ',', ')', ']', '>', '!', '?')
        if (TOKEN_RE.matches(trimmed)) {
            val token = trimmed.uppercase()
            return sequenceOf(Parsed(token, "$DEFAULT_TOKEN_BASE_URL$token"))
        }
        val withoutUrls = ANY_HTTP_URL_RE.replace(text, " ")
        return BARE_TOKEN_IN_TEXT_RE.findAll(withoutUrls).map { m ->
            val token = m.value
            Parsed(token, "$DEFAULT_TOKEN_BASE_URL$token")
        }
    }

    private fun parseUrl(raw: String, strict: Boolean): Parsed? {
        if (raw.length > MAX_URL_LENGTH) return null
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        val host = uri.host?.lowercase()?.trimEnd('.') ?: return null
        val segment = uri.path?.trimEnd('/')?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: return null
        if (segment.length > MAX_TOKEN_LENGTH) return null

        return when {
            isKnownHost(host) && SAFE_SEGMENT_RE.matches(segment) -> Parsed(segment, raw)
            !strict && TOKEN_RE.matches(segment) -> Parsed(segment, raw)
            else -> null
        }
    }

    /**
     * Exact host or true subdomain. A substring test would accept
     * `escript.attacker.com` and `erx.com.au.attacker.net`.
     */
    fun isKnownHost(host: String): Boolean {
        val h = host.lowercase().trimEnd('.')
        return KNOWN_HOSTS.any { h == it || h.endsWith(".$it") }
    }

    /** True when [url] points at an allowlisted provider, so it is safe to fetch unattended. */
    fun isKnownHostUrl(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        return isKnownHost(uri.host ?: return false)
    }
}
