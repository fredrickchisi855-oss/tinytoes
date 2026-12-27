package zw.co.tinytoes.app

import android.content.Context
import androidx.work.*
import androidx.work.CoroutineWorker
import zw.co.tinytoes.app.data.CachedServerRecord
import zw.co.tinytoes.app.data.PendingOperation
import zw.co.tinytoes.app.data.TinyToesDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

class TinyToesSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        return try {
            val db = TinyToesDatabase.get(applicationContext)
            val api = TinyToesApi(applicationContext)
            val currentUser = api.me() ?: throw java.io.IOException("The signed-in school session is no longer valid.")
            val syncPrefs = applicationContext.getSharedPreferences("tinytoes_sync_state", Context.MODE_PRIVATE)
            val currentCacheScope = api.cachedUserScopeKey() ?: (currentUser.id + "|" + currentUser.role + "|" + currentUser.branchId.orEmpty())
            val previousCacheScope = syncPrefs.getString("cache_owner_scope", null)
            val previousCacheOwner = previousCacheScope?.substringBefore("|")
            db.outboxDao().assignLegacyUser(previousCacheOwner ?: currentUser.id)
            if (previousCacheScope != currentCacheScope) {
                db.serverRecordDao().clearAll()
                syncPrefs.edit().remove("last_server_time").apply()
            }
            syncPrefs.edit().putString("cache_owner_scope", currentCacheScope).apply()

            // Push only this account's queued work, preserving other accounts' offline changes.
            while (true) {
                val batch = db.outboxDao().pendingForUser(currentUser.id, 200)
                if (batch.isEmpty()) break
                val payload = JSONArray()
                batch.forEach { op ->
                    val item = JSONObject()
                        .put("op_id", op.opId)
                        .put("entity_type", op.entityType)
                        .put("record_id", op.recordId)
                        .put("action", op.action)
                        .put("data", JSONObject(op.dataJson))
                    if (!op.branchId.isNullOrBlank()) item.put("branch_id", op.branchId)
                    payload.put(item)
                }
                val result = api.pushRecords(payload)
                val remove = mutableListOf<String>()
                val skipped = result.optJSONArray("skipped") ?: JSONArray()
                val rejected = mutableSetOf<String>()
                for (i in 0 until skipped.length()) rejected.add(skipped.optJSONObject(i)?.optString("op_id").orEmpty())
                batch.forEach { if (it.opId !in rejected) remove.add(it.opId) }
                if (remove.isNotEmpty()) db.outboxDao().remove(remove)
                // Avoid a tight retry loop on server-side validation failures.
                if (rejected.isNotEmpty()) break
            }

            // Pull incrementally from the last fully completed server snapshot.
            // Cursor pages are followed within the same run; the checkpoint is only
            // advanced after every page has been saved successfully.
            val lastServerTime = syncPrefs.getString("last_server_time", null)
            var cursor: JSONObject? = null
            var pages = 0
            var completedServerTime: String? = null
            do {
                val response = api.pullRecords(
                    since = if (pages == 0) lastServerTime else null,
                    cursor = cursor
                )
                response.optString("server_time").takeIf { it.isNotBlank() && it != "null" }
                    ?.let { completedServerTime = it }
                val records = response.optJSONArray("records") ?: JSONArray()
                val cached = ArrayList<CachedServerRecord>(records.length())
                for (i in 0 until records.length()) {
                    val row = records.optJSONObject(i) ?: continue
                    cached.add(CachedServerRecord(
                        entityType = row.optString("entity_type"),
                        recordId = row.optString("record_id"),
                        branchId = row.optString("branch_id").takeIf { it.isNotBlank() && it != "null" },
                        dataJson = row.optJSONObject("data")?.toString() ?: "{}",
                        revision = row.optInt("revision", 0),
                        updatedAt = row.optString("updated_at"),
                        deletedAt = row.optString("deleted_at").takeIf { it.isNotBlank() && it != "null" }
                    ))
                }
                if (cached.isNotEmpty()) db.serverRecordDao().putAll(cached)
                cursor = response.optJSONObject("next_cursor")
                pages++
                if (cursor != null && pages >= 100) {
                    throw java.io.IOException("The school record download exceeded the safe page limit; sync will resume on retry.")
                }
            } while (cursor != null)
            completedServerTime?.let {
                syncPrefs.edit().putString("last_server_time", it).apply()
            }
            Result.success()
        } catch (error: Exception) {
            if (runAttemptCount < 8) Result.retry() else Result.failure()
        }
    }

    private fun responseHasMore(cursor: JSONObject?, pages: Int): Boolean = cursor != null && pages < 100
}

object TinyToesSync {
    fun schedule(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<TinyToesSyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "tinytoes-background-sync",
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun syncNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<TinyToesSyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "tinytoes-immediate-sync",
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork("tinytoes-immediate-sync")
        WorkManager.getInstance(context).cancelUniqueWork("tinytoes-background-sync")
    }
}
