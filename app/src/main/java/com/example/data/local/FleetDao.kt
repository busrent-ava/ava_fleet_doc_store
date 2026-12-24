package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface FleetDao {
    @Query("SELECT * FROM fleet_records ORDER BY updatedAt DESC")
    fun observeAllRecords(): Flow<List<FleetRecordEntity>>

    @Query("SELECT * FROM fleet_records")
    suspend fun getAllRecords(): List<FleetRecordEntity>

    @Query("SELECT * FROM fleet_records WHERE id = :id LIMIT 1")
    suspend fun getRecordById(id: String): FleetRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecord(record: FleetRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecords(records: List<FleetRecordEntity>)

    @Query("DELETE FROM fleet_records WHERE id = :id")
    suspend fun deleteRecordById(id: String)

    @Query("DELETE FROM fleet_records WHERE tab = :tab")
    suspend fun deleteRecordsByTab(tab: String)

    @Query("SELECT * FROM sync_queue ORDER BY queuedAt ASC")
    fun observeQueue(): Flow<List<SyncQueueEntity>>

    @Query("SELECT * FROM sync_queue ORDER BY queuedAt ASC")
    suspend fun getQueueSnapshot(): List<SyncQueueEntity>

    @Query("SELECT COUNT(*) FROM sync_queue")
    fun observeQueueCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueue(item: SyncQueueEntity)

    @Query("DELETE FROM sync_queue WHERE queueKey = :key AND queuedAt = :queuedAt")
    suspend fun dequeueIfMatches(key: String, queuedAt: Long)

    @Query("DELETE FROM sync_queue WHERE queueKey = :key")
    suspend fun removeFromQueue(key: String)

    @Query("SELECT * FROM sync_logs ORDER BY id DESC LIMIT 100")
    fun observeLogs(): Flow<List<SyncLogEntity>>

    @Insert
    suspend fun insertLog(log: SyncLogEntity)

    @Query("DELETE FROM sync_logs WHERE id NOT IN (SELECT id FROM sync_logs ORDER BY id DESC LIMIT 100)")
    suspend fun trimLogs()

    @Transaction
    suspend fun replaceTabRecords(tab: String, records: List<FleetRecordEntity>) {
        deleteRecordsByTab(tab)
        if (records.isNotEmpty()) {
            upsertRecords(records)
        }
    }
}
