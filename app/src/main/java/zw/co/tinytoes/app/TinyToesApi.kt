package zw.co.tinytoes.app

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

private class SecureSessionCookieJar(context: Context) : CookieJar {
    private val prefs by lazy {
        val masterKey = MasterKey.Builder(context.applicationContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context.applicationContext, "tinytoes_native_session", masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val saved = cookies.filter { it.name == "tt_session" && it.value.isNotBlank() }
        if (saved.isNotEmpty()) prefs.edit().putString("cookie", saved.first().toString()).apply()
        if (cookies.any { it.name == "tt_session" && it.value.isBlank() }) prefs.edit().remove("cookie").apply()
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val value = prefs.getString("cookie", null) ?: return emptyList()
        val cookie = Cookie.parse(url, value) ?: return emptyList()
        return if (cookie.expiresAt > System.currentTimeMillis()) listOf(cookie) else {
            prefs.edit().remove("cookie").apply()
            emptyList()
        }
    }

    fun saveUser(user: JSONObject) {
        prefs.edit()
            .putString("cached_user", user.toString())
            .putLong("cached_user_at", System.currentTimeMillis())
            .apply()
    }

    fun cachedUser(): JSONObject? {
        val savedAt = prefs.getLong("cached_user_at", 0L)
        val maxAge = TimeUnit.HOURS.toMillis(72)
        if (savedAt <= 0L || System.currentTimeMillis() - savedAt > maxAge) {
            clearUser()
            return null
        }
        val saved = prefs.getString("cached_user", null) ?: return null
        return runCatching { JSONObject(saved) }.getOrNull()
    }

    fun clearUser() {
        prefs.edit().remove("cached_user").remove("cached_user_at").apply()
    }

    fun clear() {
        prefs.edit().remove("cookie").remove("cached_user").remove("cached_user_at").apply()
    }
}

internal class ApiException(val statusCode: Int, message: String) : IOException(message)

class TinyToesApi(context: Context) {
    private val appContext = context.applicationContext

    companion object {
        private const val BASE_URL = "https://tinytoes-management-api-preview.tinytoes-preschool.workers.dev"
    }

    private val cookieJar = SecureSessionCookieJar(context)
    private val client = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .writeTimeout(18, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    fun login(username: String, password: String): Result<SignedInUser> = runCatching {
        val payload = JSONObject().put("username", username).put("password", password)
        val response = post("/api/login", payload)
        val value = response.getJSONObject("user")
        val user = parseUser(value)
        cookieJar.saveUser(value)
        user
    }

    fun me(): SignedInUser? {
        return try {
            val response = get("/api/me")
            val value = response.getJSONObject("user")
            val user = parseUser(value)
            cookieJar.saveUser(value)
            user
        } catch (error: ApiException) {
            if (error.statusCode == 401) {
                cookieJar.clearUser()
                null
            } else throw error
        }
    }

    fun cachedUserId(): String? = cookieJar.cachedUser()?.optString("id")?.takeIf { it.isNotBlank() && it != "null" }

    fun cachedUserScopeKey(): String? {
        val user = cookieJar.cachedUser() ?: return null
        val id = user.optString("id")
        if (id.isBlank() || id == "null") return null
        val role = user.optString("role")
        val branch = user.optString("branch_id").ifBlank { user.optString("branchId") }
        val learner = user.optString("learner_id").ifBlank { user.optString("learnerId") }
        return "$id|$role|$branch|$learner"
    }

    /** Uses a recently verified encrypted profile only when the network is unavailable. */
    fun meOrCached(): SignedInUser? {
        return try {
            me()
        } catch (error: IOException) {
            if (error is ApiException && error.statusCode !in 500..599) throw error
            val cached = cookieJar.cachedUser() ?: throw error
            parseUser(cached)
        }
    }

    fun branches(): List<NativeBranch> {
        fun parse(items: org.json.JSONArray): List<NativeBranch> =
            (0 until items.length()).mapNotNull { index ->
                val item = items.optJSONObject(index) ?: return@mapNotNull null
                NativeBranch(
                    id = item.optString("id"),
                    name = item.optString("name").ifBlank { "Unnamed branch" },
                    status = item.optString("status").ifBlank { "active" },
                    address = item.optString("address"),
                    phone = item.optString("phone"),
                    email = item.optString("email")
                )
            }
        val preferences = appContext.getSharedPreferences("tinytoes_reference_cache", Context.MODE_PRIVATE)
        return try {
            val response = get("/api/branches")
            val items = response.optJSONArray("branches") ?: org.json.JSONArray()
            preferences.edit().putString("branches", items.toString()).putString("branches_user_scope", cachedUserScopeKey().orEmpty()).apply()
            parse(items)
        } catch (error: IOException) {
            if (error is ApiException && error.statusCode !in 500..599) throw error
            if (preferences.getString("branches_user_scope", "").orEmpty() != cachedUserScopeKey().orEmpty()) throw error
            val saved = preferences.getString("branches", null) ?: throw error
            parse(org.json.JSONArray(saved))
        }
    }

    fun learners(): List<NativeLearner> {
        val response = get("/api/learners")
        val items = response.optJSONArray("learners") ?: return emptyList()
        return (0 until items.length()).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            NativeLearner(
                id = item.optString("id"),
                branchId = item.optString("branch_id").takeIf { it.isNotBlank() && it != "null" },
                fullName = item.optString("full_name"),
                dateOfBirth = item.optString("date_of_birth").takeIf { it.isNotBlank() && it != "null" },
                guardianName = item.optString("guardian_name").takeIf { it.isNotBlank() && it != "null" },
                guardianPhone = item.optString("guardian_phone").takeIf { it.isNotBlank() && it != "null" },
                className = item.optString("class_name").takeIf { it.isNotBlank() && it != "null" },
                enrollmentDate = item.optString("enrollment_date").takeIf { it.isNotBlank() && it != "null" },
                status = item.optString("status").ifBlank { "active" }
            )
        }
    }

