package com.nshepperd.escript.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nshepperd.escript.App
import com.nshepperd.escript.data.Script
import com.nshepperd.escript.data.ScriptRepository
import com.nshepperd.escript.data.ScriptStatus
import com.nshepperd.escript.sms.SmsReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ScriptsViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = (application as App).repository

    val scripts: StateFlow<List<Script>> =
        repo.all.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages = _messages.asSharedFlow()

    var busy by mutableStateOf(false)
        private set

    fun importText(text: String, source: String, strict: Boolean = false) = viewModelScope.launch {
        val result = repo.importText(text, source, strict)
        _messages.tryEmit(importMessage(result))
    }

    /** Scans the SMS inbox. When [explicit] is false (automatic scan), a message shows only for new scripts. */
    fun importFromSms(explicit: Boolean) = viewModelScope.launch {
        busy = true
        try {
            val parsed = withContext(Dispatchers.IO) { SmsReader.scanInbox(getApplication()) }
            val result = repo.importParsed(parsed, source = "sms")
            if (explicit || result.added > 0) {
                _messages.tryEmit(
                    if (parsed.isEmpty()) "No eScripts found in SMS inbox"
                    else "SMS scan: ${result.added} new, ${result.duplicates} already saved"
                )
            }
        } finally {
            busy = false
        }
    }

    fun checkNow(script: Script) = viewModelScope.launch {
        busy = true
        try {
            val updated = repo.enrich(script.token, userInitiated = true)
            _messages.tryEmit(
                when {
                    updated == null -> "Couldn't reach the script page"
                    updated.status != script.status -> "Status updated: ${updated.status.label()}"
                    else -> "Checked — still ${updated.status.label().lowercase()}"
                }
            )
        } finally {
            busy = false
        }
    }

    fun setStatus(tokens: Collection<String>, status: ScriptStatus) = viewModelScope.launch {
        tokens.forEach { repo.setStatus(it, status) }
    }

    fun delete(script: Script) = viewModelScope.launch {
        repo.delete(script)
        _messages.tryEmit("Script deleted")
    }

    private fun importMessage(r: ScriptRepository.ImportResult): String = when {
        r.added == 0 && r.duplicates == 0 -> "No eScript tokens found"
        r.added == 0 -> "Already saved (${r.duplicates} duplicate${if (r.duplicates == 1) "" else "s"})"
        r.duplicates == 0 -> "Imported ${r.added} script${if (r.added == 1) "" else "s"}"
        else -> "Imported ${r.added}, skipped ${r.duplicates} duplicate${if (r.duplicates == 1) "" else "s"}"
    }
}

fun ScriptStatus.label(): String = when (this) {
    ScriptStatus.ACTIVE -> "Active"
    ScriptStatus.ARCHIVED -> "Archived"
    ScriptStatus.DISPENSED -> "Dispensed"
    ScriptStatus.EXPIRED -> "Expired"
    ScriptStatus.CANCELLED -> "Cancelled"
}
