package com.nshepperd.escript.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.nshepperd.escript.App
import com.nshepperd.escript.token.TokenParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Imports eScript tokens from new SMS messages.
 *
 * Anyone who knows the number can send a message here, so the content is
 * untrusted. [TokenParser.extract] with `strict = true` accepts allowlisted
 * provider hosts only, and the originating address is recorded so the user can
 * see where a script claims to come from.
 */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (messages.isEmpty()) return
        // A multipart SMS arrives as two or more PDUs. Join them, but cap the
        // total: a long concatenated message is otherwise unbounded input.
        val body = messages.joinToString("") { it.messageBody.orEmpty() }.take(MAX_BODY_LENGTH)
        val sender = messages.first().displayOriginatingAddress
        val parsed = TokenParser.extract(body, strict = true).map { it.copy(sender = sender) }
        if (parsed.isEmpty()) return

        val repository = (context.applicationContext as App).repository
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                repository.importParsed(parsed, source = "sms")
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val MAX_BODY_LENGTH = 4096
    }
}
