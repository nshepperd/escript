package com.nshepperd.escript.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Gets medication details from the PBS (Pharmaceutical Benefits Scheme) public
 * data API for a medication line, for example "amoxicillin 500 mg capsule, 20".
 *
 * API docs: https://data.pbs.gov.au/api-docs (v3). The key below is the
 * published key for anonymous public access.
 */
object PbsClient {
    private const val BASE = "https://data-api.health.gov.au/pbs/api/v3"
    private const val PUBLIC_KEY = "2384af7c667342ceb5a736fe29f1dc6b"

    data class PbsInfo(
        val genericName: String? = null,
        val brandName: String? = null,
        val strength: String? = null,
        val form: String? = null,
        val quantity: String? = null,
    )

    internal data class PbsRecord(
        val drugName: String,
        val brandName: String,
        val liForm: String,
        val scheduleForm: String,
        val maximumQuantityUnits: Int,
    )

    private val ACTIVE_STRENGTH_RE = Regex(
        """(?i)\b\d+(?:\.\d+)?\s?(?:mg|mcg|ug|µg|micrograms?|g|international units?|units?|IU|U|mmol|mEq|%)(?:\s*(?:/|\bper\s+)\s*(?:\d+(?:\.\d+)?\s?)?(?:mL|L|g|actuation|dose|24\s*hours?))?(?![a-zA-Z0-9])"""
    )
    private val VOLUME_STRENGTH_RE = Regex("""(?i)\b\d+(?:\.\d+)?\s?mL(?:/\S+)?(?![a-zA-Z0-9])""")
    private val VOLUME_TOKEN_RE = Regex("""(?i)(?:(?<![a-z0-9])|(?<=[x×]))(\d+(?:\.\d+)?)\s?mL(?![a-zA-Z0-9])""")
    private val LEADING_NAME_RE = Regex("""^[a-zA-Z][a-zA-Z \-+/]*""")
    private val TRAILING_QTY_RE = Regex(""",\s*(\d+)\s*$""")
    private val PACK_QTY_RE = Regex("""(?i)\b(\d+)\s?[x×]\s?\d+(?:\.\d+)?\s?(?:mL|L|g|mg|mcg)\b""")
    private val WHITESPACE_RE = Regex("""\s+""")

    private val TRAILING_FORM_WORDS = setOf(
        "vial", "vials", "ampoule", "ampoules", "syringe", "syringes",
        "cartridge", "cartridges", "pen", "pens", "tablet", "tablets",
        "capsule", "capsules", "caplet", "caplets", "injection", "injections",
        "solution", "suspension", "cream", "ointment", "gel", "lotion",
        "spray", "drops", "inhaler", "inhalation", "patch", "patches",
        "suppository", "wafer", "pessary", "lozenge", "powder", "syrup",
        "sachet", "sachets", "bottle", "tube", "oral", "liquid",
    )

    private val RECORD_FORM_KEYWORDS = listOf(
        "vial", "flexpen", "penfill", "pen", "cartridge", "syringe",
        "tablet", "capsule", "cream", "ointment", "solution", "suspension",
        "injection", "inhaler", "inhalation", "patch", "suppository",
        "spray", "drops", "gel", "lotion", "syrup", "powder", "wafer",
        "pessary", "lozenge", "fast acting",
    )

    private val RECORD_MODIFIER_PHRASES = listOf(
        "fast acting", "modified release", "controlled release", "extended release",
    )

    suspend fun lookup(medText: String, client: OkHttpClient = ScriptFetcher.defaultClient): PbsInfo? =
        withContext(Dispatchers.IO) {
            val normalized = medText.replace(WHITESPACE_RE, " ").trim()
            val candidates = drugNameCandidates(normalized)
            if (candidates.isEmpty()) return@withContext null

            // Try the generic name first, then the brand name, across candidate drug names.
            val records = candidates.firstNotNullOfOrNull { name ->
                query(client, "li_drug_name", name) ?: query(client, "brand_name", name)
            } ?: return@withContext fromTextOnly(normalized)

            resolveFromRecords(normalized, records) ?: fromTextOnly(normalized)
        }

