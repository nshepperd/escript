package com.nshepperd.escript.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Looks up medication details from the PBS (Pharmaceutical Benefits Scheme)
 * public data API, given a medication line like "amoxicillin 500 mg capsule, 20".
 *
 * API docs: https://data.pbs.gov.au/api-docs (v3). The subscription key below is
 * the published key for anonymous public access.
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

    private val STRENGTH_RE = Regex("""(?i)\d+(\.\d+)?\s?(mg|mcg|microgram(s)?|g|mL|international units?|IU|%)(/\S+)?""")
    private val LEADING_NAME_RE = Regex("""^[a-zA-Z][a-zA-Z \-+/]*""")
    private val TRAILING_QTY_RE = Regex(""",\s*(\d+)\s*$""")

    suspend fun lookup(medText: String, client: OkHttpClient = ScriptFetcher.defaultClient): PbsInfo? =
        withContext(Dispatchers.IO) {
            val normalized = medText.replace(Regex("\\s+"), " ").trim()
            val name = LEADING_NAME_RE.find(normalized)?.value?.trim()?.lowercase() ?: return@withContext null
            if (name.length < 3) return@withContext null

            // Try as a generic drug name first, then as a brand name.
            val records = query(client, "li_drug_name", name)
                ?: query(client, "brand_name", name)
                ?: return@withContext fromTextOnly(normalized)

            val target = normalized.lowercase()
            val exact = records.filter { it.optString("schedule_form").lowercase() == target }
            val best = exact.firstOrNull()
                ?: records.firstOrNull { target.startsWith(it.optString("schedule_form").lowercase().substringBefore(",")) }
                ?: records.firstOrNull()
                ?: return@withContext fromTextOnly(normalized)

            // Only report a brand if the match narrows it down to a single one.
            val brands = (exact.ifEmpty { listOf(best) })
                .map { it.optString("brand_name") }
                .filter { it.isNotBlank() }
                .distinct()

            val liForm = best.optString("li_form")
            val scheduleForm = best.optString("schedule_form")
            PbsInfo(
                genericName = best.optString("drug_name").takeIf { it.isNotBlank() },
                brandName = brands.singleOrNull(),
                strength = STRENGTH_RE.find(liForm)?.value ?: STRENGTH_RE.find(scheduleForm)?.value
                    ?: STRENGTH_RE.find(normalized)?.value,
                form = liForm.substringBefore(" ").takeIf { it.isNotBlank() }
                    ?: formFromText(scheduleForm.ifBlank { normalized }),
                quantity = TRAILING_QTY_RE.find(scheduleForm)?.groupValues?.get(1)
                    ?: TRAILING_QTY_RE.find(normalized)?.groupValues?.get(1)
                    ?: best.optInt("maximum_quantity_units", 0).takeIf { it > 0 }?.toString(),
            )
        }

    /** Fallback when PBS has no match: parse what we can out of the text itself. */
    private fun fromTextOnly(normalized: String): PbsInfo? {
        val strength = STRENGTH_RE.find(normalized)?.value ?: return null
        return PbsInfo(
            genericName = LEADING_NAME_RE.find(normalized)?.value?.trim(),
            strength = strength,
            form = formFromText(normalized),
            quantity = TRAILING_QTY_RE.find(normalized)?.groupValues?.get(1),
        )
    }

    private val FORMS = listOf(
        "tablet", "capsule", "cream", "ointment", "solution", "suspension", "injection",
        "inhaler", "inhalation", "patch", "suppository", "spray", "drops", "gel", "lotion",
        "syrup", "powder", "wafer", "pessary", "lozenge",
    )

    private fun formFromText(text: String): String? {
        val lower = text.lowercase()
        return FORMS.firstOrNull { lower.contains(it) }?.replaceFirstChar { it.uppercase() }
    }

    private fun query(client: OkHttpClient, param: String, value: String): List<JSONObject>? {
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
            (0 until data.length()).map { data.getJSONObject(it) }
        }.getOrNull()?.takeIf { it.isNotEmpty() }
    }
}