    fun createLearner(data: JSONObject): JSONObject = post("/api/learners", data)

    fun createBranch(data: JSONObject): JSONObject = post("/api/branches", data)

    fun updateBranch(branchId: String, data: JSONObject): JSONObject {
        require(branchId.isNotBlank()) { "Select a branch first." }
        return patch("/api/branches/" + java.net.URLEncoder.encode(branchId, "UTF-8"), data)
    }

    fun createUser(data: JSONObject): JSONObject = post("/api/users", data)

    fun updateUser(userId: String, data: JSONObject): JSONObject {
        require(userId.isNotBlank()) { "Select a user account first." }
        return patch("/api/users/" + java.net.URLEncoder.encode(userId, "UTF-8"), data)
    }

    fun staffUsers(): List<NativeStaffUser> {
        val response = get("/api/users")
        val items = response.optJSONArray("users") ?: return emptyList()
        return (0 until items.length()).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            NativeStaffUser(
                id = item.optString("id"),
                fullName = item.optString("full_name"),
                username = item.optString("username"),
                role = item.optString("role"),
                branchId = item.optString("branch_id").takeIf { it.isNotBlank() && it != "null" },
                active = item.optInt("active", 1) == 1
            )
        }
    }

    fun attendance(date: String, branchId: String): JSONObject {
        require(date.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) { "Choose a valid date." }
        require(branchId.isNotBlank()) { "Select a branch first." }
        val query = "?date=" + java.net.URLEncoder.encode(date, "UTF-8") +
            "&branch_id=" + java.net.URLEncoder.encode(branchId, "UTF-8")
        return get("/api/attendance$query")
    }

    fun saveAttendance(data: JSONObject): JSONObject = post("/api/attendance", data)

