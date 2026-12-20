package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface NetworkTelemetryDao {

    @Query("SELECT * FROM network_category_stats ORDER BY groupName ASC, category ASC")
    fun observeCategoryStats(): Flow<List<NetworkCategoryStatEntity>>

    @Query("SELECT * FROM network_category_stats ORDER BY groupName ASC, category ASC")
    suspend fun getAllCategoryStatsSnapshot(): List<NetworkCategoryStatEntity>

    @Query("SELECT * FROM network_category_stats WHERE category = :category LIMIT 1")
    suspend fun getCategoryStat(category: String): NetworkCategoryStatEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCategoryStat(stat: NetworkCategoryStatEntity)

    @Query("SELECT * FROM network_request_logs ORDER BY timestampMs DESC, id DESC LIMIT :limit")
    fun observeRecentLogs(limit: Int = 400): Flow<List<NetworkRequestLogEntity>>

    @Query("SELECT * FROM network_request_logs ORDER BY timestampMs DESC, id DESC LIMIT :limit")
    suspend fun getLogsSnapshot(limit: Int = 2000): List<NetworkRequestLogEntity>

    @Query("SELECT COUNT(*) FROM network_request_logs")
    fun observeLogCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: NetworkRequestLogEntity)

    @Query(
        """
        DELETE FROM network_request_logs
        WHERE id NOT IN (
            SELECT id FROM network_request_logs
            ORDER BY timestampMs DESC, id DESC
            LIMIT :maxKeep
        )
        """
    )
    suspend fun pruneOldLogs(maxKeep: Int = 2000)

    @Query("DELETE FROM network_category_stats")
    suspend fun clearCategoryStats()

    @Query("DELETE FROM network_request_logs")
    suspend fun clearLogs()

    @Transaction
    suspend fun recordRequestAtomically(
        log: NetworkRequestLogEntity,
        displayName: String,
        groupName: String,
        isSuccess: Boolean,
        isNotFound: Boolean,
        isBlocked: Boolean,
        isRateLimited: Boolean,
        isError: Boolean,
        maxLogsToKeep: Int = 2000
    ) {
        insertLog(log)
        pruneOldLogs(maxLogsToKeep)

        val existing = getCategoryStat(log.category)
        val updated = if (existing == null) {
            NetworkCategoryStatEntity(
                category = log.category,
                displayName = displayName,
                groupName = groupName,
                totalCount = 1,
                successCount = if (isSuccess) 1 else 0,
                notFoundCount = if (isNotFound) 1 else 0,
                blockedCount = if (isBlocked) 1 else 0,
                rateLimitedCount = if (isRateLimited) 1 else 0,
                errorCount = if (isError) 1 else 0,
                totalDurationMs = log.durationMs,
                lastStatusCode = log.statusCode,
                lastOutcome = log.outcome,
                lastNote = log.note,
                lastUpdatedMs = log.timestampMs
            )
        } else {
            existing.copy(
                displayName = displayName,
                groupName = groupName,
                totalCount = existing.totalCount + 1,
                successCount = existing.successCount + (if (isSuccess) 1 else 0),
                notFoundCount = existing.notFoundCount + (if (isNotFound) 1 else 0),
                blockedCount = existing.blockedCount + (if (isBlocked) 1 else 0),
                rateLimitedCount = existing.rateLimitedCount + (if (isRateLimited) 1 else 0),
                errorCount = existing.errorCount + (if (isError) 1 else 0),
                totalDurationMs = existing.totalDurationMs + log.durationMs,
                lastStatusCode = log.statusCode ?: existing.lastStatusCode,
                lastOutcome = log.outcome,
                lastNote = log.note ?: existing.lastNote,
                lastUpdatedMs = log.timestampMs
            )
        }
        upsertCategoryStat(updated)
    }

    @Transaction
    suspend fun clearAllTelemetry() {
        clearCategoryStats()
        clearLogs()
    }
}
