package zw.co.tinytoes.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import zw.co.tinytoes.app.data.CachedServerRecord
import zw.co.tinytoes.app.data.PendingOperation
import zw.co.tinytoes.app.data.TinyToesDatabase
import java.time.Instant
import java.util.UUID

/**
 * Native offline-first access to the existing Tiny Toes server data.
 *
 * Reads are served from the Room cache. Writes are persisted to the outbox
 * before sync is requested, so closing the app cannot discard pending work.
 * The existing Worker remains the authority for role and branch permissions.
 */
class TinyToesOfflineRepository(context: Context) {
    private val appContext = context.applicationContext
    private val database = TinyToesDatabase.get(appContext)

    private fun currentUserId(): String? = TinyToesApi(appContext).cachedUserId()

    private fun ownsCache(userScope: String): Boolean =
        appContext.getSharedPreferences("tinytoes_sync_state", Context.MODE_PRIVATE)
            .getString("cache_owner_scope", null) == userScope

    suspend fun cachedRecords(
        entityType: String? = null,
        branchId: String? = null
    ): List<CachedServerRecord> = withContext(Dispatchers.IO) {
        val userScope = TinyToesApi(appContext).cachedUserScopeKey() ?: return@withContext emptyList()
        if (!ownsCache(userScope)) return@withContext emptyList()
        database.serverRecordDao().activeRecords().filter { record ->
            (entityType.isNullOrBlank() || record.entityType == entityType) &&
                (branchId.isNullOrBlank() || record.branchId == branchId)
        }
    }

    suspend fun cachedRecord(entityType: String, recordId: String): CachedServerRecord? =
        withContext(Dispatchers.IO) {
            val userScope = TinyToesApi(appContext).cachedUserScopeKey() ?: return@withContext null
            if (!ownsCache(userScope)) return@withContext null
            database.serverRecordDao().find(entityType, recordId)
                ?.takeUnless { it.deletedAt != null }
        }

    suspend fun pendingCount(): Int = withContext(Dispatchers.IO) {
        val userId = currentUserId() ?: return@withContext 0
        database.outboxDao().countForUser(userId)
    }

    suspend fun pendingOperations(): List<PendingOperation> = withContext(Dispatchers.IO) {
        val userId = currentUserId() ?: return@withContext emptyList()
        database.outboxDao().pendingForUser(userId, 500)
    }

    /**
     * Persist a server operation locally first, then ask WorkManager to sync.
     * opId remains stable on every retry and is used for server idempotency.
     */
    suspend fun enqueue(
        entityType: String,
        recordId: String,
        branchId: String?,
        action: String = "upsert",
        data: JSONObject = JSONObject()
    ): String = withContext(Dispatchers.IO) {
        require(entityType.isNotBlank()) { "A record type is required." }
        require(recordId.isNotBlank()) { "A record ID is required." }
        require(action == "upsert" || action == "delete") {
            "Only upsert and delete operations are supported."
        }
        require(entityType == "settings" || !branchId.isNullOrBlank()) {
            "A branch is required for this school record."
        }
        require(action != "upsert" || data.length() > 0) {
            "Record data is required for an upsert."
        }

        val ownerUserId = currentUserId() ?: error("Sign in before saving offline school changes.")
        val opId = UUID.randomUUID().toString()
        database.outboxDao().enqueue(
            PendingOperation(
                opId = opId,
                entityType = entityType,
                recordId = recordId,
                branchId = branchId,
                action = action,
                dataJson = data.toString(),
                createdAt = Instant.now().toString(),
                userId = ownerUserId
            )
        )
        TinyToesSync.syncNow(appContext)
        opId
    }
}
