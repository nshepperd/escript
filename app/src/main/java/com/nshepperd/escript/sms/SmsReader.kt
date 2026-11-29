package com.nshepperd.escript.sms

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat
import com.nshepperd.escript.token.TokenParser

/** Scans the SMS inbox for eScript token URLs. */
object SmsReader {

    /** Newest messages only. The whole inbox is re-read on every scan otherwise. */
    private const val MAX_MESSAGES = 500
    private const val MAX_BODY_LENGTH = 4096

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) ==
            PackageManager.PERMISSION_GRANTED

    fun scanInbox(context: Context): List<TokenParser.Parsed> {
        if (!hasPermission(context)) return emptyList()
        val found = mutableListOf<TokenParser.Parsed>()
        val cursor = context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf(Telephony.Sms.BODY, Telephony.Sms.ADDRESS),
            null,
            null,
            "${Telephony.Sms.DATE} DESC LIMIT $MAX_MESSAGES",
        ) ?: return emptyList()
        cursor.use { c ->
            val bodyIdx = c.getColumnIndex(Telephony.Sms.BODY)
            val addressIdx = c.getColumnIndex(Telephony.Sms.ADDRESS)
            if (bodyIdx < 0) return emptyList()
            while (c.moveToNext()) {
                val body = c.getString(bodyIdx) ?: continue
                val sender = if (addressIdx >= 0) c.getString(addressIdx) else null
                // The inbox holds messages from anyone, so this is untrusted too.
                found += TokenParser.extract(body.take(MAX_BODY_LENGTH), strict = true)
                    .map { it.copy(sender = sender) }
            }
        }
        return found.distinctBy { it.token }
    }
}