    /**
     * Builds ordered PBS query names from a medication line.
     * Strips trailing dosage-form words first (for example "Insulin aspart Vial" -> "insulin aspart")
     * so the first PBS query hits without burning rate-limit budget.
     */
    internal fun drugNameCandidates(normalized: String): List<String> {
        val leading = LEADING_NAME_RE.find(normalized)?.value?.trim()?.lowercase() ?: return emptyList()
        if (leading.length < 3) return emptyList()

        val tokens = leading.split(WHITESPACE_RE).filter { it.isNotBlank() }
        val strippedTokens = tokens.dropLastWhile { it in TRAILING_FORM_WORDS }
            .ifEmpty { tokens }
        val stripped = strippedTokens.joinToString(" ")

        val out = LinkedHashSet<String>()
        if (stripped.length >= 3) out += stripped
        if (leading.length >= 3) out += leading
        if (strippedTokens.size >= 2) {
            for (end in (strippedTokens.size - 1) downTo 1) {
                val prefix = strippedTokens.take(end).joinToString(" ")
                if (prefix.length >= 3) out += prefix
                if (out.size >= 3) break
            }
        }
        return out.take(3)
    }

    internal fun resolveFromRecords(normalized: String, records: List<PbsRecord>): PbsInfo? {
        val topMatches = selectBestRecords(normalized, records)
        val best = topMatches.firstOrNull() ?: return null

        // Report a brand only when the best match gives one brand.
        val brands = topMatches
            .map { it.brandName }
            .filter { it.isNotBlank() }
            .distinct()

        return PbsInfo(
            genericName = best.drugName.takeIf { it.isNotBlank() },
            brandName = brands.singleOrNull(),
            strength = extractStrength(best.scheduleForm)
                ?: extractStrength(best.liForm)
                ?: extractStrength(normalized),
            form = best.liForm.substringBefore(" ").takeIf { it.isNotBlank() }
                ?: formFromText(best.scheduleForm.ifBlank { normalized }),
            quantity = extractQuantity(normalized)
                ?: TRAILING_QTY_RE.find(best.scheduleForm)?.groupValues?.get(1)
                ?: best.maximumQuantityUnits.takeIf { it > 0 }?.toString(),
        )
    }

    internal fun selectBestRecords(normalized: String, records: List<PbsRecord>): List<PbsRecord> {
        if (records.isEmpty()) return emptyList()
        val target = normalized.lowercase()

        val exact = records.filter { it.scheduleForm.lowercase() == target }
        if (exact.isNotEmpty()) return exact

        val prefixMatches = records.filter { rec ->
            val prefix = rec.scheduleForm.lowercase().substringBefore(",").trim()
            prefix.isNotEmpty() && target.startsWith(prefix)
        }
        val pool = prefixMatches.ifEmpty { records }
        if (pool.size == 1) return pool

        val scored = pool.map { rec -> rec to scoreRecord(target, rec) }
        val maxScore = scored.maxOf { it.second }
        return scored.filter { it.second == maxScore }.map { it.first }
    }

    private fun scoreRecord(targetLower: String, rec: PbsRecord): Int {
        val scheduleLower = rec.scheduleForm.lowercase()
        val detailLower = "${rec.brandName} ${rec.liForm}".lowercase()
        val haystack = "$scheduleLower $detailLower"
        var score = 0

        val targetStrength = extractStrength(targetLower)?.let(::normalizeStrength)
        val recStrength = (extractStrength(rec.scheduleForm) ?: extractStrength(rec.liForm))
            ?.let(::normalizeStrength)
        if (targetStrength != null && recStrength != null) {
            score += if (targetStrength == recStrength) 4 else -2
        }

        val brand = rec.brandName.lowercase().trim()
        if (brand.length >= 3 && containsWholePhrase(targetLower, brand)) {
            score += 6
        }

        for (kw in RECORD_FORM_KEYWORDS) {
            if (containsFormKeyword(targetLower, kw)) {
                if (containsFormKeyword(scheduleLower, kw)) score += 5
                else if (containsFormKeyword(detailLower, kw)) score += 2
            }
        }

        val targetVolumes = VOLUME_TOKEN_RE.findAll(targetLower).map { it.groupValues[1] }.toSet()
        if (targetVolumes.isNotEmpty()) {
            val recVolumes = VOLUME_TOKEN_RE.findAll(haystack).map { it.groupValues[1] }.toSet()
            if (targetVolumes.any { it in recVolumes }) {
                score += 3
            }
        }

        for (mod in RECORD_MODIFIER_PHRASES) {
            if (containsWholePhrase(haystack, mod) && !containsWholePhrase(targetLower, mod)) {
                score -= 1
            }
        }

        return score
    }

