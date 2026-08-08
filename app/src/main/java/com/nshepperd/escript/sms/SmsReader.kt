package com.nshepperd.escript.sms

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat
import com.nshepperd.escript.token.TokenParser

/** Scans the SMS inbox for eScript token URLs. */
object SmsReader {

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) ==
            PackageManager.PERMISSION_GRANTED

    fun scanInbox(context: Context): List<TokenParser.Parsed> {
        if (!hasPermission(context)) return emptyList()
        val found = mutableListOf<TokenParser.Parsed>()
        val cursor = context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf(Telephony.Sms.BODY),
            null,
            null,
            "${Telephony.Sms.DATE} DESC",
        ) ?: return emptyList()
        cursor.use {
            val bodyIdx = it.getColumnIndex(Telephony.Sms.BODY)
            while (it.moveToNext()) {
                val body = it.getString(bodyIdx) ?: continue
                found += TokenParser.extract(body, strict = true)
            }
        }
        return found.distinctBy { it.token }
    }
}
