package zw.co.tinytoes.app.data

import android.content.Context
import org.json.JSONObject
import zw.co.tinytoes.app.TinyToesSync
import java.time.Instant
import java.util.UUID

/**
 * Application-facing access to the native offline cache and durable write queue.
 * Server permissions remain authoritative; every queued operation is validated
 * again by the existing Tiny Toes API when synchronised.
 */
class TinyToesOfflineRepository(context: Context) {
    private val appContext = context.applicationContext
    private val database = TinyToesDatabase.get(appContext)

    suspend fun cachedRecords(): List<CachedServerRecord> =
        database.serverRecordDao().activeRecords()

    suspend fun cachedRecord(entityType: String, recordId: String): CachedServerRecord? =
        database.serverRecordDao().find(entityType, recordId)

    suspend fun pendingOperationCount(): Int =
        database.outboxDao().count()

    /**
     * Persist an operation before requesting sync. The stable opId is retained
     * across retries, allowing the server to safely deduplicate submissions.
     */
    suspend fun enqueue(
        entityType: String,
        recordId: String,
        branchId: String?,
        action: String,
        data: JSONObject = JSONObject()
    ): String {
        require(entityType.isNotBlank()) { "Record type is required." }
        require(recordId.isNotBlank()) { "Record ID is required." }
        require(action == "upsert" || action == "delete") { "Action must be upsert or delete." }
        require(action != "upsert" || data.length() > 0) { "Record data is required for an upsert." }

        val operationId = UUID.randomUUID().toString()
        database.outboxDao().enqueue(
            PendingOperation(
                opId = operationId,
                entityType = entityType,
                recordId = recordId,
                branchId = branchId?.takeIf { it.isNotBlank() },
                action = action,
                dataJson = data.toString(),
                createdAt = Instant.now().toString()
            )
        )
        TinyToesSync.syncNow(appContext)
        return operationId
    }
}
