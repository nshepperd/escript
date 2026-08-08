package com.nshepperd.escript.data

import com.nshepperd.escript.net.PbsClient
import com.nshepperd.escript.net.ScriptFetcher
import com.nshepperd.escript.token.TokenParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

class ScriptRepository(
    private val dao: ScriptDao,
    private val fetcher: ScriptFetcher = ScriptFetcher(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    val all: Flow<List<Script>> = dao.observeAll()

    data class ImportResult(val added: Int, val duplicates: Int)

    suspend fun importText(text: String, source: String, strict: Boolean = false): ImportResult =
        importParsed(TokenParser.extract(text, strict), source)

    suspend fun importParsed(parsed: List<TokenParser.Parsed>, source: String): ImportResult {
        val distinct = parsed.distinctBy { it.token }
        if (distinct.isEmpty()) return ImportResult(0, 0)
        val scripts = distinct.map {
            Script(token = it.token, url = it.url, source = source, smsBody = it.context)
        }
        val rowIds = dao.insertAll(scripts)
        var added = 0
        rowIds.forEachIndexed { i, rowId ->
            if (rowId != -1L) {
                added++
                val token = scripts[i].token
                // Enrich newly added scripts in the background.
                scope.launch { runCatching { enrich(token) } }
            }
        }
        return ImportResult(added, distinct.size - added)
    }

    /**
     * Fetch the token page for one script: update its status if the page reports a
     * terminal state, and fill in medication details (via PBS) if missing.
     * Returns the refreshed script, or null if it no longer exists / is unreachable.
     */
    suspend fun enrich(token: String): Script? {
        val script = dao.byToken(token) ?: return null
        val info = fetcher.fetch(script.url)
        if (!info.reachable) return null

        var updated = script.copy(lastCheckedAt = System.currentTimeMillis())

        val medText = info.medText
        if (medText != null && (script.rawMedText == null || script.genericName == null)) {
            updated = updated.copy(rawMedText = medText)
            runCatching { PbsClient.lookup(medText) }.getOrNull()?.let { pbs ->
                updated = updated.copy(
                    genericName = pbs.genericName ?: updated.genericName,
                    brandName = pbs.brandName ?: updated.brandName,
                    strength = pbs.strength ?: updated.strength,
                    form = pbs.form ?: updated.form,
                    quantity = pbs.quantity ?: updated.quantity,
                )
            }
        }

        val detected = info.detectedStatus
        if (detected != null && detected != ScriptStatus.ACTIVE &&
            script.status == ScriptStatus.ACTIVE
        ) {
            updated = updated.copy(status = detected, statusDetail = info.statusDetail)
        }

        dao.update(updated)
        return updated
    }

    /** Daily background pass: status-check active scripts, enrich anything missing details. */
    suspend fun dailyCheck() {
        val targets = (dao.activeScripts() + dao.unenrichedScripts()).distinctBy { it.token }
        for (script in targets) {
            runCatching { enrich(script.token) }
        }
    }

    suspend fun setStatus(token: String, status: ScriptStatus) {
        dao.byToken(token)?.let { dao.update(it.copy(status = status, statusDetail = null)) }
    }

    suspend fun delete(script: Script) = dao.delete(script)
}
