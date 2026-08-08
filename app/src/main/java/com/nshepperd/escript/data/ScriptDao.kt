package com.nshepperd.escript.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ScriptDao {
    @Query("SELECT * FROM scripts ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<Script>>

    @Query("SELECT * FROM scripts WHERE token = :token")
    suspend fun byToken(token: String): Script?

    @Query("SELECT * FROM scripts WHERE status = 'ACTIVE'")
    suspend fun activeScripts(): List<Script>

    @Query("SELECT * FROM scripts WHERE rawMedText IS NULL AND genericName IS NULL")
    suspend fun unenrichedScripts(): List<Script>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(scripts: List<Script>): List<Long>

    @Update
    suspend fun update(script: Script)

    @Delete
    suspend fun delete(script: Script)
}