    fun receptionRecords(branchId: String? = null): List<JSONObject> {
        val response = pullRecords(branchId)
        val items = response.optJSONArray("records") ?: return emptyList()
        return (0 until items.length()).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            if (item.optString("entity_type") != "reception_record" || item.optString("deleted_at").isNotBlank()) return@mapNotNull null
            val data = item.optJSONObject("data") ?: JSONObject()
            JSONObject(data.toString()).put("_record_id", item.optString("record_id"))
                .put("_branch_id", item.optString("branch_id"))
        }
    }

    fun issuePickupQr(pickupRecordId: String, expiresInHours: Int = 24): JSONObject {
        require(pickupRecordId.isNotBlank()) { "Select an approved pickup record first." }
        require(expiresInHours in 1..168) { "QR validity must be between 1 and 168 hours." }
        return post("/api/pickup-qr/issue", JSONObject()
            .put("pickup_record_id", pickupRecordId)
            .put("expires_in_hours", expiresInHours))
    }

    fun verifyPickupQr(token: String, pin: String): JSONObject {
        require(token.isNotBlank() && pin.matches(Regex("\\d{6}"))) { "Enter the QR token and six-digit PIN." }
        return post("/api/pickup-qr/verify", JSONObject().put("token", token.trim()).put("pin", pin))
    }

    fun confirmPickupRelease(token: String): JSONObject {
        require(token.length in 30..100) { "Scan a valid pickup QR before confirming release." }
        return post("/api/pickup-qr/confirm-release", JSONObject().put("token", token.trim()))
    }

    fun revokePickupQr(pickupRecordId: String): JSONObject =
        post("/api/pickup-qr/revoke", JSONObject().put("pickup_record_id", pickupRecordId))

    fun voidSettings(): JSONObject = get("/api/void-settings")

    fun updateVoidSettings(autoLimitMinor: Long?): JSONObject {
        val payload = JSONObject().put("auto_limit_minor", autoLimitMinor ?: JSONObject.NULL)
        return patch("/api/void-settings", payload)
    }

    fun voidRequests(): JSONObject = get("/api/void-requests")

    fun decideVoidRequest(requestId: String, approved: Boolean, reason: String): JSONObject {
        require(requestId.isNotBlank()) { "Select a receipt void request first." }
        return post(
            "/api/void-requests/" + java.net.URLEncoder.encode(requestId, "UTF-8") + "/decision",
            JSONObject().put("approved", approved).put("reason", reason.trim())
        )
    }

    fun branchPerformance(): JSONObject = get("/api/admin/branch-performance")

    fun weeklyBranchReviews(): JSONObject = get("/api/admin/weekly-reviews")

    fun markWeeklyReviewRead(reviewId: String): JSONObject =
        post("/api/admin/weekly-reviews/" + java.net.URLEncoder.encode(reviewId, "UTF-8") + "/read", JSONObject())

    /**
     * Pulls the existing server-owned record stream. The server enforces the
     * signed-in user's branch and role permissions; callers must not widen them.
     */
    fun pullRecords(branchId: String? = null, since: String? = null, cursor: JSONObject? = null): JSONObject {
        val query = buildList {
            if (!branchId.isNullOrBlank()) add("branch_id=" + java.net.URLEncoder.encode(branchId, "UTF-8"))
            if (!since.isNullOrBlank()) add("since=" + java.net.URLEncoder.encode(since, "UTF-8"))
            if (cursor != null) {
                add("cursor_updated_at=" + java.net.URLEncoder.encode(cursor.optString("updated_at"), "UTF-8"))
                add("cursor_entity_type=" + java.net.URLEncoder.encode(cursor.optString("entity_type"), "UTF-8"))
                add("cursor_record_id=" + java.net.URLEncoder.encode(cursor.optString("record_id"), "UTF-8"))
            }
        }.joinToString("&")
        return get("/api/sync/pull" + if (query.isBlank()) "" else "?$query")
    }

    /**
     * Sends already-queued operations using the server's documented envelope.
     * The response is returned intact so the local queue can remove only
     * accepted/duplicate op_ids and retain rejected operations for review.
     */
    fun pushRecords(operations: org.json.JSONArray): JSONObject {
        require(operations.length() in 1..200) { "Submit between 1 and 200 queued operations." }
        return post("/api/sync/push", JSONObject().put("operations", operations))
    }

    /** Registers a native Firebase token against the current signed-in user. */
    fun registerAndroidPushToken(token: String): JSONObject {
        require(token.length in 20..4096) { "A valid Firebase push token is required." }
        return post("/api/push/register", JSONObject().put("token", token).put("platform", "android"))
    }

    fun unregisterAndroidPushToken(token: String): JSONObject {
        require(token.length in 20..4096) { "A valid Firebase push token is required." }
        return post("/api/push/unregister", JSONObject().put("token", token))
    }

    fun logout() {
        try { post("/api/logout", JSONObject()) } finally { cookieJar.clear() }
    }

    private fun get(path: String): JSONObject {
        val request = Request.Builder().url(BASE_URL + path).get().build()
        return execute(request)
    }

    private fun post(path: String, payload: JSONObject): JSONObject {
        val request = Request.Builder().url(BASE_URL + path)
            .post(payload.toString().toRequestBody(jsonType)).build()
        return execute(request)
    }

    private fun patch(path: String, payload: JSONObject): JSONObject {
        val request = Request.Builder().url(BASE_URL + path)
            .patch(payload.toString().toRequestBody(jsonType)).build()
        return execute(request)
    }

    private fun execute(request: Request): JSONObject {
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            val data = if (body.isBlank()) JSONObject() else JSONObject(body)
            if (!response.isSuccessful) {
                val message = data.optString("error").ifBlank { "Request failed (${response.code})." }
                throw ApiException(response.code, message)
            }
            return data
        }
    }

    private fun parseUser(value: JSONObject): SignedInUser {
        val role = value.optString("role")
        if (role !in setOf("owner", "administrator", "branch_manager", "teacher", "receptionist", "parent", "cashier", "accountant")) {
            throw IOException("This account role is not enabled for the native app.")
        }
        return SignedInUser(
            id = value.optString("id"),
            name = value.optString("full_name").ifBlank { value.optString("username") },
            username = value.optString("username"),
            email = value.optString("email"),
            role = role,
            branchId = value.optString("branch_id").takeIf { it.isNotBlank() && it != "null" }
        )
    }
}
