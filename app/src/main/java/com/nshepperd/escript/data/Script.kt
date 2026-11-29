package com.nshepperd.escript.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.TypeConverter

/** ACTIVE and ARCHIVED are user tabs. The terminal states (DISPENSED,
 *  EXPIRED, CANCELLED) show in the Completed tab. */
enum class ScriptStatus { ACTIVE, ARCHIVED, DISPENSED, EXPIRED, CANCELLED }

enum class Bucket { ACTIVE, ARCHIVED, COMPLETED }

fun ScriptStatus.bucket(): Bucket = when (this) {
    ScriptStatus.ACTIVE -> Bucket.ACTIVE
    ScriptStatus.ARCHIVED -> Bucket.ARCHIVED
    ScriptStatus.DISPENSED, ScriptStatus.EXPIRED, ScriptStatus.CANCELLED -> Bucket.COMPLETED
}

@Entity(tableName = "scripts")
data class Script(
    /** The unique id at the end of the token URL. */
    @PrimaryKey val token: String,
    val url: String,
    val status: ScriptStatus = ScriptStatus.ACTIVE,
    /** Import source: sms | manual | qr | share */
    val source: String = "manual",
    val addedAt: Long = System.currentTimeMillis(),
    val lastCheckedAt: Long? = null,
    /** Page text that caused the last status change. */
    val statusDetail: String? = null,
    val brandName: String? = null,
    val genericName: String? = null,
    val strength: String? = null,
    val form: String? = null,
    val quantity: String? = null,
    /** Medication line from the token page, for example "amoxicillin 500 mg capsule, 20". */
    val rawMedText: String? = null,
    /** Body of the source SMS, if any. */
    val smsBody: String? = null,
    /**
     * Originating address of the source SMS, if any. Shown so the user can judge
     * where a script came from. SMS sender ids are spoofable, so this is a hint,
     * never a guarantee.
     */
    val sender: String? = null,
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
