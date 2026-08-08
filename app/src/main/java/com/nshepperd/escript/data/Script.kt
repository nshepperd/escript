package com.nshepperd.escript.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.TypeConverter

/** Lifecycle state of a script. ACTIVE/ARCHIVED are user-facing buckets; the
 *  terminal states (DISPENSED/EXPIRED/CANCELLED) all land in the Completed tab. */
enum class ScriptStatus { ACTIVE, ARCHIVED, DISPENSED, EXPIRED, CANCELLED }

enum class Bucket { ACTIVE, ARCHIVED, COMPLETED }

fun ScriptStatus.bucket(): Bucket = when (this) {
    ScriptStatus.ACTIVE -> Bucket.ACTIVE
    ScriptStatus.ARCHIVED -> Bucket.ARCHIVED
    ScriptStatus.DISPENSED, ScriptStatus.EXPIRED, ScriptStatus.CANCELLED -> Bucket.COMPLETED
}

@Entity(tableName = "scripts")
data class Script(
    /** The eScript token — the unique id at the end of the token URL. */
    @PrimaryKey val token: String,
    val url: String,
    val status: ScriptStatus = ScriptStatus.ACTIVE,
    /** Where this script came from: sms | manual | qr | share */
    val source: String = "manual",
    val addedAt: Long = System.currentTimeMillis(),
    val lastCheckedAt: Long? = null,
    /** Text on the script page that triggered the last status change. */
    val statusDetail: String? = null,
    val brandName: String? = null,
    val genericName: String? = null,
    val strength: String? = null,
    val form: String? = null,
    val quantity: String? = null,
    /** Raw medication line scraped from the token page, e.g. "amoxicillin 500 mg capsule, 20". */
    val rawMedText: String? = null,
    /** Body of the SMS this token was extracted from, if any. */
    val smsBody: String? = null,
) {
    val displayName: String
        get() = brandName ?: genericName ?: rawMedText ?: "Script ${token.take(8)}…"
}

class Converters {
    @TypeConverter
    fun statusToString(status: ScriptStatus): String = status.name

    @TypeConverter
    fun stringToStatus(value: String): ScriptStatus =
        runCatching { ScriptStatus.valueOf(value) }.getOrDefault(ScriptStatus.ACTIVE)
}