    private fun containsWholePhrase(text: String, phrase: String): Boolean {
        val escaped = Regex.escape(phrase)
        return Regex("""(?<![a-z0-9])$escaped(?![a-z0-9])""").containsMatchIn(text)
    }

    private fun containsFormKeyword(text: String, keyword: String): Boolean {
        val escaped = Regex.escape(keyword)
        return Regex("""(?<![a-z0-9])${escaped}s?(?![a-z0-9])""").containsMatchIn(text)
    }

    internal fun extractStrength(text: String): String? =
        ACTIVE_STRENGTH_RE.find(text)?.value?.replace(WHITESPACE_RE, " ")?.trim()
            ?: VOLUME_STRENGTH_RE.find(text)?.value?.replace(WHITESPACE_RE, " ")?.trim()

    private fun normalizeStrength(raw: String): String =
        raw.lowercase()
            .replace(WHITESPACE_RE, " ")
            .replace(Regex("""\bper\b"""), "/")
            .replace(Regex("""\s*/\s*"""), "/")
            .replace(Regex("""\binternational units?\b"""), "units")
            .replace(Regex("""\bunit\b"""), "units")
            .replace(Regex("""(?<=\d|\s)iu(?=/|$|\s)"""), "units")
            .replace(Regex("""(?<=\d|\s)u(?=/|$|\s)"""), "units")
            .replace(Regex("""\b(mcg|ug|µg|micrograms?)\b"""), "microgram")
            .replace(Regex("""(\d)\s+([a-z%])"""), "$1$2")
            .trim()

    private fun extractQuantity(text: String): String? =
        TRAILING_QTY_RE.find(text)?.groupValues?.get(1)
            ?: PACK_QTY_RE.find(text)?.groupValues?.get(1)

    /** If PBS has no match, parse the details from the text. */
    internal fun fromTextOnly(normalized: String): PbsInfo? {
        val strength = extractStrength(normalized) ?: return null
        val name = drugNameCandidates(normalized).firstOrNull()
            ?.replaceFirstChar { it.uppercase() }
            ?: LEADING_NAME_RE.find(normalized)?.value?.trim()
        return PbsInfo(
            genericName = name,
            strength = strength,
            form = formFromText(normalized),
            quantity = extractQuantity(normalized),
        )
    }

    private val FORMS = listOf(
        "vial", "pen", "cartridge", "syringe",
        "tablet", "capsule", "cream", "ointment", "solution", "suspension", "injection",
        "inhaler", "inhalation", "patch", "suppository", "spray", "drops", "gel", "lotion",
        "syrup", "powder", "wafer", "pessary", "lozenge",
    )

    private fun formFromText(text: String): String? {
        val lower = text.lowercase()
        return FORMS.firstOrNull { containsFormKeyword(lower, it) }?.replaceFirstChar { it.uppercase() }
    }

    private fun query(client: OkHttpClient, param: String, value: String): List<PbsRecord>? {
        val url = "$BASE/items?get_latest_schedule_only=true&limit=100&" +
            "$param=${URLEncoder.encode(value, "UTF-8")}"
        val body = runCatching {
            client.newCall(
                Request.Builder()
                    .url(url)
                    .header("subscription-key", PUBLIC_KEY)
                    .header("Accept", "application/json")
                    .build()
            ).execute().use { resp ->
                if (!resp.isSuccessful) return null
                resp.body?.string().orEmpty()
            }
        }.getOrElse { return null }

        return runCatching {
            val data = JSONObject(body).optJSONArray("data") ?: return null
            (0 until data.length()).map { i ->
                val obj = data.getJSONObject(i)
                PbsRecord(
                    drugName = obj.optString("drug_name"),
                    brandName = obj.optString("brand_name"),
                    liForm = obj.optString("li_form"),
                    scheduleForm = obj.optString("schedule_form"),
                    maximumQuantityUnits = obj.optInt("maximum_quantity_units", 0),
                )
            }
        }.getOrNull()?.takeIf { it.isNotEmpty() }
    }
}
