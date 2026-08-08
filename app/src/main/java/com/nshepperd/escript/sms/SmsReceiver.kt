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

/** Imports eScript tokens from SMS messages as they arrive. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        // Multipart messages arrive as several PDUs of one logical SMS: join them.
        val body = messages.joinToString("") { it.messageBody.orEmpty() }
        val parsed = TokenParser.extract(body, strict = true)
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
}
