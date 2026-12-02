package com.nshepperd.escript.data

import com.nshepperd.escript.net.PbsClient
import com.nshepperd.escript.net.ScriptFetcher
import com.nshepperd.escript.token.TokenParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class ScriptRepository(
    private val dao: ScriptDao,
    private val fetcher: ScriptFetcher = ScriptFetcher(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    val all: Flow<List<Script>> = dao.observeAll()

    /** Caps background fetches so one import cannot open a request per token at once. */
    private val fetchLimit = Semaphore(3)

    data class ImportResult(val added: Int, val duplicates: Int)

    suspend fun importText(text: String, source: String, strict: Boolean = false): ImportResult =
        importParsed(TokenParser.extract(text, strict), source)

    suspend fun importParsed(parsed: List<TokenParser.Parsed>, source: String): ImportResult {
        val distinct = parsed.distinctBy { it.token }
        if (distinct.isEmpty()) return ImportResult(0, 0)
        val scripts = distinct.map {
            Script(
                token = it.token,
                url = it.url,
                source = source,
                smsBody = it.context,
                sender = it.sender,
            )
        }
        val rowIds = dao.insertAll(scripts)
        var added = 0
        rowIds.forEachIndexed { i, rowId ->
            if (rowId != -1L) {
                added++
                val token = scripts[i].token
                scope.launch { fetchLimit.withPermit { runCatching { enrich(token) } } }
            }
        }
        return ImportResult(added, distinct.size - added)
    }

    /**
     * Gets the token page for one script. Sets the status if the page shows a
     * terminal state. Adds missing medication details from PBS.
     * Returns the new script, or null if it is deleted or not reachable.
     *
     * Unattended calls fetch allowlisted provider hosts only, so that importing
     * a link cannot make the device call out to a host someone else chose.
     * [userInitiated] lifts that for the explicit "Check now" button.
     */
    suspend fun enrich(token: String, userInitiated: Boolean = false): Script? {
        val script = dao.byToken(token) ?: return null
        if (!userInitiated && !TokenParser.isKnownHostUrl(script.url)) return null
        val info = fetcher.fetch(script.url)
        if (!info.reachable) return null

        var updated = script.copy(lastCheckedAt = System.currentTimeMillis())

        val medText = info.medText
        if (medText != null && (userInitiated || script.rawMedText == null || script.genericName == null)) {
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

    /** Daily pass: checks active scripts and enriches scripts with missing details. */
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
